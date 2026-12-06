package com.tunemate.app.ui.screens.foryou

import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SectionHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TonalButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.home.HobbyTime
import com.tunemate.app.ui.screens.home.Messages
import com.tunemate.app.ui.screens.home.MixRail
import com.tunemate.app.ui.screens.home.MixRailSkeleton
import com.tunemate.app.ui.screens.home.RemindersCard
import com.tunemate.app.ui.screens.home.TuneRefreshBox
import com.tunemate.app.ui.screens.home.UpNextCard
import com.tunemate.app.ui.screens.home.rememberNowMs
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * For You (F-024, F-026, F-054..F-056): the hobby side of TuneMate plus today's personal mixes.
 * "Describe your routine", the reminders card, Up next, the hobby playlist cards (long press and
 * drag onto the bin to delete, with a confirmation), "Regenerate all", then Made just for you and
 * Daily mixes. Tapping the tab again scrolls to the top.
 */
@Composable
fun ForYouScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val chrome = LocalChromePadding.current

    val session by container.session.state.collectAsState()
    val uid = (session as? SessionState.SignedIn)?.session?.userId ?: 0L
    val vm: ForYouViewModel = viewModel(key = "foryou:$uid") { ForYouViewModel(container) }
    val state by vm.state.collectAsState()
    val listState = rememberLazyListState()
    val nowMs by rememberNowMs()
    val window = DisplayOrder.windowIndex(nowMs)
    val localNow = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), ZoneId.systemDefault())

    LaunchedEffect(Unit) { vm.refreshIfStale() }
    LaunchedEffect(navigator) {
        navigator.reselect.collect { tab -> if (tab == Tab.ForYou) listState.animateScrollToItem(0) }
    }

    // Same display order as Home and the Mix screen (one shared set of leads).
    // "Not for me" songs leave every mix at once (F-057).
    val recoHidden by container.recoHidden.ids.collectAsState()
    val mixes = remember(state.reco, state.daily, window, recoHidden) {
        val used = mutableSetOf<Long>()
        val reco = state.reco?.collections.orEmpty().map { c -> c.copy(tracks = c.tracks.filter { it.id !in recoHidden }) }
        val daily = state.daily?.playlists.orEmpty().map { p -> p.copy(tracks = p.tracks.filter { it.id !in recoHidden }) }
        DisplayOrder.arrange(reco, "mix", nowMs, used) to DisplayOrder.arrange(daily, "daily", nowMs, used)
    }
    val hobbies = state.hobbies
    val playlistFor: (Long?) -> PlaylistOut? = { id -> state.playlists.firstOrNull { it.hobbyId == id } }
    val upNext = remember(hobbies, nowMs) {
        hobbies.orEmpty().mapNotNull { h -> HobbyTime.minutesUntil(h, localNow)?.let { h to it } }.minByOrNull { it.second }
    }

    // Drag-to-bin state.
    var dragging by remember { mutableStateOf<HobbyOut?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var binBounds by remember { mutableStateOf<Rect?>(null) }
    val pad = with(density) { 28.dp.toPx() }
    val overBin = dragging != null && binBounds?.let {
        Rect(it.left - pad, it.top - pad, it.right + pad, it.bottom + pad).contains(finger)
    } == true

    val confirmDelete: (HobbyOut) -> Unit = { hobby ->
        val id = hobby.id
        if (id != null) {
            val name = playlistFor(id)?.name ?: hobby.activity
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

    val currentConfirm by rememberUpdatedState(confirmDelete)

    Box(Modifier.fillMaxSize().background(Backdrop.page)) {
        TuneRefreshBox(refreshing = state.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                userScrollEnabled = dragging == null,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x6),
            ) {
                item(key = "title") {
                    Column(
                        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                            .padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.x6, bottom = Spacing.x2),
                    ) {
                        Text("FOR YOUR HOBBIES", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
                        Text("For You", style = MaterialTheme.typography.displaySmall, color = TuneColors.Navy)
                        Text(Messages.messageFor("hobbies", nowMs), style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                    }
                }

                val error = state.error
                if (error != null && hobbies == null) {
                    item(key = "error") { ErrorState(error.message, onRetry = vm::refresh, offline = error.isOffline, modifier = Modifier.animateItem()) }
                    return@LazyColumn
                }
                if (hobbies == null) {
                    item(key = "skeleton") { ForYouSkeleton() }
                    return@LazyColumn
                }

                item(key = "describe") {
                    DescribeCard(
                        hasHobbies = hobbies.isNotEmpty(),
                        hasSavedReview = state.hasSavedReview,
                        onDescribe = { navigator.navigate(Route.HobbyInput) },
                        onContinue = { navigator.navigate(Route.HobbyReview) },
                        modifier = Modifier.animateItem(),
                    )
                }
                item(key = "reminders") {
                    RemindersCard(hasTimedHobbies = hobbies.any { it.startTime != null && it.notificationsOn })
                }
                upNext?.let { (hobby, minutes) ->
                    item(key = "upnext") {
                        UpNextCard(
                            hobby, minutes, playlistFor(hobby.id),
                            onOpen = { navigator.navigate(Route.HobbyPlaylist(it.id)) },
                            modifier = Modifier.animateItem().padding(horizontal = Spacing.gutter, vertical = Spacing.x2),
                        )
                    }
                }

                if (hobbies.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Tell TuneMate about your week",
                            message = "Describe your routine in your own words and get a playlist for every hobby.",
                            // No button here: the Describe card above already offers
                            // "Describe my routine" (QA screens D11: two identical CTAs).
                            modifier = Modifier.animateItem(),
                        )
                    }
                } else {
                    item(key = "hobbies-head") {
                        Column(Modifier.animateItem().padding(top = Spacing.section)) {
                            SectionHeader(
                                "Your hobby playlists",
                                subtitle = "${hobbies.size} ${if (hobbies.size == 1) "activity" else "activities"} · hold a card to delete it",
                            )
                            Spacer(Modifier.height(Spacing.headerToContent))
                            val regen = state.regenerating
                            Row(Modifier.padding(horizontal = Spacing.gutter), horizontalArrangement = Arrangement.spacedBy(Spacing.x2)) {
                                TonalButton(
                                    if (regen != null) "Regenerating ${regen.first} of ${regen.second}" else "Regenerate all",
                                    icon = Icons.Rounded.Refresh,
                                    loading = regen != null,
                                    enabled = regen == null && state.playlists.isNotEmpty(),
                                    onClick = {
                                        scope.launch {
                                            val (ok, total, err) = vm.regenerateAll()
                                            when {
                                                total == 0 -> Unit
                                                ok == total -> toast.show("All $total playlists refreshed", ToastKind.Ok)
                                                ok > 0 -> toast.show("Refreshed $ok of $total playlists", ToastKind.Warn)
                                                else -> toast.show(err?.message ?: "Could not refresh your playlists", ToastKind.Warn)
                                            }
                                        }
                                    },
                                )
                                OutlineButton("Add more", icon = Icons.Rounded.Add, onClick = { navigator.navigate(Route.HobbyInput) })
                            }
                            Spacer(Modifier.height(Spacing.x3))
                        }
                    }
                    hobbies.chunked(2).forEach { pair ->
                        val rowDragging = pair.any { it.id == dragging?.id }
                        item(key = "hrow:${pair.joinToString(",") { "${it.id}" }}") {
                            Row(
                                Modifier.animateItem().zIndex(if (rowDragging) 1f else 0f)
                                    .padding(horizontal = Spacing.gutter, vertical = Spacing.gridGap / 2),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap),
                            ) {
                                pair.forEach { hobby -> key(hobby.id) {
                                    val isDragged = dragging?.id == hobby.id
                                    var start by remember { mutableStateOf(Rect.Zero) }
                                    val lift by animateFloatAsState(if (isDragged) 1.05f else 1f, Motion.lift(), label = "lift")
                                    HobbyGridCard(
                                        hobby = hobby,
                                        playlist = playlistFor(hobby.id),
                                        gap = HobbyTime.formatGap(HobbyTime.minutesUntil(hobby, localNow)),
                                        onClick = {
                                            val pl = playlistFor(hobby.id)
                                            if (pl != null) navigator.navigate(Route.HobbyPlaylist(pl.id))
                                            else toast.show("This playlist is still being made")
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .onGloballyPositioned { start = it.boundsInRoot() }
                                            .pointerInput(hobby.id) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { at ->
                                                        dragging = hobby
                                                        dragOffset = Offset.Zero
                                                        finger = start.topLeft + at
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                    onDrag = { change, amount ->
                                                        change.consume()
                                                        dragOffset += amount
                                                        finger += amount
                                                    },
                                                    onDragEnd = {
                                                        val dropped = dragging
                                                        val drop = binBounds?.let {
                                                            Rect(it.left - pad, it.top - pad, it.right + pad, it.bottom + pad).contains(finger)
                                                        } == true
                                                        dragging = null
                                                        dragOffset = Offset.Zero
                                                        if (drop && dropped != null) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            currentConfirm(dropped)
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        dragging = null
                                                        dragOffset = Offset.Zero
                                                    },
                                                )
                                            }
                                            .zIndex(if (isDragged) 1f else 0f)
                                            .graphicsLayer {
                                                if (isDragged) {
                                                    translationX = dragOffset.x
                                                    translationY = dragOffset.y
                                                    shadowElevation = 16.dp.toPx()
                                                    alpha = if (overBin) 0.6f else 1f
                                                }
                                                scaleX = lift
                                                scaleY = lift
                                            },
                                    )
                                } }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                // Personal mixes.
                val reco = state.reco
                val locked = reco?.lockedReason
                if (locked != null) {
                    item(key = "locked") { LockedCard(locked, onSettings = { navigator.navigate(Route.Settings) }, modifier = Modifier.animateItem()) }
                } else if (!reco?.needs.isNullOrBlank()) {
                    item(key = "needs") {
                        SurfaceCard(Modifier.animateItem().fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.section), outlined = true) {
                            Column {
                                Text("Made just for you", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                                Spacer(Modifier.height(4.dp))
                                Text(reco?.needs.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                                Spacer(Modifier.height(12.dp))
                                TonalButton("Tell us what you like", onClick = { navigator.navigate(Route.Profile) })
                            }
                        }
                    }
                }
                if (reco == null && state.daily == null) {
                    item(key = "mix-skeleton") { Column(Modifier.padding(top = Spacing.section)) { MixRailSkeleton() } }
                }
                if (mixes.first.isNotEmpty()) {
                    item(key = "made") {
                        Column(Modifier.animateItem().padding(top = Spacing.section)) {
                            SectionHeader(
                                "Made just for you",
                                subtitle = if (reco?.personalised == false) "personalisation is off" else Messages.messageFor("madeForYou", nowMs),
                            )
                            Spacer(Modifier.height(Spacing.headerToContent))
                            MixRail(mixes.first, prefix = "reco")
                        }
                    }
                }
                if (mixes.second.isNotEmpty()) {
                    item(key = "daily") {
                        Column(Modifier.animateItem().padding(top = Spacing.section)) {
                            SectionHeader("Daily mixes", subtitle = Messages.messageFor("daily", nowMs))
                            Spacer(Modifier.height(Spacing.headerToContent))
                            MixRail(mixes.second, prefix = "daily", tintOffset = 1)
                        }
                    }
                }
            }
        }

        // The bin appears while a card is held.
        AnimatedVisibility(
            visible = dragging != null,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = chrome.calculateBottomPadding() + Spacing.x4),
            enter = slideInVertically(tween(Motion.MEDIUM)) { it } + fadeIn(tween(Motion.SHORT)),
            exit = slideOutVertically(tween(Motion.SHORT)) { it } + fadeOut(tween(Motion.SHORT)),
        ) {
            val binScale by animateFloatAsState(if (overBin) 1.2f else 1f, Motion.lift(), label = "bin")
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .onGloballyPositioned { binBounds = it.boundsInRoot() }
                        .scale(binScale)
                        .size(72.dp)
                        .clip(TuneShapes.circle)
                        .background(if (overBin) TuneColors.Danger else TuneColors.Navy),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = TuneColors.OnNavy, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (overBin) "Release to delete" else "Drag here to delete",
                    style = MaterialTheme.typography.labelMedium,
                    color = TuneColors.Navy,
                    modifier = Modifier.clip(TuneShapes.pill).background(TuneColors.Surface).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DescribeCard(
    hasHobbies: Boolean,
    hasSavedReview: Boolean,
    onDescribe: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SurfaceCard(modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x2), color = TuneColors.Cream, padding = 20.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(TuneShapes.circle).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.EditNote, null, tint = TuneColors.OnNavy)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (hasHobbies) "Add to your routine" else "Describe your routine",
                        style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy,
                    )
                    Text(
                        "Write about your week in your own words. TuneMate finds the hobbies and makes a playlist for each.",
                        style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.x2), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(if (hasHobbies) "Add hobbies" else "Describe my routine", onClick = onDescribe)
                if (hasSavedReview) TuneTextButton("Continue review", onClick = onContinue)
            }
        }
    }
}

@Composable
private fun HobbyGridCard(hobby: HobbyOut, playlist: PlaylistOut?, gap: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .background(TuneColors.Surface)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
            .padding(10.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Artwork(playlist?.coverUrl, playlist?.id ?: (hobby.id ?: 0L), Modifier.fillMaxSize(), shape = TuneShapes.sm)
            Text(
                gap,
                style = MaterialTheme.typography.labelSmall,
                color = TuneColors.Navy,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(TuneShapes.pill)
                    .background(TuneColors.Surface.copy(alpha = 0.92f)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            playlist?.name ?: hobby.activity.replaceFirstChar { it.titlecase() },
            style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(hobby.mood.replaceFirstChar { it.titlecase() }, hobby.startTime).joinToString(" · ") +
                (playlist?.let { " · ${it.trackCount} songs" } ?: ""),
            style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (hobby.sourceSentence.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "“${hobby.sourceSentence}”",
                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                color = TuneColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LockedCard(reason: String, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    SurfaceCard(modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.section), outlined = true) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, null, tint = TuneColors.Navy, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (reason == "minor") "Personal mixes are off for under-18 listeners" else "Personalisation is off",
                    style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                )
                Text(
                    if (reason == "minor") "You still get daily mixes and everything new on TuneMate."
                    else "Mixes use what's new on TuneMate instead of your listening. Turn personalisation on in Settings.",
                    style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
                )
                if (reason != "minor") {
                    Spacer(Modifier.height(8.dp))
                    TuneTextButton("Open settings", onClick = onSettings)
                }
            }
        }
    }
}

@Composable
private fun ForYouSkeleton() {
    Column(Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x2)) {
        SkeletonBox(Modifier.fillMaxWidth().height(150.dp), TuneShapes.md)
        Spacer(Modifier.height(Spacing.section))
        SkeletonBox(Modifier.width(180.dp).height(20.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.headerToContent))
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                SkeletonBox(Modifier.weight(1f).aspectRatio(0.78f), TuneShapes.md)
                SkeletonBox(Modifier.weight(1f).aspectRatio(0.78f), TuneShapes.md)
            }
            Spacer(Modifier.height(Spacing.gridGap))
        }
    }
}
