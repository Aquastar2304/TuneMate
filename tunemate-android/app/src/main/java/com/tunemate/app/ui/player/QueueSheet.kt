package com.tunemate.app.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.tunemate.app.core.data.Format
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.playback.RepeatMode
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.rememberLocalCover
import com.tunemate.app.ui.components.EqualizerBars
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One queue row with a key that stays stable while rows move (same song twice gets #2). */
@Immutable
private data class QueueEntry(val key: String, val item: NowPlaying)

private fun entriesOf(queue: List<NowPlaying>): List<QueueEntry> {
    val seen = HashMap<String, Int>()
    return queue.map { np ->
        val n = (seen[np.mediaId] ?: 0) + 1
        seen[np.mediaId] = n
        QueueEntry("q:${np.mediaId}#$n", np)
    }
}

private const val KEY_NOW = "h:now"
private const val KEY_NEXT = "h:next"
private const val KEY_EARLIER = "h:earlier"

/**
 * Queue over the full player (dark sheet): now playing, "Up next" with drag handles (long-press
 * the handle, then drag) and swipe-to-remove, earlier songs to jump back to, shuffle / repeat
 * toggles and "Clear queue". Reorders and removals show at once and are sent to the player.
 */
@Composable
fun QueueSheet(dismiss: () -> Unit) {
    val player = LocalPlayer.current
    val navigator = LocalNavigator.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val state by player.state.collectAsState()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Local mirror of the queue so drags and removals show without waiting for the service.
    val entries = remember { mutableStateListOf<QueueEntry>() }
    var current by remember { mutableIntStateOf(-1) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var lastDragEnd by remember { mutableLongStateOf(0L) }
    // The queue as it was when a drop was sent: ignore it until the service reports the move.
    var staleQueue by remember { mutableStateOf<List<NowPlaying>?>(null) }

    val idle = draggingKey == null
    LaunchedEffect(state.queue, state.index, idle) {
        if (!idle) return@LaunchedEffect
        if (staleQueue != null && staleQueue === state.queue) {
            current = state.index
            return@LaunchedEffect
        }
        staleQueue = null
        val fresh = entriesOf(state.queue)
        if (fresh != entries.toList()) {
            entries.clear()
            entries.addAll(fresh)
        }
        current = state.index
    }

    val edgePx = with(density) { 56.dp.toPx() }
    val latestCurrent by rememberUpdatedState(current)

    Column(Modifier.fillMaxWidth()) {
        QueueHeader(
            count = entries.size,
            totalMs = entries.sumOf { it.item.durationMs },
            shuffle = state.shuffle,
            repeat = state.repeat,
            onShuffle = { player.setShuffle(!state.shuffle) },
            onRepeat = player::cycleRepeat,
            onClear = {
                navigator.showDialog(
                    DialogSpec(
                        title = "Clear the queue?",
                        message = "Playback stops and the queue is emptied.",
                        confirmLabel = "Clear",
                        destructive = true,
                        onConfirm = {
                            player.clear()
                            dismiss()
                        },
                    ),
                )
            },
        )

        if (entries.isEmpty() || current !in entries.indices) {
            QueueEmpty()
        } else {
            val nowEntry = entries[current]
            // With shuffle on, "Up next" follows the real play order from the player (no drag
            // reorder then: list order is not play order). Otherwise list order after the current.
            val shuffleOrder = state.shuffle && staleQueue == null && state.upNext.isNotEmpty() &&
                entries.size == state.queue.size && state.index == current
            val upcoming = if (shuffleOrder) state.upNext.mapNotNull { entries.getOrNull(it) }
            else entries.subList(current + 1, entries.size).toList()
            val earlier = if (shuffleOrder) {
                val next = state.upNext.toSet()
                entries.filterIndexed { i, _ -> i != current && i !in next }
            } else entries.subList(0, current).toList()

            // Reorder: long-press the handle, then drag. The handle is a child of the list, so it
            // claims the drag before the list can scroll; deltas are in screen space even while
            // the row moves under the finger.
            val startDrag: (String) -> Unit = { key ->
                val index = entries.indexOfFirst { it.key == key }
                if (index > latestCurrent && !shuffleOrder) {
                    draggingKey = key
                    dragFrom = index
                    dragDelta = 0f
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
            val endDrag: () -> Unit = {
                val key = draggingKey
                if (key != null) {
                    val to = entries.indexOfFirst { it.key == key }
                    if (dragFrom >= 0 && to >= 0 && to != dragFrom) {
                        staleQueue = state.queue
                        player.moveQueueItem(dragFrom, to)
                    }
                }
                lastDragEnd = System.currentTimeMillis()
                draggingKey = null
                dragFrom = -1
                dragDelta = 0f
            }
            val cancelDrag: () -> Unit = {
                val key = draggingKey
                if (key != null && dragFrom >= 0) {
                    val at = entries.indexOfFirst { it.key == key }
                    if (at >= 0 && at != dragFrom) entries.add(dragFrom, entries.removeAt(at))
                }
                lastDragEnd = System.currentTimeMillis()
                draggingKey = null
                dragFrom = -1
                dragDelta = 0f
            }
            val dragBy: (Float) -> Unit = drag@{ dy ->
                val key = draggingKey ?: return@drag
                dragDelta += dy
                val layout = listState.layoutInfo
                val info = layout.visibleItemsInfo.firstOrNull { it.key == key } ?: return@drag
                val center = info.offset + dragDelta + info.size / 2f
                val target = layout.visibleItemsInfo.firstOrNull { other ->
                    val k = other.key as? String
                    k != null && k != key && entries.indexOfFirst { it.key == k } > latestCurrent &&
                        center >= other.offset && center < other.offset + other.size
                }
                if (target != null) {
                    val from = entries.indexOfFirst { it.key == key }
                    val to = entries.indexOfFirst { it.key == target.key }
                    if (from >= 0 && to >= 0) {
                        entries.add(to, entries.removeAt(from))
                        dragDelta += (info.offset - target.offset).toFloat()
                    }
                }
                // Auto-scroll near the edges.
                val top = info.offset + dragDelta
                val bottom = top + info.size
                val step = when {
                    top < layout.viewportStartOffset + edgePx -> -12f
                    bottom > layout.viewportEndOffset - edgePx -> 12f
                    else -> 0f
                }
                if (step != 0f) {
                    scope.launch {
                        val used = listState.scrollBy(step)
                        dragDelta += used
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
            ) {
                item(key = KEY_NOW) {
                    SectionLabel("Now playing")
                }
                item(key = nowEntry.key) {
                    NowPlayingRow(nowEntry.item, state.isPlaying)
                }
                item(key = KEY_NEXT) {
                    SectionLabel(if (state.shuffle) "Up next · shuffled" else "Up next")
                }
                if (upcoming.isEmpty()) {
                    item(key = "h:none") {
                        Text(
                            "Nothing queued after this song.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PlayerColors.TextDim,
                            modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 12.dp),
                        )
                    }
                }
                items(upcoming, key = { it.key }) { entry ->
                    val dragging = entry.key == draggingKey
                    val lift by animateFloatAsState(if (dragging) 1.03f else 1f, Motion.lift(), label = "lift")
                    val elevation by animateDpAsState(if (dragging) 12.dp else 0.dp, Motion.lift(), label = "elev")
                    Box(
                        Modifier
                            .zIndex(if (dragging) 1f else 0f)
                            .then(if (dragging) Modifier else Modifier.animateItem(fadeInSpec = tween(Motion.SHORT), fadeOutSpec = tween(Motion.SHORT)))
                            .graphicsLayer {
                                translationY = if (dragging) dragDelta else 0f
                                scaleX = lift
                                scaleY = lift
                            }
                            .shadow(elevation, TuneShapes.md, clip = false),
                    ) {
                        SwipeToRemove(
                            enabled = !dragging,
                            onRemove = {
                                val at = entries.indexOfFirst { it.key == entry.key }
                                if (at > current) {
                                    entries.removeAt(at)
                                    player.removeQueueItem(at)
                                }
                            },
                        ) {
                            QueueRow(
                                item = entry.item,
                                raised = dragging,
                                showHandle = true,
                                handleModifier = Modifier.pointerInput(entry.key) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { startDrag(entry.key) },
                                        onDragEnd = { endDrag() },
                                        onDragCancel = { cancelDrag() },
                                    ) { change, amount ->
                                        change.consume()
                                        dragBy(amount.y)
                                    }
                                },
                                onClick = {
                                    if (System.currentTimeMillis() - lastDragEnd > 150) {
                                        val at = entries.indexOfFirst { it.key == entry.key }
                                        if (at >= 0) player.skipToQueueItem(at)
                                    }
                                },
                                onMoveUp = {
                                    val at = entries.indexOfFirst { it.key == entry.key }
                                    if (at > current + 1) {
                                        entries.add(at - 1, entries.removeAt(at))
                                        player.moveQueueItem(at, at - 1)
                                    }
                                },
                                onMoveDown = {
                                    val at = entries.indexOfFirst { it.key == entry.key }
                                    if (at in (current + 1) until entries.lastIndex) {
                                        entries.add(at + 1, entries.removeAt(at))
                                        player.moveQueueItem(at, at + 1)
                                    }
                                },
                            )
                        }
                    }
                }
                if (earlier.isNotEmpty()) {
                    item(key = KEY_EARLIER) {
                        SectionLabel("Played earlier")
                    }
                    items(earlier, key = { it.key }) { entry ->
                        Box(Modifier.animateItem(fadeInSpec = tween(Motion.SHORT), fadeOutSpec = tween(Motion.SHORT))) {
                            SwipeToRemove(
                                enabled = draggingKey == null,
                                onRemove = {
                                    val at = entries.indexOfFirst { it.key == entry.key }
                                    if (at in 0 until current) {
                                        entries.removeAt(at)
                                        current -= 1
                                        player.removeQueueItem(at)
                                    }
                                },
                            ) {
                                QueueRow(
                                    item = entry.item,
                                    raised = false,
                                    showHandle = false,
                                    dim = true,
                                    onClick = {
                                        val at = entries.indexOfFirst { it.key == entry.key }
                                        if (at >= 0) player.skipToQueueItem(at)
                                    },
                                )
                            }
                        }
                    }
                }
                item(key = "h:bottom") { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun QueueHeader(
    count: Int,
    totalMs: Long,
    shuffle: Boolean,
    repeat: RepeatMode,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Queue", style = MaterialTheme.typography.titleLarge, color = PlayerColors.Text)
            if (count > 0) {
                val songs = if (count == 1) "1 song" else "$count songs"
                Text(
                    if (totalMs > 0) "$songs · ${Format.totalMinutes(totalMs)}" else songs,
                    style = MaterialTheme.typography.labelMedium,
                    color = PlayerColors.TextSecondary,
                )
            }
        }
        ToggleIconButton(Icons.Rounded.Shuffle, "Shuffle", shuffle, onShuffle)
        ToggleIconButton(
            icon = if (repeat == RepeatMode.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            contentDescription = "Repeat",
            active = repeat != RepeatMode.Off,
            onClick = onRepeat,
            stateLabel = when (repeat) {
                RepeatMode.Off -> "Off"
                RepeatMode.All -> "Repeat all"
                RepeatMode.One -> "Repeat this song"
            },
        )
        if (count > 0) TuneTextButton("Clear", onClear, color = PlayerColors.TextSecondary)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = PlayerColors.TextDim,
        maxLines = 2,
        modifier = Modifier.padding(start = Spacing.gutter, end = Spacing.gutter, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun QueueEmpty() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).clip(TuneShapes.circle).background(PlayerColors.Raised), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = PlayerColors.TextSecondary, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("The queue is empty", style = MaterialTheme.typography.titleMedium, color = PlayerColors.Text)
        Spacer(Modifier.height(4.dp))
        Text("Play a song or playlist to fill it.", style = MaterialTheme.typography.bodyMedium, color = PlayerColors.TextSecondary)
    }
}

/** The playing song: raised card with a pAccent marker and the equaliser. */
@Composable
private fun NowPlayingRow(item: NowPlaying, playing: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(TuneShapes.md)
            .background(PlayerColors.Raised)
            .height(Spacing.trackRowHeight + 8.dp)
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(36.dp).clip(TuneShapes.pill).background(PlayerColors.Accent))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(Spacing.thumb), contentAlignment = Alignment.Center) {
            Artwork(item.coverUrl, item.trackId, Modifier.fillMaxSize(), style = item.styles.firstOrNull(), shape = TuneShapes.sm, localFile = rememberLocalCover(item.trackId, enabled = !item.isRecording))
            Box(Modifier.matchParentSize().clip(TuneShapes.sm).background(PlayerColors.Abyss.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                EqualizerBars(playing, Modifier.size(20.dp), color = PlayerColors.Accent)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, color = PlayerColors.Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.artist, style = MaterialTheme.typography.labelMedium, color = PlayerColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (item.durationMs > 0) {
            Text(Format.duration(item.durationMs), style = MaterialTheme.typography.labelMedium, color = PlayerColors.TextSecondary)
        }
    }
}

@Composable
private fun QueueRow(
    item: NowPlaying,
    raised: Boolean,
    showHandle: Boolean,
    onClick: () -> Unit,
    dim: Boolean = false,
    handleModifier: Modifier = Modifier,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val actions = buildList {
        if (onMoveUp != null) add(CustomAccessibilityAction("Move up") { onMoveUp(); true })
        if (onMoveDown != null) add(CustomAccessibilityAction("Move down") { onMoveDown(); true })
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(Spacing.trackRowHeight)
            .background(if (raised) PlayerColors.Raised else PlayerColors.Surface)
            .clickable(role = Role.Button, onClickLabel = "Play", onClick = onClick)
            .semantics { if (actions.isNotEmpty()) customActions = actions }
            .padding(start = Spacing.gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            item.coverUrl, item.trackId,
            Modifier.size(Spacing.thumb).alpha(if (dim) 0.6f else 1f),
            style = item.styles.firstOrNull(), shape = TuneShapes.sm,
            localFile = rememberLocalCover(item.trackId, enabled = !item.isRecording),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (dim) PlayerColors.TextSecondary else PlayerColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val meta = if (item.durationMs > 0) "${item.artist} · ${Format.duration(item.durationMs)}" else item.artist
            Text(meta, style = MaterialTheme.typography.labelMedium, color = if (dim) PlayerColors.TextDim else PlayerColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showHandle) {
            // Long-press here, then drag to reorder.
            Box(Modifier.size(48.dp).then(handleModifier), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.DragHandle,
                    "Long-press and drag to reorder",
                    tint = if (raised) PlayerColors.Accent else PlayerColors.TextDim,
                )
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** Horizontal swipe past 40% of the width (or a fling) removes the row; a red bin shows behind. */
@Composable
private fun SwipeToRemove(enabled: Boolean, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val offset = remember { Animatable(0f) }
    var widthPx by remember { mutableIntStateOf(1) }
    val flingPx = with(density) { 1500.dp.toPx() }
    val latestRemove by rememberUpdatedState(onRemove)
    val drag = rememberDraggableState { delta -> scope.launch { offset.snapTo(offset.value + delta) } }
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) },
    ) {
        val reveal = (abs(offset.value) / (widthPx * 0.4f)).coerceIn(0f, 1f)
        Row(
            Modifier
                .matchParentSize()
                .background(PlayerColors.Danger.copy(alpha = 0.25f + 0.55f * reveal))
                .padding(horizontal = Spacing.gutter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (offset.value >= 0f) Arrangement.Start else Arrangement.End,
        ) {
            Icon(
                Icons.Rounded.Delete, null, tint = PlayerColors.Text,
                modifier = Modifier.graphicsLayer { val s = 0.8f + 0.3f * reveal; scaleX = s; scaleY = s },
            )
        }
        Box(
            Modifier
                .graphicsLayer { translationX = offset.value }
                .draggable(
                    state = drag,
                    orientation = Orientation.Horizontal,
                    enabled = enabled,
                    onDragStopped = { velocity ->
                        val x = offset.value
                        val past = abs(x) > widthPx * 0.4f || (abs(velocity) > flingPx && abs(x) > widthPx * 0.1f && velocity * x > 0f)
                        if (past) {
                            val end = if (x > 0f || (x == 0f && velocity > 0f)) widthPx.toFloat() else -widthPx.toFloat()
                            offset.animateTo(end, tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate))
                            latestRemove()
                            offset.snapTo(0f)
                        } else {
                            offset.animateTo(0f, Motion.dragSettle())
                        }
                    },
                ),
        ) { content() }
    }
}
