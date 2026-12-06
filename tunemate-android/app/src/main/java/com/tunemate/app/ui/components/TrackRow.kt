package com.tunemate.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/**
 * 64 dp track row: thumbnail (or [index]), title, artist · duration, trailing download state,
 * optional like, and "more" (opens Overlay.TrackActions via [onMore]). The playing row is tinted
 * sage with an animated equaliser over the thumbnail. Unplayable rows are dimmed.
 */
@Composable
fun TrackRow(
    track: TrackOut,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    index: Int? = null,
    showLike: Boolean = false,
    downloaded: Boolean = false,
    meta: String? = null,
    onMore: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    textColor: Color = TuneColors.Navy,
    secondaryColor: Color = TuneColors.TextSecondary,
) {
    val playable = track.canPlay || downloaded
    Row(
        modifier
            .fillMaxWidth()
            .height(Spacing.trackRowHeight)
            .background(if (isCurrent) TuneColors.Sage.copy(alpha = 0.4f) else Color.Transparent)
            .clickable(enabled = playable, onClick = onClick)
            .alpha(if (playable) 1f else 0.5f)
            .padding(start = Spacing.gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Spacing.thumb), contentAlignment = Alignment.Center) {
            if (index != null && !isCurrent) {
                Text("$index", style = MaterialTheme.typography.titleMedium, color = secondaryColor)
            } else {
                Artwork(track.coverUrl, track.id, Modifier.fillMaxSize(), style = track.styles.firstOrNull(), shape = TuneShapes.sm, localFile = rememberLocalCover(track.id))
                if (isCurrent) {
                    Box(Modifier.fillMaxSize().clip(TuneShapes.sm).background(TuneColors.Navy.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        EqualizerBars(isPlaying, Modifier.size(20.dp))
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleMedium, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = meta ?: when {
                !playable -> track.downloadReason ?: "Not available"
                // Isolated, so an RTL artist name cannot pull the duration into it (QA screens D9).
                track.durationMs != null -> "${Format.isolate(track.artist)} · ${Format.duration(track.durationMs)}"
                else -> track.artist
            }
            Text(line, style = MaterialTheme.typography.labelMedium, color = secondaryColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (downloaded) Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = TuneColors.Success, modifier = Modifier.padding(horizontal = 4.dp).size(18.dp))
        trailing?.invoke()
        if (showLike) LikeButton(track.id, tint = textColor)
        if (onMore != null) TuneIconButton(Icons.Rounded.MoreVert, "More", onClick = onMore, tint = textColor)
    }
}

/**
 * Three bars bouncing while playing, flat while paused, stopped or failed (QA retest N5). The
 * infinite animation exists only while [playing]: a paused row draws one static frame instead of
 * keeping the frame clock running (which also kept uiautomator and the CPU from going idle).
 */
@Composable
fun EqualizerBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = TuneColors.OnNavy) {
    if (playing) BouncingBars(modifier, color) else Canvas(modifier) { drawBars(color) { 0.4f } }
}

@Composable
private fun BouncingBars(modifier: Modifier, color: Color) {
    val transition = rememberInfiniteTransition(label = "eq")
    val phases = listOf(0, 180, 360).map { delay ->
        transition.animateFloat(
            initialValue = 0.3f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(520, delayMillis = delay), RepeatMode.Reverse), label = "eq$delay",
        )
    }
    // Read in the draw phase only: the bars redraw each frame without recomposing the row.
    Canvas(modifier) { drawBars(color) { i -> phases[i].value } }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBars(color: Color, height: (Int) -> Float) {
    val w = size.width / 5f
    for (i in 0 until 3) {
        val h = size.height * height(i)
        drawRoundRect(color, Offset(i * 2 * w, size.height - h), Size(w, h), CornerRadius(w / 2))
    }
}

/**
 * Animated heart bound to [com.tunemate.app.core.data.LikesRepository]: pops with a spring and
 * reverts with a toast on failure.
 */
@Composable
fun LikeButton(trackId: Long, modifier: Modifier = Modifier, hobbyId: Long? = null, tint: Color = TuneColors.Navy, size: Dp = 48.dp) {
    val container = LocalAppContainer.current
    val toast = LocalToast.current
    val liked by container.likes.liked.collectAsState()
    val isLiked = trackId in liked
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    TuneIconButton(
        icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        contentDescription = if (isLiked) "Unlike" else "Like",
        tint = if (isLiked) TuneColors.Danger else tint,
        size = size,
        modifier = modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        onClick = {
            scope.launch {
                scale.snapTo(1f)
                launch {
                    scale.animateTo(1.25f, Motion.likePop())
                    scale.animateTo(1f, Motion.likePop())
                }
                try {
                    container.likes.toggle(trackId, hobbyId)
                } catch (e: ApiException) {
                    toast.show(e.message, ToastKind.Warn)
                }
            }
        },
    )
}
