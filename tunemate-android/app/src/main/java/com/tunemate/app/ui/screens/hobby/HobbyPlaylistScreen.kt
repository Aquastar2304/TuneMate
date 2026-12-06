package com.tunemate.app.ui.screens.hobby

import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.HobbyPatch
import com.tunemate.app.core.net.PlaylistDetail
import com.tunemate.app.core.net.TrackFeedback
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.notifications.openExactAlarmSettings
import com.tunemate.app.notifications.rememberNotificationPermission
import com.tunemate.app.offline.DownloadResult
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.LikeButton
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.CollectionPlayFab
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonList
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HobbyPlaylistScreen(route: Route.HobbyPlaylist) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val context = LocalContext.current
    val permission = rememberNotificationPermission()

    var detail by remember { mutableStateOf<PlaylistDetail?>(null) }
    var hobby by remember { mutableStateOf<HobbyOut?>(null) }
    var error by remember { mutableStateOf<ApiException?>(null) }
    var loading by remember { mutableStateOf(true) }
    var pulling by remember { mutableStateOf(false) }
    var regenerating by remember { mutableStateOf(false) }
    var reminderBusy by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val disliked = remember { mutableStateListOf<Long>() }

    suspend fun load(force: Boolean) {
        if (force) container.api.client.clearCache()
        try {
            val d = container.api.hobbyPlaylist(route.playlistId)
            container.likes.seed(d.tracks)
            detail = d
            error = null
            try {
                container.hobbies.hobbies().firstOrNull { it.id == d.hobbyId }?.let { hobby = it }
            } catch (_: ApiException) {
                // The playlist still shows; edit and reminder need the hobby (pull to refresh retries).
            }
        } catch (e: ApiException) {
            if (detail == null || force) error = e
            if (detail != null) toast.show(e.message, ToastKind.Warn)
        }
    }

    LaunchedEffect(route.playlistId, attempt) {
        loading = detail == null
        load(force = false)
        loading = false
    }

    val d = detail
    val hobbyId = d?.hobbyId
    // Context key is the PLAYLIST id (server resolves hobby:<playlistId> for Jump back in);
    // the hobby id travels separately for hobby feedback.
    val ctx = hobbyId?.let { "hobby:${route.playlistId}" }
    val window = DisplayOrder.windowIndex()
    val tracks: List<TrackOut> = remember(d, window) { d?.let { DisplayOrder.order(it.tracks, "hobby:${it.id}") }.orEmpty() }

    // "Play now" from a reminder (contract §3): collected, not checked once.
    val pending by navigator.pendingAutoplay.collectAsState()
    LaunchedEffect(pending, tracks) {
        if (tracks.isNotEmpty() && hobbyId != null && navigator.consumeAutoplay(route.playlistId)) {
            player.playTracks(tracks, 0, "hobby:${route.playlistId}", hobbyId = hobbyId)
        }
    }

    // Hobby skip/complete feedback (F-027) is sent by PlaybackService for every hobby play.

    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val downloadsList by container.downloads.items.collectAsState()
    val downloadProgress by container.downloads.progress.collectAsState()
    val remindersOff by container.settings.remindersOff.collectAsState(initial = false)
    val downloadedIds = remember(downloadsList) { downloadsList.map { it.track.id }.toSet() }
    val downloadingHere = tracks.any { it.id in downloadProgress }

    fun play(index: Int, shuffle: Boolean? = null) {
        val c = ctx ?: return
        if (tracks.none { it.canPlay || it.id in downloadedIds }) {
            toast.show("None of these songs can play right now.", ToastKind.Warn)
            return
        }
        player.playTracks(tracks, index, c, shuffle, hobbyId = hobbyId)
    }

    fun refreshPicks() {
        val current = detail ?: return
        if (regenerating) return
        regenerating = true
        scope.launch {
            try {
                val fresh = container.api.refreshHobbyPlaylist(current.id)
                container.likes.seed(fresh.tracks)
                detail = fresh
                disliked.clear()
                toast.show("Fresh picks are ready", ToastKind.Ok)
            } catch (e: ApiException) {
                toast.show(if (e.isWaking) "The server was waking up. Pull to refresh to see if it worked." else e.message, ToastKind.Warn)
                if (e.isWaking) load(force = true)
            } finally {
                regenerating = false
            }
        }
    }

    fun downloadAll() {
        val todo = tracks.filter { it.canDownload && it.id !in downloadedIds && it.id !in downloadProgress }
        if (todo.isEmpty()) {
            val any = tracks.any { it.canDownload }
            toast.show(if (any) "Every song that can be saved is on this phone" else "These songs can't be saved on your phone", if (any) ToastKind.Ok else ToastKind.Info)
            return
        }
        toast.show("Saving ${todo.size} ${if (todo.size == 1) "song" else "songs"}…")
        container.appScope.launch {
            var saved = 0
            var lastProblem: String? = null
            for (t in todo) {
                when (val r = container.downloads.download(t)) {
                    is DownloadResult.Saved -> saved++
                    is DownloadResult.NotAllowed -> lastProblem = r.reason
                    is DownloadResult.Failed -> lastProblem = r.message
                    DownloadResult.NoAccount -> return@launch
                    DownloadResult.Cancelled -> return@launch // the user stopped the batch
                }
            }
            if (lastProblem != null && saved < todo.size) toast.show("Saved $saved of ${todo.size}. $lastProblem", ToastKind.Warn)
            else toast.show("Saved $saved ${if (saved == 1) "song" else "songs"} on this phone", ToastKind.Ok)
        }
    }

    fun openEdit() {
        val h = hobby ?: run {
            toast.show("This hobby couldn't be loaded. Pull to refresh.", ToastKind.Warn)
            return
        }
        navigator.openOverlay(
            Overlay.Sheet(tag = "hobby-edit") { dismiss ->
                HobbyEditSheet(h, onSaved = { before, after ->
                    hobby = after
                    if (before.mood != after.mood) toast.showAction("Hobby saved", "Refresh picks") { refreshPicks() }
                    else toast.show("Hobby saved", ToastKind.Ok)
                }, dismiss = dismiss)
            }
        )
    }

    fun patchReminder(h: HobbyOut, on: Boolean) {
        val id = h.id ?: return
        reminderBusy = true
        hobby = h.copy(notificationsOn = on)
        scope.launch {
            try {
                hobby = container.hobbies.patch(id, HobbyPatch(notificationsOn = on))
                toast.show(if (on) "Reminder on" else "Reminder off", ToastKind.Ok)
            } catch (e: ApiException) {
                hobby = h
                toast.show(e.message, ToastKind.Warn)
            } finally {
                reminderBusy = false
            }
        }
    }

    fun setReminder(on: Boolean) {
        val h = hobby ?: return
        if (on && h.startTime.isNullOrBlank()) {
            openEdit()
            return
        }
        if (on && !permission.granted) {
            permission.request { granted ->
                if (granted) patchReminder(h, true)
                else toast.showAction("Allow notifications to get reminders", "Settings") { permission.openSettings() }
            }
            return
        }
        patchReminder(h, on)
    }

    fun confirmDelete() {
        val current = detail ?: return
        val h = hobby
        val id = current.hobbyId
        navigator.showDialog(
            DialogSpec(
                title = "Delete \"${current.name}\"?",
                message = "Its hobby${h?.let { " (${it.activity})" }.orEmpty()} and reminder go too.",
                confirmLabel = "Delete",
                destructive = true,
                onConfirm = {
                    scope.launch {
                        try {
                            container.hobbies.delete(id)
                            toast.show("Deleted ${current.name}", ToastKind.Ok)
                            navigator.pop()
                        } catch (e: ApiException) {
                            toast.show(if (e.isNotFound) "That hobby was already deleted" else e.message, ToastKind.Warn)
                            if (e.isNotFound) navigator.pop()
                        }
                    }
                },
            )
        )
    }

    fun openMore() {
        val current = detail ?: return
        navigator.openOverlay(
            Overlay.Sheet(tag = "hobby-more") { dismiss ->
                Column(Modifier.padding(bottom = 12.dp)) {
                    Text(
                        current.name, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 8.dp),
                    )
                    val icon: @Composable (androidx.compose.ui.graphics.vector.ImageVector) -> Unit = { Icon(it, null, tint = TuneColors.Navy) }
                    SheetRow("Edit hobby and reminder", { dismiss(); openEdit() }, leading = { icon(Icons.Rounded.Edit) })
                    SheetRow("Refresh picks", { dismiss(); refreshPicks() }, leading = { icon(Icons.Rounded.Refresh) })
                    SheetRow("Download all", { dismiss(); downloadAll() }, leading = { icon(Icons.Rounded.Download) })
                    SheetRow("Delete playlist and hobby", { dismiss(); confirmDelete() }, destructive = true,
                        leading = { Icon(Icons.Rounded.Delete, null, tint = TuneColors.Danger) })
                }
            }
        )
    }

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 400 } }

    Box(Modifier.fillMaxSize().background(Backdrop.page)) {
        when {
            loading && d == null -> PlaylistSkeleton()
            d == null -> Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp))
                val e = error
                if (e != null && e.isNotFound) {
                    EmptyState(
                        icon = Icons.Rounded.MusicOff,
                        title = "This playlist is gone",
                        message = "Its hobby may have been deleted.",
                        actionLabel = "Back",
                        onAction = { navigator.pop() },
                    )
                } else {
                    ErrorState(e?.message ?: "Couldn't load this playlist.", onRetry = { attempt++ }, offline = e?.isOffline == true)
                }
            }
            else -> TunePullToRefreshBox(
                isRefreshing = pulling,
                onRefresh = {
                    pulling = true
                    scope.launch {
                        load(force = true)
                        pulling = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x6),
                ) {
                    item(key = "hero") {
                        Hero(d, hobby, tracks)
                    }
                    item(key = "actions") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x3),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CollectionPlayFab(playContext = ctx, onPlay = { play(0) })
                            Spacer(Modifier.width(12.dp))
                            SecondaryButton("Shuffle", onClick = { play(0, shuffle = true) }, icon = Icons.Rounded.Shuffle)
                            Spacer(Modifier.weight(1f))
                            RefreshButton(regenerating) { refreshPicks() }
                            Box(contentAlignment = Alignment.Center) {
                                val allSaved = tracks.isNotEmpty() && tracks.filter { it.canDownload }.let { list -> list.isNotEmpty() && list.all { it.id in downloadedIds } }
                                TuneIconButton(
                                    if (allSaved) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    "Download all",
                                    onClick = { downloadAll() },
                                    enabled = !downloadingHere,
                                    tint = if (allSaved) TuneColors.Success else TuneColors.Navy,
                                )
                                if (downloadingHere) CircularProgressIndicator(Modifier.size(28.dp), color = TuneColors.Navy, strokeWidth = 2.dp)
                            }
                            TuneIconButton(Icons.Rounded.MoreVert, "More", onClick = { openMore() })
                        }
                    }
                    item(key = "reminder") {
                        ReminderCard(
                            hobby = hobby,
                            busy = reminderBusy,
                            remindersOff = remindersOff,
                            notificationsAllowed = permission.granted,
                            exactAllowed = container.reminders.canScheduleExact(),
                            onToggle = { setReminder(it) },
                            onEdit = { openEdit() },
                            onOpenSettings = { navigator.navigate(Route.Settings) },
                            onAllowNotifications = {
                                permission.request { ok -> if (!ok) permission.openSettings() }
                            },
                            onAllowExact = { openExactAlarmSettings(context) },
                        )
                    }
                    hobby?.sourceSentence?.takeIf { it.isNotBlank() }?.let { sentence ->
                        item(key = "source") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Spacing.gutter, vertical = 6.dp)
                                    .clip(TuneShapes.md)
                                    .background(TuneColors.Cream)
                                    .padding(14.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(Icons.Rounded.FormatQuote, null, tint = TuneColors.Navy, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("From your own words", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                                    Text("“$sentence”", style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = TuneColors.Navy)
                                }
                            }
                        }
                    }
                    if (tracks.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Rounded.MusicOff,
                                title = "This playlist came back empty",
                                message = "Try refreshing it.",
                                actionLabel = "Refresh picks",
                                onAction = { refreshPicks() },
                            )
                        }
                    } else {
                        item(key = "count") {
                            val total = tracks.sumOf { it.durationMs ?: 0L }
                            Text(
                                "${tracks.size} songs" + (if (total > 0) " · ${Format.totalMinutes(total)}" else "") +
                                    (d.generatedAt?.let { Format.relative(it).takeIf { r -> r.isNotBlank() }?.let { r -> " · made $r".lowercase() } } ?: ""),
                                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 8.dp),
                            )
                        }
                        itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { index, track ->
                            val item = playerState.item
                            val current = item != null && item.trackId == track.id && item.context == ctx
                            val isDisliked = track.id in disliked
                            TrackRow(
                                track = track,
                                onClick = { play(index) },
                                isCurrent = current,
                                isPlaying = current && playerState.isPlaying,
                                downloaded = track.id in downloadedIds,
                                onMore = { navigator.openOverlay(Overlay.TrackActions(track, ctx)) },
                                trailing = {
                                    TuneIconButton(
                                        if (isDisliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt,
                                        if (isDisliked) "Marked as not right" else "Not right for this hobby",
                                        onClick = {
                                            if (isDisliked || hobbyId == null) return@TuneIconButton
                                            disliked.add(track.id)
                                            scope.launch {
                                                try {
                                                    container.api.trackFeedback(TrackFeedback(track.id, hobbyId, "dislike"))
                                                    toast.showAction("Got it. Fewer like this next time.", "Refresh picks") { refreshPicks() }
                                                } catch (e: ApiException) {
                                                    disliked.remove(track.id)
                                                    toast.show(e.message, ToastKind.Warn)
                                                }
                                            }
                                        },
                                        tint = if (isDisliked) TuneColors.Navy else TuneColors.TextSecondary,
                                        size = 40.dp,
                                        iconSize = 20.dp,
                                    )
                                    LikeButton(track.id, hobbyId = hobbyId, size = 40.dp)
                                },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }

        // Top bar: back + more, with a compact title once the hero scrolls away.
        val barAlpha by animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "barAlpha")
        Row(
            Modifier
                .fillMaxWidth()
                .background(TuneColors.Paper.copy(alpha = barAlpha))
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { navigator.pop() })
            AnimatedVisibility(scrolled && d != null, modifier = Modifier.weight(1f), enter = fadeIn(), exit = fadeOut()) {
                Text(d?.name.orEmpty(), style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!(scrolled && d != null)) Spacer(Modifier.weight(1f))
            if (d != null) TuneIconButton(Icons.Rounded.MoreVert, "More", onClick = { openMore() })
        }
    }
}

@Composable
private fun Hero(d: PlaylistDetail, hobby: HobbyOut?, tracks: List<TrackOut>) {
    val cover = tracks.firstOrNull { DisplayOrder.isRealArt(it.coverUrl) }?.coverUrl
        ?: d.coverUrl
        ?: tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(TuneColors.Cream, TuneColors.Paper)))
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 56.dp, start = Spacing.gutter, end = Spacing.gutter),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            url = cover,
            seedId = d.id,
            modifier = Modifier.fillMaxWidth(0.6f).aspectRatio(1f).shadow(16.dp, TuneShapes.md),
            shape = TuneShapes.md,
            contentDescription = null,
        )
        Spacer(Modifier.height(Spacing.x5))
        Text("HOBBY PLAYLIST", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
        Spacer(Modifier.height(4.dp))
        Text(d.name, style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy, textAlign = TextAlign.Center)
        if (hobby != null) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                MoodPill(hobby.mood)
                Spacer(Modifier.width(8.dp))
                val time = HobbyVocab.windowText(hobby.startTime, hobby.endTime)
                Text(
                    listOfNotNull("For ${hobby.activity}", HobbyVocab.daysText(hobby.days), time).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RefreshButton(busy: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "refreshSpin")
    val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "spin")
    TuneIconButton(
        Icons.Rounded.Refresh,
        if (busy) "Refreshing picks" else "Refresh picks",
        onClick = onClick,
        enabled = !busy,
        modifier = if (busy) Modifier.rotate(spin) else Modifier,
    )
}

@Composable
private fun ReminderCard(
    hobby: HobbyOut?,
    busy: Boolean,
    remindersOff: Boolean,
    notificationsAllowed: Boolean,
    exactAllowed: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onOpenSettings: () -> Unit,
    onAllowNotifications: () -> Unit,
    onAllowExact: () -> Unit,
) {
    if (hobby == null) return
    val hasTime = !hobby.startTime.isNullOrBlank()
    val on = hasTime && hobby.notificationsOn
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.gutter, vertical = 6.dp)
            .clip(TuneShapes.md)
            .background(TuneColors.Surface)
            .animateContentSize()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsActive, null, tint = if (on) TuneColors.Navy else TuneColors.TextSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            SwitchRow(
                title = "Reminder",
                subtitle = if (hasTime) "${HobbyVocab.timeText(hobby.startTime)} · ${HobbyVocab.daysText(hobby.days)}" else "Add a time to get a reminder",
                checked = on,
                enabled = !busy,
                onChange = onToggle,
                modifier = Modifier.weight(1f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(34.dp))
            TuneTextButton(if (hasTime) "Change time and days" else "Add a time", onEdit)
        }
        AnimatedVisibility(on, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column {
                when {
                    remindersOff -> Hint("Reminders are turned off on this phone.", "Settings", onOpenSettings)
                    !notificationsAllowed -> Hint("Notifications are blocked, so this reminder can't show.", "Allow", onAllowNotifications)
                    !exactAllowed -> Hint("Reminders may arrive a few minutes late.", "Allow exact times", onAllowExact)
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 34.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = TuneColors.Warning, modifier = Modifier.weight(1f))
        TuneTextButton(action, onAction)
    }
}

@Composable
private fun PlaylistSkeleton() {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SkeletonBox(Modifier.fillMaxWidth(0.6f).aspectRatio(1f), TuneShapes.md)
        Spacer(Modifier.height(Spacing.x5))
        SkeletonBox(Modifier.fillMaxWidth(0.5f).height(24.dp), TuneShapes.xs)
        Spacer(Modifier.height(10.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.35f).height(14.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.x5))
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
            SkeletonBox(Modifier.size(56.dp), TuneShapes.circle)
            Spacer(Modifier.width(12.dp))
            SkeletonBox(Modifier.width(120.dp).height(52.dp), TuneShapes.pill)
        }
        Spacer(Modifier.height(Spacing.x4))
        SkeletonList(rows = 6)
    }
}
