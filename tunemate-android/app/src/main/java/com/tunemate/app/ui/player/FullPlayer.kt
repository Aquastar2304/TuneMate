package com.tunemate.app.ui.player

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.tunemate.app.core.prefs.ArtworkMode
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.playback.PlayerUiState
import com.tunemate.app.playback.RepeatMode
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.LikeButton
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.PlayerTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Last artwork mode seen, so reopening the player does not flash the default mode for a frame. */
private var lastArtworkMode: ArtworkMode = ArtworkMode.Turntable

/**
 * The dark immersive full player (DESIGN_SYSTEM.md §8.3). AppScaffold hosts it inside the shared
 * transition scope, so the artwork morphs from the mini player via `Modifier.sharedArtwork()`.
 *
 * - Background: vertical gradient tinted from the cover (Palette), crossfading on track change.
 * - Artwork: Turntable / Disc / Cover (Settings or the artwork-style button); horizontal swipe
 *   on it goes to the next / previous song with a spring.
 * - Drag down anywhere above the seek bar to collapse (follows the finger, scales to 0.92).
 * - Closes itself when the queue is emptied.
 */
@Composable
fun FullPlayer(onCollapse: () -> Unit) {
    val player = LocalPlayer.current
    val navigator = LocalNavigator.current
    val container = LocalAppContainer.current
    // Everything but the 250 ms position ticks: the seek bar collects those itself, so the
    // whole player (artwork subcomposition included) no longer recomposes 4 times a second
    // (review-security-ux #11).
    val rawState = player.state.collectAsState()
    val state by remember(rawState) {
        derivedStateOf(structuralEqualityPolicy()) { rawState.value.withoutTicks() }
    }
    val item = state.item
    val animate = rememberAnimationsEnabled()
    val mode by remember(container) {
        container.settings.artworkMode.onEach { lastArtworkMode = it }
    }.collectAsState(initial = lastArtworkMode)
    val colors = rememberArtworkColors(item)
    val base by animateColorAsState(colors.base, tween(Motion.EXTRA_LONG), label = "playerBase")
    val glow by animateColorAsState(colors.glow, tween(Motion.EXTRA_LONG), label = "playerGlow")
    val collapse by rememberUpdatedState(onCollapse)

    // The track disappeared (queue cleared, signed out): close rather than show an empty player.
    val connected = state.connected
    val empty = item == null
    LaunchedEffect(connected, empty) {
        if (connected && empty) {
            delay(400)
            collapse()
        }
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dragY = remember { Animatable(0f) }
    var heightPx by remember { mutableIntStateOf(1) }
    val collapseDrag = rememberDraggableState { delta ->
        scope.launch { dragY.snapTo((dragY.value + delta).coerceAtLeast(0f)) }
    }
    val flingPx = with(density) { 1200.dp.toPx() }
    val cornerPx = with(density) { 24.dp.toPx() }

    PlayerTheme {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
                .graphicsLayer {
                    val f = (dragY.value / heightPx).coerceIn(0f, 1f)
                    translationY = dragY.value
                    val s = 1f - 0.08f * (f * 2f).coerceAtMost(1f)
                    scaleX = s
                    scaleY = s
                    shape = RoundedCornerShape(cornerPx * (f * 6f).coerceAtMost(1f))
                    clip = true
                }
                .background(Brush.verticalGradient(0f to base, 0.45f to lerp(base, PlayerColors.Abyss, 0.5f), 1f to PlayerColors.Abyss))
                // Swallow taps so nothing underneath reacts, without merging the whole player
                // into one unlabeled no-op "Button" for TalkBack (review #2).
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            // Soft glow behind the artwork.
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height * 0.36f)
                val r = size.width * 0.7f
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.18f), Color.Transparent), c, r), r, c)
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp),
            ) {
                // Everything above the seek bar collapses on a downward drag.
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .draggable(
                            state = collapseDrag,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity ->
                                if (dragY.value > heightPx * 0.25f || velocity > flingPx) collapse()
                                else dragY.animateTo(0f, Motion.dragSettle())
                            },
                        ),
                ) {
                    PlayerHeader(
                        item = item,
                        state = state,
                        onCollapse = collapse,
                        onSleep = { navigator.openOverlay(Overlay.SleepTimer) },
                        onMore = { np -> navigator.openOverlay(Overlay.TrackActions(np.toTrackOut(), np.context)) },
                    )
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (item != null) {
                            SwipeableArtwork(item, state, mode, glow, animate)
                        }
                    }
                    if (item != null) {
                        TitleBlock(
                            item = item,
                            onArtist = { artist ->
                                navigator.navigate(Route.Artist(artist))
                                collapse()
                            },
                            onCredits = {
                                navigator.openOverlay(Overlay.Sheet(tag = "player-credits", dark = true) { dismiss -> CreditSheet(item, dismiss) })
                            },
                        )
                        Spacer(Modifier.height(4.dp))
                        ActionRow(
                            item = item,
                            mode = mode,
                            onAddToPlaylist = { navigator.openOverlay(Overlay.AddToPlaylist(listOf(item.trackId))) },
                            onArtworkStyle = {
                                navigator.openOverlay(Overlay.Sheet(tag = "artwork-style", dark = true) { dismiss ->
                                    ArtworkModeSheet(
                                        current = mode,
                                        onPick = { m -> container.appScope.launch { container.settings.setArtworkMode(m) } },
                                        dismiss = dismiss,
                                    )
                                })
                            },
                            onQueue = { navigator.openOverlay(Overlay.Queue) },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = state.error != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Text(
                        state.error.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = PlayerColors.Danger,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
                LiveSeekBar(enabled = item != null)
                Spacer(Modifier.height(12.dp))
                TransportRow(
                    state = state,
                    onShuffle = { player.setShuffle(!state.shuffle) },
                    onPrevious = player::previous,
                    onToggle = player::toggle,
                    onNext = player::next,
                    onRepeat = player::cycleRepeat,
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun PlayerHeader(
    item: NowPlaying?,
    state: PlayerUiState,
    onCollapse: () -> Unit,
    onSleep: () -> Unit,
    onMore: (NowPlaying) -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerIconButton(Icons.Rounded.KeyboardArrowDown, "Close the full player", onCollapse, tint = PlayerColors.Text, iconSize = 30.dp)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "PLAYING FROM",
                style = MaterialTheme.typography.labelSmall,
                color = PlayerColors.TextDim,
                maxLines = 1,
            )
            Text(
                contextLabel(item),
                style = MaterialTheme.typography.labelLarge,
                color = PlayerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SleepButton(state.sleep, onSleep)
        if (item != null && !item.isRecording) {
            PlayerIconButton(Icons.Rounded.MoreVert, "More options", { onMore(item) }, tint = PlayerColors.Text)
        }
    }
}

private fun PlayerUiState.withoutTicks(): PlayerUiState = copy(positionMs = 0, bufferedMs = 0)

/** The seek bar, the only part of the player that follows the position ticks. */
@Composable
private fun LiveSeekBar(enabled: Boolean) {
    val player = LocalPlayer.current
    val live by player.state.collectAsState()
    SeekBar(
        positionMs = live.positionMs,
        durationMs = live.durationMs,
        bufferedMs = live.bufferedMs,
        enabled = enabled,
        onSeek = player::seekTo,
    )
}

/** The artwork, sized to the space left, with horizontal swipe for next / previous. */
@Composable
private fun SwipeableArtwork(item: NowPlaying, state: PlayerUiState, mode: ArtworkMode, glow: Color, animate: Boolean) {
    val player = LocalPlayer.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val swipeX = remember { Animatable(0f) }
    var widthPx by remember { mutableIntStateOf(1) }
    val canNext = state.index < state.queue.lastIndex || state.repeat != RepeatMode.Off
    val latestCanNext by rememberUpdatedState(canNext)
    val flingPx = with(density) { 900.dp.toPx() }
    val swipe = rememberDraggableState { delta ->
        // Rubber-band when there is nothing to go to.
        val resisted = if (delta < 0 && swipeX.value <= 0f && !latestCanNext) delta * 0.3f else delta
        scope.launch { swipeX.snapTo(swipeX.value + resisted) }
    }
    // A short fade-in when the artwork style changes (not on first show, where the morph runs).
    val modeAlpha = remember { Animatable(1f) }
    val shownMode = remember { intArrayOf(mode.ordinal) }
    LaunchedEffect(mode) {
        if (shownMode[0] != mode.ordinal) {
            shownMode[0] = mode.ordinal
            modeAlpha.snapTo(0f)
            modeAlpha.animateTo(1f, tween(Motion.MEDIUM))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        val side = min(maxWidth * (if (mode == ArtworkMode.Square) 0.92f else 0.96f), maxHeight)
        Box(
            Modifier
                .size(side)
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .draggable(
                    state = swipe,
                    orientation = Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        val x = swipeX.value
                        val threshold = widthPx * 0.28f
                        val goNext = latestCanNext && (x < -threshold || (velocity < -flingPx && x < 0f))
                        val goPrev = x > threshold || (velocity > flingPx && x > 0f)
                        when {
                            goNext -> {
                                swipeX.animateTo(-widthPx * 1.1f, tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate))
                                player.next()
                                swipeX.snapTo(widthPx * 0.6f)
                                swipeX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 400f))
                            }
                            goPrev && player.state.value.positionMs > 3_000L -> {
                                // Previous restarts the song first: no slide, just settle back.
                                player.previous()
                                swipeX.animateTo(0f, Motion.dragSettle())
                            }
                            goPrev -> {
                                swipeX.animateTo(widthPx * 1.1f, tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate))
                                player.previous()
                                swipeX.snapTo(-widthPx * 0.6f)
                                swipeX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 400f))
                            }
                            else -> swipeX.animateTo(0f, Motion.dragSettle())
                        }
                    },
                )
                .graphicsLayer {
                    val f = (abs(swipeX.value) / widthPx).coerceAtMost(1f)
                    translationX = swipeX.value
                    rotationZ = swipeX.value / widthPx * 5f
                    alpha = (1f - 0.6f * f) * modeAlpha.value
                },
            contentAlignment = Alignment.Center,
        ) {
            PlayerArtwork(
                item = item,
                mode = mode,
                playing = state.isPlaying,
                glow = glow,
                animate = animate,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun TitleBlock(item: NowPlaying, onArtist: (String) -> Unit, onCredits: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(
            targetState = item,
            contentKey = { it.mediaId },
            transitionSpec = {
                (slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 4 } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                    fadeOut(tween(Motion.MICRO + 50)) using SizeTransform(clip = false)
            },
            modifier = Modifier.weight(1f),
            label = "title",
        ) { shown ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    shown.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = PlayerColors.Text,
                    maxLines = 1,
                    modifier = Modifier.semantics { heading() }.basicMarquee(),
                )
                val canOpenArtist = !shown.isRecording && shown.artist.isNotBlank()
                Text(
                    shown.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = PlayerColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = canOpenArtist, role = Role.Button, onClickLabel = "Open artist") { onArtist(shown.artist) }
                        .padding(vertical = 2.dp),
                )
                val credit = shown.credit?.takeIf { it.isNotBlank() } ?: shown.license?.takeIf { it.isNotBlank() }
                if (credit != null && !shown.isRecording) {
                    Row(
                        Modifier
                            .padding(top = 2.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button, onClickLabel = "Show credits", onClick = onCredits)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Info, null, tint = PlayerColors.TextDim, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(credit, style = MaterialTheme.typography.labelMedium, color = PlayerColors.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (!item.isRecording) {
            LikeButton(item.trackId, tint = PlayerColors.Text, hobbyId = item.hobbyId)
        }
    }
}

@Composable
private fun ActionRow(
    item: NowPlaying,
    mode: ArtworkMode,
    onAddToPlaylist: () -> Unit,
    onArtworkStyle: () -> Unit,
    onQueue: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!item.isRecording) {
            PlayerDownloadButton(item)
            PlayerIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist", onAddToPlaylist)
        }
        val modeIcon = when (mode) {
            ArtworkMode.Turntable -> Icons.Rounded.Album
            ArtworkMode.Disc -> Icons.Rounded.Adjust
            ArtworkMode.Square -> Icons.Rounded.CropSquare
        }
        PlayerIconButton(modeIcon, "Artwork style", onArtworkStyle)
        PlayerIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", onQueue)
    }
}

@Composable
private fun TransportRow(
    state: PlayerUiState,
    onShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onRepeat: () -> Unit,
) {
    val hasItem = state.item != null
    val canNext = state.index < state.queue.lastIndex || state.repeat != RepeatMode.Off
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleIconButton(Icons.Rounded.Shuffle, "Shuffle", state.shuffle, onShuffle)
        GlassIconButton(Icons.Rounded.SkipPrevious, "Previous", onPrevious, enabled = hasItem)
        PlayPauseButton(
            // Pause glyph while buffering after Play (the user's intent), with the spinning ring.
            playing = state.isPlaying || (state.isBuffering && state.playWhenReady),
            buffering = state.isBuffering,
            onClick = onToggle,
            enabled = hasItem,
        )
        GlassIconButton(Icons.Rounded.SkipNext, "Next", onNext, enabled = hasItem && canNext)
        ToggleIconButton(
            icon = if (state.repeat == RepeatMode.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            contentDescription = "Repeat",
            active = state.repeat != RepeatMode.Off,
            onClick = onRepeat,
            stateLabel = when (state.repeat) {
                RepeatMode.Off -> "Off"
                RepeatMode.All -> "Repeat all"
                RepeatMode.One -> "Repeat this song"
            },
        )
    }
}
