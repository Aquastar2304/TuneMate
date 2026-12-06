package com.tunemate.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import com.tunemate.app.core.prefs.ArtworkMode
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.player.rememberArtworkColors
import com.tunemate.app.ui.player.rememberSpinAngle
import com.tunemate.app.ui.theme.Motion
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.playback.PlayerUiState
import com.tunemate.app.ui.sharedArtwork
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes

/**
 * Floating mini player above the nav bar: artwork, title/artist, play/pause, next and a thin
 * progress line. Tap or swipe up → [onExpand] (the artwork morphs into the full player via the
 * shared element); swipe left/right → next/previous. [state] should not change with the position
 * (AppScaffold passes a copy without it), so the row recomposes only on real changes.
 */
@Composable
fun MiniPlayer(
    state: PlayerUiState,
    /** Playback progress 0..1, read only while drawing the progress line (position ticks 4x/s). */
    progress: () -> Float,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = state.item ?: return
    // Navy tinted 30% toward the cover colour; a slowly spinning round thumbnail in Turntable mode.
    val container = LocalAppContainer.current
    val artColors = rememberArtworkColors(item)
    val tint by animateColorAsState(lerp(TuneColors.Navy, artColors.base, 0.3f), tween(Motion.LONG), label = "miniTint")
    val artworkMode by container.settings.artworkMode.collectAsState(initial = ArtworkMode.Square)
    val turntable = artworkMode == ArtworkMode.Turntable
    // State, not a delegated value: read only in graphicsLayer, so the spin redraws one layer
    // per frame instead of recomposing the whole mini player (review #10). Honours
    // "Remove animations" like the full player (review #9).
    val spin = rememberSpinAngle(state.isPlaying && turntable && com.tunemate.app.ui.player.rememberAnimationsEnabled(), 40f)
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragX by remember { mutableFloatStateOf(0f) }
    Box(
        modifier
            .widthIn(max = Spacing.contentMaxWidth)
            .fillMaxWidth()
            .padding(horizontal = Spacing.gutter)
            .height(Spacing.miniPlayerHeight)
            .shadow(12.dp, TuneShapes.lg, ambientColor = TuneColors.ShadowSpot, spotColor = TuneColors.ShadowSpot)
            .clip(TuneShapes.lg)
            .background(tint)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (dragY < -40f) onExpand(); dragY = 0f },
                    onDragCancel = { dragY = 0f },
                ) { _, amount -> dragY += amount }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragX < -80f) onNext() else if (dragX > 80f) onPrevious()
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                ) { _, amount -> dragX += amount }
            }
            .clickable(onClick = onExpand),
    ) {
        Row(Modifier.fillMaxWidth().fillMaxHeight().padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(
                item.coverUrl, item.trackId,
                Modifier.size(44.dp).sharedArtwork().then(if (turntable) Modifier.graphicsLayer { rotationZ = spin.value } else Modifier),
                style = item.styles.firstOrNull(),
                shape = if (turntable) TuneShapes.circle else TuneShapes.sm,
                localFile = rememberLocalCover(item.trackId, enabled = !item.isRecording),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (state.isBuffering && !state.isPlaying) {
                    SkeletonBox(Modifier.fillMaxWidth(0.6f).height(12.dp), TuneShapes.xs, dark = true)
                } else {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.OnNavy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(item.artist, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavyMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // F-069: like the song without opening the full player (not for recordings).
            if (!item.isRecording && item.trackId > 0) {
                LikeButton(item.trackId, hobbyId = item.hobbyId, tint = TuneColors.OnNavy, size = 44.dp)
            }
            TuneIconButton(
                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (state.isPlaying) "Pause" else "Play",
                onClick = onToggle, tint = TuneColors.OnNavy, size = 44.dp, iconSize = 28.dp,
            )
            TuneIconButton(Icons.Rounded.SkipNext, "Next", onClick = onNext, tint = TuneColors.OnNavy, size = 44.dp, enabled = state.index < state.queue.lastIndex || state.repeat != com.tunemate.app.playback.RepeatMode.Off)
        }
        // 2 dp progress line along the bottom edge.
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(TuneColors.OnNavy.copy(alpha = 0.2f)))
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp)
                .drawBehind { drawRect(TuneColors.Sage, size = Size(size.width * progress().coerceIn(0f, 1f), size.height)) },
        )
    }
}
