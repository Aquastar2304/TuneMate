package com.tunemate.app.ui.screens.home

import androidx.compose.ui.graphics.Color
import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.Mix
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.RegionalSection
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.isGate
import com.tunemate.app.notifications.rememberNotificationPermission
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.BrowseTile
import com.tunemate.app.ui.components.EqualizerBars
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.HorizontalRail
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SectionHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SquareCard
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TonalButton
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * Home (F-037..F-040, F-052, F-056). A greeting on a cream field with the bell and the avatar, a
 * search pill, then sections that only appear when they have real content: reminders card, Up
 * next, Made just for you, Up next for you (navy panel), Jump back in, Daily mixes, monthly recap,
 * hobby playlists, Regional for you, Explore India, Fresh in the catalogue, activities, library.
 * Discovery rows use the 4.5-hour display order; tapping Home again scrolls to the top.
 */
@Composable
fun HomeScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val session by container.session.state.collectAsState()
    val user = (session as? SessionState.SignedIn)?.session?.user
    val vm: HomeViewModel = viewModel(key = "home:${user?.id ?: 0L}") { HomeViewModel(container) }
    val state by vm.state.collectAsState()
    val unread by container.notifications.unread.collectAsState()
    val liked by container.likes.liked.collectAsState()
    val downloadItems by container.downloads.items.collectAsState()
    val playing by rememberPlayingTrack()
    val listState = rememberLazyListState()
    val chrome = LocalChromePadding.current

    val nowMs by rememberNowMs()
    val window = DisplayOrder.windowIndex(nowMs)
    var seenWindow by rememberSaveable { mutableLongStateOf(window) }

    LaunchedEffect(Unit) {
        vm.refreshIfStale()
        container.notifications.refresh()
    }

    // F-034: once per account, after onboarding, offer hobby reminders (only where Android asks
    // for the notification permission, and never when the user already said "Not now").
    val permission = rememberNotificationPermission()
    LaunchedEffect(state.loadedOnce) {
        if (!state.loadedOnce) return@LaunchedEffect
        val settings = container.settings
        if (permission.granted || permission.permanentlyDenied) return@LaunchedEffect
        if (settings.reminderPromptShown() || settings.notifyLaterAt.first() != 0L) return@LaunchedEffect
        delay(900)
        val nav = navigator.state.value
        if (nav.root.isGate || nav.top.route != Route.Home || nav.overlays.isNotEmpty() || permission.granted) return@LaunchedEffect
        settings.setReminderPromptShown()
        navigator.showDialog(
            DialogSpec(
                title = "Get hobby reminders?",
                message = "TuneMate can remind you when it's time for a hobby, with its playlist ready to play.",
                confirmLabel = "Enable notifications",
                dismissLabel = "Not now",
                onConfirm = { permission.request {} },
                onDismiss = { container.appScope.launch { settings.setNotifyLaterAt(System.currentTimeMillis()) } },
            )
        )
    }
    LaunchedEffect(window) {
        if (window != seenWindow) {
            seenWindow = window
            vm.reload()
        }
    }
    LaunchedEffect(navigator) {
        navigator.reselect.collect { tab -> if (tab == Tab.Home) listState.animateScrollToItem(0) }
    }

    // Display order for this window; one shared set keeps a song from leading two rows.
    // "Not for me" songs leave every mix at once (F-057).
    val recoHidden by container.recoHidden.ids.collectAsState()
    val shown = remember(state.reco, state.daily, state.regional, state.fresh, window, recoHidden) {
        val used = mutableSetOf<Long>()
        val reco = state.reco?.collections.orEmpty().map { c -> c.copy(tracks = c.tracks.filter { it.id !in recoHidden }) }
        val daily = state.daily?.playlists.orEmpty().map { p -> p.copy(tracks = p.tracks.filter { it.id !in recoHidden }) }
        HomeShown(
            reco = DisplayOrder.arrange(reco, "mix", nowMs, used),
            daily = DisplayOrder.arrange(daily, "daily", nowMs, used),
            regional = state.regional.filter { it.tracks.isNotEmpty() }
                .map { it.copy(tracks = DisplayOrder.order(it.tracks, "home:${it.key}", nowMs, used)) },
            fresh = state.fresh?.let { DisplayOrder.order(it, "home:fresh", nowMs, used) },
        )
    }
    val hobbies = state.hobbies
    val playlistFor: (Long?) -> PlaylistOut? = { id -> state.hobbyPlaylists.firstOrNull { it.hobbyId == id } }
    val localNow = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault())
    val upNext = remember(hobbies, nowMs) {
        hobbies.orEmpty()
            .mapNotNull { h -> HobbyTime.minutesUntil(h, localNow)?.let { h to it } }
            .minByOrNull { it.second }
    }

    val confirmDelete: (HobbyOut, String) -> Unit = { hobby, name ->
        val id = hobby.id
        if (id != null) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            navigator.showDialog(
                DialogSpec(
                    title = "Delete this hobby?",
                    message = "\"$name\" and its playlist will be removed. Reminders for it stop too.",
                    confirmLabel = "Delete",
                    destructive = true,
                    onConfirm = {
                        scope.launch {
                            try {
                                vm.deleteHobby(id)
                                toast.show("Hobby deleted", ToastKind.Ok)
                            } catch (e: ApiException) {
                                toast.show(e.message, ToastKind.Warn)
                            }
                        }
                    },
                )
            )
        }
    }

    TuneRefreshBox(
        refreshing = state.refreshing,
        onRefresh = { vm.refresh(); scope.launch { container.notifications.refresh() } },
        modifier = Modifier.fillMaxSize().background(Backdrop.page),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = chrome.calculateStartPadding(LocalLayoutDirection.current),
                end = chrome.calculateEndPadding(LocalLayoutDirection.current),
                bottom = chrome.calculateBottomPadding() + Spacing.x6,
            ),
        ) {
            item(key = "header", contentType = "header") {
                HomeHeader(
                    greeting = Messages.greeting(localNow.hour),
                    name = user?.displayName?.takeIf { it.isNotBlank() },
                    line = Messages.messageFor("madeForYou", nowMs),
                    avatar = user?.avatar,
                    userId = user?.id ?: 0L,
                    unread = unread,
                    onBell = { navigator.navigate(Route.Notifications) },
                    onAvatar = { navigator.navigate(Route.Profile) },
                    onSearch = { navigator.selectTab(Tab.Search) },
                    onRegional = { navigator.navigate(Route.Regional()) },
                    onInsights = { navigator.navigate(Route.Insights) },
                    onRecent = { navigator.navigate(Route.Recent) },
                    onLiked = { navigator.navigate(Route.Liked) },
                )
            }

            val error = state.error
            if (error != null) {
                item(key = "error") {
                    // Offline with saved songs: offer them right here (F-087).
                    val playDownloads = error.isOffline && downloadItems.isNotEmpty()
                    ErrorState(
                        error.message,
                        onRetry = vm::refresh,
                        offline = error.isOffline,
                        modifier = Modifier.animateItem(),
                        secondaryLabel = if (playDownloads) "Play your downloads" else null,
                        onSecondary = if (playDownloads) ({ navigator.navigate(Route.Downloads) }) else null,
                    )
                }
                return@LazyColumn
            }
            if (!state.loadedOnce) {
                item(key = "skeleton") { HomeSkeleton() }
                return@LazyColumn
            }

            item(key = "missed-reminder") {
                MissedReminderCard()
            }

            item(key = "reminders") {
                RemindersCard(hasTimedHobbies = hobbies.orEmpty().any { it.startTime != null && it.notificationsOn })
            }

            upNext?.let { (hobby, minutes) ->
                item(key = "upnext") {
                    UpNextCard(
                        hobby = hobby,
                        minutes = minutes,
                        playlist = playlistFor(hobby.id),
                        onOpen = { navigator.navigate(Route.HobbyPlaylist(it.id)) },
                        modifier = Modifier.animateItem().padding(horizontal = Spacing.gutter, vertical = Spacing.x2),
                    )
                }
            }

            // Made just for you (F-054, F-056).
            val reco = state.reco
            if (shown.reco.isNotEmpty()) {
                section("made", "Made just for you", if (reco?.personalised == false) "personalisation is off" else Messages.messageFor("madeForYou", nowMs)) {
                    MixRail(shown.reco, prefix = "reco")
                }
            }
            if (!reco?.needs.isNullOrBlank()) {
                item(key = "needs") {
                    NeedsCard(reco?.needs.orEmpty(), onClick = { navigator.navigate(Route.Profile) }, modifier = Modifier.animateItem())
                }
            }

            // Up next for you: the navy panel with today's best-matching daily mix.
            val panelMix = shown.daily.firstOrNull { it.now && it.tracks.any { t -> t.canPlay } }
                ?: shown.daily.firstOrNull { it.tracks.any { t -> t.canPlay } }
            if (panelMix != null) {
                item(key = "panel") {
                    UpNextPanel(
                        mix = panelMix,
                        playingId = playing.first,
                        isPlaying = playing.second,
                        onPlay = { tracks, index -> player.playTracks(tracks, index, mixContext(panelMix)) },
                        onMore = { t -> navigator.openOverlay(Overlay.TrackActions(t, mixContext(panelMix))) },
                        onOpen = { navigator.navigate(Route.Mix("daily:${panelMix.key}")) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            // Jump back in (F-040).
            val recent = state.recent
            if (recent == null) {
                item(key = "recent-loading") { Column { SectionTitle("Jump back in", "Loading your recent plays"); TileRailSkeleton() } }
            } else if (recent.isNotEmpty()) {
                section("recent", "Jump back in", null, onSeeAll = { navigator.navigate(Route.Recent) }) {
                    val tiles = recent.take(8)
                    val songs = recent.mapNotNull { it.track }
                    HorizontalRail {
                        items(tiles.size, key = { i -> tiles[i].track?.let { "t${it.id}" } ?: "c${tiles[i].key ?: i}" }) { i ->
                            val item = tiles[i]
                            JumpBackTile(item, onClick = {
                                val track = item.track
                                if (track != null) {
                                    val idx = songs.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    player.playTracks(songs, idx, "recent")
                                } else {
                                    item.link?.let { openServerLink(navigator, it, container.hobbies.hasSavedReview()) }
                                }
                            }, modifier = Modifier.animateItem())
                        }
                    }
                }
            }

            // Daily mixes (F-055).
            if (shown.daily.isNotEmpty()) {
                section("daily", "Daily mixes", Messages.messageFor("daily", nowMs)) {
                    MixRail(shown.daily, prefix = "daily", tintOffset = 1)
                }
            }

            // Monthly recap.
            state.recapMonth?.let { month ->
                item(key = "recap") {
                    ShortcutCard(
                        icon = Icons.Rounded.BarChart,
                        title = "Your ${monthName(month)} in Music",
                        subtitle = "Your month, in songs and minutes",
                        onClick = { navigator.navigate(Route.Recap(month)) },
                        modifier = Modifier.animateItem().padding(horizontal = Spacing.gutter, vertical = Spacing.x3),
                    )
                }
            }

            // Based on your hobbies.
            if (hobbies != null) {
                if (hobbies.isNotEmpty()) {
                    section("hobbies", "Based on your hobbies", Messages.messageFor("hobbies", nowMs), onSeeAll = { navigator.selectTab(Tab.ForYou) }) {
                        HorizontalRail {
                            items(hobbies, key = { "h${it.id}" }) { hobby ->
                                val pl = playlistFor(hobby.id)
                                val name = pl?.name ?: hobby.activity.replaceFirstChar { it.titlecase() }
                                HobbyTile(
                                    title = name,
                                    subtitle = hobby.mood + (hobby.startTime?.let { " · $it" } ?: ""),
                                    coverUrl = pl?.coverUrl,
                                    seed = pl?.id ?: (hobby.id ?: 0L),
                                    onClick = { if (pl != null) navigator.navigate(Route.HobbyPlaylist(pl.id)) else toast.show("This playlist is still being made") },
                                    onLongClick = { confirmDelete(hobby, name) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            item(key = "add-hobby") {
                                AddTile("Add hobbies", onClick = { navigator.navigate(Route.HobbyInput) })
                            }
                        }
                    }
                } else {
                    item(key = "hobbies-empty") {
                        Column(Modifier.animateItem().padding(top = Spacing.section)) {
                            SectionTitle("Based on your hobbies", null)
                            SurfaceCard(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), outlined = true) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(48.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = TuneColors.Navy)
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("No hobby playlists yet", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                                        Text("Describe your week to get playlists.", style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                PrimaryButton("Describe my routine", onClick = { navigator.navigate(Route.HobbyInput) })
                            }
                        }
                    }
                }
            }

            // Regional for you (F-052).
            shown.regional.forEach { sectionData ->
                section("rg:${sectionData.key}", sectionData.title, sectionData.reason.ifBlank { null }, onSeeAll = {
                    val code = sectionData.key.takeIf { it.startsWith("region:") }?.substringAfter(':')
                    navigator.navigate(if (code.isNullOrBlank()) Route.Regional() else Route.Regional(state = code))
                }) {
                    TrackTileRail(
                        tracks = sectionData.tracks.take(8),
                        playingId = playing.first,
                        isPlaying = playing.second,
                        onPlay = { i -> player.playTracks(sectionData.tracks, i, regionalContext(sectionData)) },
                    )
                }
            }

            // Explore India (Regional entry).
            item(key = "explore-india") {
                ShortcutCard(
                    icon = Icons.Rounded.Place,
                    title = "Explore India",
                    subtitle = Messages.messageFor("regional", nowMs),
                    onClick = { navigator.navigate(Route.Regional()) },
                    color = TuneColors.Fill,
                    contentColor = TuneColors.OnNavy,
                    secondaryColor = TuneColors.OnNavyMuted,
                    modifier = Modifier.animateItem().padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.section),
                )
            }

            // Fresh in the catalogue.
            val fresh = shown.fresh
            if (!fresh.isNullOrEmpty()) {
                section("fresh", "Fresh in the catalogue", Messages.messageFor("fresh", nowMs), onSeeAll = { navigator.selectTab(Tab.Search) }) {
                    TrackTileRail(
                        tracks = fresh.take(6),
                        playingId = playing.first,
                        isPlaying = playing.second,
                        onPlay = { i -> player.playTracks(fresh, i, "catalogue") },
                    )
                }
            }

            // Browse by activity.
            item(key = "activities") {
                Column(Modifier.animateItem().padding(top = Spacing.section)) {
                    SectionHeader("Browse by activity", onSeeAll = { navigator.selectTab(Tab.Search) })
                    Spacer(Modifier.height(Spacing.headerToContent))
                    Column(Modifier.padding(horizontal = Spacing.gutter), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                        ACTIVITIES.take(6).chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                                pair.forEach { a ->
                                    BrowseTile(a.label, onClick = { navigator.navigate(Route.Mood(a.mood, a.label)) }, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Your library.
            if (liked.isNotEmpty() || state.myPlaylists.isNotEmpty()) {
                section("library", "Your library", null, onSeeAll = { navigator.selectTab(Tab.Library) }) {
                    HorizontalRail {
                        if (liked.isNotEmpty()) {
                            item(key = "liked") {
                                LikedTile(liked.size, onClick = { navigator.navigate(Route.Liked) }, modifier = Modifier.animateItem())
                            }
                        }
                        items(state.myPlaylists.take(5), key = { "p${it.id}" }) { p ->
                            SquareCard(
                                title = p.name,
                                coverUrl = p.coverUrl,
                                seedId = p.id,
                                subtitle = "${p.trackCount} ${if (p.trackCount == 1) "song" else "songs"}",
                                onClick = { navigator.navigate(Route.UserPlaylist(p.id)) },
                                size = 128.dp,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
            item(key = "recently-played") {
                ShortcutCard(
                    icon = Icons.Rounded.History,
                    title = "Recently played",
                    subtitle = "Everything you've listened to lately",
                    onClick = { navigator.navigate(Route.Recent) },
                    modifier = Modifier.animateItem().padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.section),
                )
            }
        }
    }
}

private data class HomeShown(
    val reco: List<Mix>,
    val daily: List<Mix>,
    val regional: List<RegionalSection>,
    val fresh: List<TrackOut>?,
)

/** A titled section as one list item (fades/moves with item animations). */
private fun LazyListScope.section(
    key: String,
    title: String,
    subtitle: String?,
    onSeeAll: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    item(key = key) {
        Column(Modifier.animateItem().padding(top = Spacing.section)) {
            SectionHeader(title, subtitle = subtitle, onSeeAll = onSeeAll)
            Spacer(Modifier.height(Spacing.headerToContent))
            content()
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String?) {
    Column(Modifier.padding(top = Spacing.section, bottom = Spacing.headerToContent)) {
        SectionHeader(title, subtitle = subtitle)
    }
}

private fun regionalContext(section: RegionalSection): String {
    val code = section.key.takeIf { it.startsWith("region:") }?.substringAfter(':')?.replace(Regex("[^A-Za-z0-9_-]"), "")
    return if (code.isNullOrBlank()) "regional" else "regional:${code.take(40)}"
}

private fun monthName(month: String): String = try {
    YearMonth.parse(month).month.getDisplayName(TextStyle.FULL, Locale.getDefault())
} catch (_: Exception) {
    month
}

@Composable
private fun HomeHeader(
    greeting: String,
    name: String?,
    line: String,
    avatar: String?,
    userId: Long,
    unread: Int,
    onBell: () -> Unit,
    onAvatar: () -> Unit,
    onSearch: () -> Unit,
    onRegional: () -> Unit,
    onInsights: () -> Unit,
    onRecent: () -> Unit,
    onLiked: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(Color.Transparent)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = Spacing.x4, bottom = Spacing.x5),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.x2), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = Spacing.x1)) {
                AnimatedContent(
                    targetState = greeting,
                    transitionSpec = { fadeIn(tween(Motion.MEDIUM)) togetherWith fadeOut(tween(Motion.SHORT)) },
                    label = "greeting",
                ) { g ->
                    Text("$g,", style = MaterialTheme.typography.headlineMedium, color = TuneColors.Navy)
                }
                AnimatedContent(
                    targetState = name ?: line,
                    transitionSpec = { fadeIn(tween(Motion.MEDIUM)) togetherWith fadeOut(tween(Motion.SHORT)) },
                    label = "greetingLine",
                ) { text ->
                    Text(text, style = MaterialTheme.typography.headlineMedium, color = TuneColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (name != null) {
                    Spacer(Modifier.height(Spacing.x1))
                    AnimatedContent(
                        targetState = line,
                        transitionSpec = { fadeIn(tween(Motion.MEDIUM)) togetherWith fadeOut(tween(Motion.SHORT)) },
                        label = "rotatingLine",
                    ) { text ->
                        Text(text, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            NotificationBell(unread, onClick = onBell)
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier.size(48.dp).pressScale(interaction).clip(TuneShapes.circle)
                    .clickable(interaction, androidx.compose.material3.ripple(), onClick = onAvatar),
                contentAlignment = Alignment.Center,
            ) {
                if (avatar.isNullOrBlank()) {
                    Box(Modifier.size(32.dp).clip(TuneShapes.circle).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Person, "Profile", tint = TuneColors.OnNavy, modifier = Modifier.size(20.dp))
                    }
                } else {
                    Artwork(avatar, userId, Modifier.size(32.dp), shape = TuneShapes.circle, contentDescription = "Profile")
                }
            }
        }
        Spacer(Modifier.height(Spacing.x2))
        // A big script phrase with its animated symbol, changing every few seconds.
        HomePhrase()
        Spacer(Modifier.height(Spacing.x2))
        val searchInteraction = remember { MutableInteractionSource() }
        Row(
            Modifier
                .padding(horizontal = Spacing.gutter)
                .fillMaxWidth()
                .height(48.dp)
                .pressScale(searchInteraction)
                .clip(TuneShapes.pill)
                .background(TuneColors.Paper)
                .border(1.dp, TuneColors.Taupe, TuneShapes.pill)
                .clickable(searchInteraction, androidx.compose.material3.ripple(), onClick = onSearch)
                .padding(horizontal = Spacing.x4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = TuneColors.TextSecondary)
            Spacer(Modifier.width(10.dp))
            Text("Songs, artists, genres", style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextPlaceholder)
        }
        Spacer(Modifier.height(Spacing.x3))
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.gutter),
            horizontalArrangement = Arrangement.spacedBy(Spacing.x2),
        ) {
            item { TuneChip("Music of India", selected = false, onClick = onRegional, leading = { Icon(Icons.Rounded.Place, null, tint = TuneColors.Navy, modifier = Modifier.size(16.dp)) }) }
            item { TuneChip("Recently played", selected = false, onClick = onRecent, leading = { Icon(Icons.Rounded.History, null, tint = TuneColors.Navy, modifier = Modifier.size(16.dp)) }) }
            item { TuneChip("Liked Songs", selected = false, onClick = onLiked, leading = { Icon(Icons.Rounded.Favorite, null, tint = TuneColors.Navy, modifier = Modifier.size(16.dp)) }) }
            item { TuneChip("Insights", selected = false, onClick = onInsights, leading = { Icon(Icons.Rounded.Insights, null, tint = TuneColors.Navy, modifier = Modifier.size(16.dp)) }) }
        }
    }
}

@Composable
private fun HomeSkeleton() {
    Column(Modifier.padding(top = Spacing.section)) {
        SkeletonBox(Modifier.padding(horizontal = Spacing.gutter).width(180.dp).height(20.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.headerToContent))
        MixRailSkeleton()
        Spacer(Modifier.height(Spacing.section))
        SkeletonBox(Modifier.padding(horizontal = Spacing.gutter).width(140.dp).height(20.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.headerToContent))
        TileRailSkeleton()
        Spacer(Modifier.height(Spacing.section))
        SkeletonBox(Modifier.padding(horizontal = Spacing.gutter).width(160.dp).height(20.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.headerToContent))
        TileRailSkeleton()
    }
}

@Composable
private fun NeedsCard(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x3), outlined = true) {
        Column {
            Text("Made just for you", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
            Spacer(Modifier.height(4.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
            Spacer(Modifier.height(12.dp))
            TonalButton("Tell us what you like", onClick = onClick)
        }
    }
}

/** The curved navy panel: four rows of today's best daily mix, "Play all" in cream. */
@Composable
private fun UpNextPanel(
    mix: Mix,
    playingId: Long?,
    isPlaying: Boolean,
    onPlay: (List<TrackOut>, Int) -> Unit,
    onMore: (TrackOut) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tracks = mix.tracks.filter { it.canPlay }
    Column(
        modifier
            .padding(top = Spacing.section)
            .fillMaxWidth()
            .clip(TuneShapes.xl)
            .background(TuneColors.Fill)
            .padding(vertical = Spacing.x5),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text("Up next for you", style = MaterialTheme.typography.titleLarge, color = TuneColors.OnNavy)
                Text(mix.title, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val interaction = remember { MutableInteractionSource() }
            Row(
                Modifier.height(40.dp).pressScale(interaction).clip(TuneShapes.pill).background(TuneColors.Cream)
                    .clickable(interaction, androidx.compose.material3.ripple(), onClick = { onPlay(tracks, 0) })
                    .padding(horizontal = Spacing.x4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = TuneColors.Navy, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Play all", style = MaterialTheme.typography.labelLarge, color = TuneColors.Navy)
            }
        }
        Spacer(Modifier.height(Spacing.x2))
        tracks.take(4).forEachIndexed { i, track ->
            TrackRow(
                track = track,
                onClick = { onPlay(tracks, i) },
                isCurrent = playingId == track.id,
                isPlaying = isPlaying,
                onMore = { onMore(track) },
                textColor = TuneColors.OnNavy,
                secondaryColor = TuneColors.OnNavyMuted,
            )
        }
        if (tracks.size > 4) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = Spacing.gutter, vertical = Spacing.x3), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = TuneColors.OnNavyMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("See all ${tracks.size} songs", style = MaterialTheme.typography.labelLarge, color = TuneColors.OnNavyMuted)
            }
        }
    }
}

/** A row of square song tiles; tapping plays the whole row from that song. */
@Composable
private fun TrackTileRail(tracks: List<TrackOut>, playingId: Long?, isPlaying: Boolean, onPlay: (Int) -> Unit) {
    HorizontalRail {
        items(tracks.size, key = { tracks[it].id }) { i ->
            val track = tracks[i]
            TrackTile(track, isCurrent = playingId == track.id, isPlaying = isPlaying, onClick = { onPlay(i) }, modifier = Modifier.animateItem())
        }
    }
}

@Composable
private fun TrackTile(track: TrackOut, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 128.dp) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.width(size).pressScale(interaction).clickable(interaction, null, enabled = track.canPlay, onClick = onClick)) {
        Box(Modifier.size(size)) {
            Artwork(track.coverUrl, track.id, Modifier.fillMaxSize(), style = track.styles.firstOrNull(), shape = TuneShapes.md)
            if (isCurrent) {
                Box(Modifier.fillMaxSize().clip(TuneShapes.md).background(TuneColors.Fill.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    EqualizerBars(isPlaying, Modifier.size(28.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(track.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Hobby playlist tile: tap opens it, long press offers to delete the hobby. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HobbyTile(
    title: String,
    subtitle: String,
    coverUrl: String?,
    seed: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 148.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.width(size).pressScale(interaction)
            .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(Modifier.size(size)) {
            Artwork(coverUrl, seed, Modifier.fillMaxSize(), shape = TuneShapes.md)
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).clip(TuneShapes.pill).background(TuneColors.Surface.copy(alpha = 0.9f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = TuneColors.Navy, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle.replaceFirstChar { it.titlecase() }, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AddTile(label: String, onClick: () -> Unit, size: Dp = 148.dp) {
    val interaction = remember { MutableInteractionSource() }
    // One button (the whole tile, named by its label); the plus is decoration, not a second
    // unlabeled button (review-security-ux #8).
    Column(Modifier.width(size).pressScale(interaction).clickable(interaction, null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)) {
        Box(
            Modifier.size(size).clip(TuneShapes.md).border(1.5.dp, TuneColors.Taupe, TuneShapes.md).background(TuneColors.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp).clip(TuneShapes.circle).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null, tint = TuneColors.OnNavy, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1)
    }
}

@Composable
private fun LikedTile(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 128.dp) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.width(size).pressScale(interaction).clickable(interaction, null, onClick = onClick)) {
        Box(Modifier.size(size).clip(TuneShapes.md).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Favorite, null, tint = TuneColors.OnNavy, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text("Liked Songs", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1)
        Text("$count ${if (count == 1) "song" else "songs"}", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1)
    }
}
