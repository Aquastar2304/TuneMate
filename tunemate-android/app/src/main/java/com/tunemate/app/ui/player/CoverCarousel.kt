package com.tunemate.app.ui.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import com.tunemate.app.core.prefs.ArtworkMode
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.playback.PlayerUiState
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.rememberLocalCover
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * One cover in the carousel: [rel] is its place relative to the playing song (-1 previous,
 * 0 playing, 1 and 2 up next), [index] its queue index.
 */
@Immutable
internal data class CarouselSlot(val rel: Int, val index: Int, val item: NowPlaying, val key: String)

/** The carousel's covers, from the real queue (shuffle and repeat applied by the player). */
internal fun carouselSlots(state: PlayerUiState): List<CarouselSlot> {
    val queue = state.queue
    val current = state.index
    if (current !in queue.indices) return emptyList()
    val out = ArrayList<CarouselSlot>(4)
    val seen = HashSet<Int>()
    fun add(rel: Int, index: Int) {
        if (index !in queue.indices) return
        // A two-song queue on repeat shows the other song on both sides: keep the keys unique.
        val key = if (seen.add(index)) "q$index" else "q$index#$rel"
        out += CarouselSlot(rel, index, queue[index], key)
    }
    add(0, current)
    if (state.previousIndex >= 0) add(-1, state.previousIndex)
    state.nextIndices.take(2).forEachIndexed { i, idx -> add(i + 1, idx) }
    return out
}

/** Horizontal place of a cover at carousel position [p], as a fraction of the main cover's side. */
internal fun carouselX(p: Float): Float {
    val a = abs(p)
    val x = when {
        a <= 1f -> 0.30f * a
        a <= 2f -> 0.30f + 0.22f * (a - 1f)
        else -> 0.52f + 0.40f * (a - 2f)
    }
    return x * sign(p)
}

internal fun carouselScale(p: Float): Float {
    val a = abs(p)
    return when {
        a <= 1f -> 1f - 0.18f * a
        a <= 2f -> 0.82f - 0.14f * (a - 1f)
        else -> (0.68f - 0.10f * (a - 2f)).coerceAtLeast(0.4f)
    }
}

/** Covers fade out past the previous song on the left and past the second song on the right. */
internal fun carouselAlpha(p: Float): Float {
    val a = abs(p)
    return when {
        a <= 1f -> 1f - 0.08f * a
        p < 0f -> (0.92f - 0.92f * (a - 1f)).coerceAtLeast(0f)
        a <= 2f -> 0.92f - 0.30f * (a - 1f)
        else -> (0.62f - 0.62f * (a - 2f)).coerceAtLeast(0f)
    }
}

/**
 * The full player's artwork as a layered carousel: previous song on the left, the playing song
 * large in the middle (in the chosen artwork style), the next two on the right, smaller and
 * behind. Swipe left for the next song, right for the previous one.
 *
 * How the gesture stays in step with the player:
 * - `base` is where the real playing song sits (0 at rest). A committed swipe moves `base` by one
 *   slot and sends ONE skip at once; `drag` is the visual offset from `base`, animated back to 0.
 * - When the player reports the new song, the slot list is rebuilt and `base` moves back by the
 *   same amount, so nothing jumps on screen.
 * - One gesture moves at most one slot; a new gesture can start while the last one settles.
 * - If the player never reports the change (the skip was refused), the covers glide back.
 */
@Composable
internal fun CoverCarousel(state: PlayerUiState, mode: ArtworkMode, glow: Color, animate: Boolean) {
    val player = LocalPlayer.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val slots = remember(state.queue, state.index, state.previousIndex, state.nextIndices) { carouselSlots(state) }

    var shown by remember { mutableStateOf(slots) }
    var base by remember { mutableIntStateOf(0) }
    var drag by remember { mutableFloatStateOf(0f) }
    val settleJob = remember { arrayOfNulls<Job>(1) }

    // Rebuild from the player's new state without a visual jump.
    LaunchedEffect(slots) {
        val old = shown
        val oldCurrent = old.firstOrNull { it.rel == 0 }?.index
        val newCurrent = slots.firstOrNull { it.rel == 0 }?.index
        Snapshot.withMutableSnapshot {
            if (oldCurrent != newCurrent) {
                val moved = old.firstOrNull { it.rel != 0 && it.index == newCurrent }
                if (moved != null) {
                    base += moved.rel
                } else {
                    // Jumped elsewhere (picked from the queue, a new playlist): start fresh.
                    base = 0
                    drag = 0f
                }
            }
            shown = slots
        }
    }
    // Safety net: a skip that never lands glides back.
    LaunchedEffect(base) {
        if (base != 0) {
            delay(1_800)
            if (base != 0) {
                Snapshot.withMutableSnapshot {
                    drag += base
                    base = 0
                }
                settleJob[0]?.cancel()
                settleJob[0] = scope.launch {
                    val spec = if (animate) spring<Float>(dampingRatio = 0.82f, stiffness = 380f) else tween(0)
                    animate(drag, 0f, animationSpec = spec) { v, _ -> drag = v }
                }
            }
        }
    }

    /** Whether a cover exists at carousel position [slotPos] (relative to rest). */
    fun has(slotPos: Int): Boolean = shown.any { it.rel == -slotPos }

    BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        val side = min(maxWidth * 0.70f, maxHeight)
        val sidePx = with(density) { side.toPx() }
        val slotPx = sidePx * 0.45f
        val flingSlots = with(density) { 700.dp.toPx() } / slotPx

        fun settle(velocityPx: Float) {
            val v = velocityPx / slotPx
            val d = drag
            val step = when {
                (d < -0.4f || (v < -flingSlots && d < 0f)) && has(base - 1) -> -1
                (d > 0.4f || (v > flingSlots && d > 0f)) && has(base + 1) -> 1
                else -> 0
            }
            if (step != 0) {
                Snapshot.withMutableSnapshot {
                    base += step
                    drag -= step
                }
                if (step < 0) player.next() else player.skipToPreviousSong()
            }
            settleJob[0]?.cancel()
            settleJob[0] = scope.launch {
                val spec = if (animate) spring<Float>(dampingRatio = 0.82f, stiffness = 420f) else tween(0)
                animate(drag, 0f, initialVelocity = if (animate) v else 0f, animationSpec = spec) { value, _ -> drag = value }
            }
        }

        val dragState = rememberDraggableState { dx ->
            val next = drag + dx / slotPx
            val lo = if (has(base - 1)) -1f else -0.15f
            val hi = if (has(base + 1)) 1f else 0.15f
            // Rubber band near an end with nothing to go to; never more than one slot per gesture.
            drag = when {
                next < lo -> lo + (next - lo) * 0.1f
                next > hi -> hi + (next - hi) * 0.1f
                else -> next
            }.coerceIn(lo - 0.05f, hi + 0.05f)
        }

        val currentIndex = state.index
        Box(
            Modifier
                .fillMaxSize()
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    onDragStarted = { settleJob[0]?.cancel() },
                    onDragStopped = { velocity -> settle(velocity) },
                )
                .semantics {
                    customActions = buildList {
                        if (state.nextIndices.isNotEmpty()) add(CustomAccessibilityAction("Next song") { player.next(); true })
                        if (state.previousIndex >= 0) add(CustomAccessibilityAction("Previous song") { player.skipToPreviousSong(); true })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            shown.forEach { slot ->
                key(slot.key) {
                    CarouselCover(
                        slot = slot,
                        position = { slot.rel + base + drag },
                        isPlaying = slot.rel == 0 && slot.index == currentIndex,
                        side = side,
                        sidePx = sidePx,
                        mode = mode,
                        state = state,
                        glow = glow,
                        animate = animate,
                    )
                }
            }
        }
    }
}

@Composable
private fun CarouselCover(
    slot: CarouselSlot,
    position: () -> Float,
    isPlaying: Boolean,
    side: Dp,
    sidePx: Float,
    mode: ArtworkMode,
    state: PlayerUiState,
    glow: Color,
    animate: Boolean,
) {
    // The artwork style (turntable, disc) belongs to the playing song only: it fades in when a
    // song becomes the playing one, and fades as that cover is dragged away, revealing the cover.
    val styleIn by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(if (animate) 380 else 0),
        label = "carouselStyle",
    )
    val np = slot.item
    val styleAlpha = { styleIn * (1f - (abs(position()) * 1.6f).coerceAtMost(1f)) }
    Box(
        Modifier
            .zIndex(-abs(position()))
            .size(side)
            .graphicsLayer {
                val p = position()
                translationX = carouselX(p) * sidePx
                val s = carouselScale(p)
                scaleX = s
                scaleY = s
                alpha = if (abs(p) > 3f) 0f else carouselAlpha(p)
                rotationY = (-p).coerceIn(-1.5f, 1.5f) * 9f
                cameraDistance = 14f * density
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (mode == ArtworkMode.Square) 1f else 1f - styleAlpha() }
                .shadow(18.dp, TuneShapes.xl, ambientColor = PlayerColors.Abyss, spotColor = PlayerColors.Abyss)
                .clip(TuneShapes.xl),
        ) {
            Artwork(
                np.coverUrl, np.trackId, Modifier.fillMaxSize(),
                style = np.styles.firstOrNull(), shape = TuneShapes.xl,
                contentDescription = if (isPlaying) null else "${np.title} cover art",
                localFile = rememberLocalCover(np.trackId, enabled = !np.isRecording),
            )
            // Depth: covers further from the middle sit in shadow.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (abs(position()) / 1.5f).coerceIn(0f, 1f) * 0.38f }
                    .background(PlayerColors.Abyss),
            )
        }
        if (isPlaying) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = styleAlpha() }) {
                PlayerArtwork(
                    item = np,
                    mode = mode,
                    playing = state.isPlaying,
                    glow = glow,
                    animate = animate,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
