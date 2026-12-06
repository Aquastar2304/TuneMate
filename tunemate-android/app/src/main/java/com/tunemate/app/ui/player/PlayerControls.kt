package com.tunemate.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FileDownloadOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.offline.DownloadResult
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.playback.SleepState
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The fields of the playing item as a TrackOut (for TrackActions, AddToPlaylist, downloads). */
internal fun NowPlaying.toTrackOut(): TrackOut = TrackOut(
    id = trackId,
    title = title,
    artist = artist,
    genre = genre,
    durationMs = durationMs.takeIf { it > 0 },
    audioUrl = audioUrl,
    coverUrl = coverUrl,
    playable = !audioUrl.isNullOrBlank(),
    styles = styles,
    license = license,
    downloadable = downloadable,
    downloadReason = downloadReason,
    licenseUrl = licenseUrl,
    attributionUrl = attributionUrl,
    credit = credit,
)

// ---------------------------------------------------------------------------------------------
// Seek bar
// ---------------------------------------------------------------------------------------------

/**
 * 3 dp track (played part pAccent, buffered part faint), 14 dp thumb that grows to 20 dp while
 * dragging. Tap or drag to seek; the time label follows the finger and the seek is sent on release.
 */
@Composable
internal fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val duration by rememberUpdatedState(durationMs)
    val seek by rememberUpdatedState(onSeek)
    val live = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val played = dragFraction ?: live
    val buffered = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val thumb by animateDpAsState(if (dragFraction != null) 20.dp else 14.dp, tween(Motion.SHORT), label = "thumb")
    val active = enabled && durationMs > 0
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .semantics {
                    contentDescription = "Seek"
                    stateDescription = "${Format.duration(positionMs)} of ${Format.duration(durationMs)}"
                    progressBarRangeInfo = ProgressBarRangeInfo(played, 0f..1f)
                    if (active) {
                        setProgress { v ->
                            seek((v.coerceIn(0f, 1f) * duration).toLong())
                            true
                        }
                    }
                }
                .pointerInput(active) {
                    if (!active) return@pointerInput
                    detectTapGestures { o ->
                        val f = (o.x / size.width).coerceIn(0f, 1f)
                        seek((f * duration).toLong())
                    }
                }
                .pointerInput(active) {
                    if (!active) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { o -> dragFraction = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = {
                            dragFraction?.let { seek((it * duration).toLong()) }
                            dragFraction = null
                        },
                        onDragCancel = { dragFraction = null },
                    ) { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height / 2f
                val stroke = 3.dp.toPx()
                val w = size.width
                val r = thumb.toPx() / 2f
                drawLine(PlayerColors.Track, Offset(0f, y), Offset(w, y), stroke, StrokeCap.Round)
                if (buffered > 0f) drawLine(PlayerColors.Text.copy(alpha = 0.18f), Offset(0f, y), Offset(w * buffered, y), stroke, StrokeCap.Round)
                if (played > 0f) drawLine(PlayerColors.Accent, Offset(0f, y), Offset(w * played, y), stroke, StrokeCap.Round)
                if (active) drawCircle(PlayerColors.Text, r, Offset((w * played).coerceIn(r, w - r), y))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
            val shownMs = dragFraction?.let { (it * durationMs).toLong() } ?: positionMs
            Text(Format.duration(shownMs), style = timeStyle, color = if (dragFraction != null) PlayerColors.Text else PlayerColors.TextSecondary)
            Text(if (durationMs > 0) Format.duration(durationMs) else "--:--", style = timeStyle, color = PlayerColors.TextSecondary)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Transport buttons
// ---------------------------------------------------------------------------------------------

/** Frosted glass circle (12% white + hairline) holding [content]. */
@Composable
internal fun GlassCircle(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(size)
            .pressScale(interaction)
            .clip(TuneShapes.circle)
            .background(PlayerColors.Glass)
            .border(1.dp, PlayerColors.GlassHairline, TuneShapes.circle)
            .clickable(interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .alpha(if (enabled) 1f else 0.38f),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
internal fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    iconSize: Dp = 30.dp,
    enabled: Boolean = true,
) = GlassCircle(onClick, contentDescription, modifier, size, enabled) {
    Icon(icon, null, tint = PlayerColors.Text, modifier = Modifier.size(iconSize))
}

/**
 * 80 dp glass play/pause whose glyph morphs between the triangle and the two bars; a thin ring
 * spins around it while the stream is buffering.
 */
@Composable
internal fun PlayPauseButton(
    playing: Boolean,
    buffering: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    enabled: Boolean = true,
) {
    val morph by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "playMorph",
    )
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        GlassCircle(onClick, if (playing) "Pause" else "Play", Modifier.fillMaxSize(), size, enabled) {
            Canvas(Modifier.size(size * 0.42f)) { drawPlayPause(morph) }
        }
        AnimatedVisibility(buffering, enter = fadeIn(tween(Motion.SHORT)), exit = fadeOut(tween(Motion.SHORT))) {
            CircularProgressIndicator(Modifier.size(size), color = PlayerColors.Accent, strokeWidth = 2.dp)
        }
    }
}

// Unit-box quads: [left, right] shapes as TL, TR, BR, BL. Play = triangle split in two halves.
private val PLAY_LEFT = floatArrayOf(0.28f, 0.16f, 0.56f, 0.34f, 0.56f, 0.66f, 0.28f, 0.84f)
private val PLAY_RIGHT = floatArrayOf(0.56f, 0.34f, 0.86f, 0.5f, 0.86f, 0.5f, 0.56f, 0.66f)
private val PAUSE_LEFT = floatArrayOf(0.22f, 0.16f, 0.42f, 0.16f, 0.42f, 0.84f, 0.22f, 0.84f)
private val PAUSE_RIGHT = floatArrayOf(0.58f, 0.16f, 0.78f, 0.16f, 0.78f, 0.84f, 0.58f, 0.84f)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlayPause(t: Float) {
    val w = size.width
    val h = size.height
    val joint = Stroke(width = w * 0.08f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    fun quad(a: FloatArray, b: FloatArray): Path = Path().apply {
        for (i in 0 until 4) {
            val x = (a[i * 2] + (b[i * 2] - a[i * 2]) * t) * w
            val y = (a[i * 2 + 1] + (b[i * 2 + 1] - a[i * 2 + 1]) * t) * h
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val left = quad(PLAY_LEFT, PAUSE_LEFT)
    val right = quad(PLAY_RIGHT, PAUSE_RIGHT)
    drawPath(left, PlayerColors.Text)
    drawPath(left, PlayerColors.Text, style = joint)
    drawPath(right, PlayerColors.Text)
    drawPath(right, PlayerColors.Text, style = joint)
}

/** Shuffle / repeat style toggle: pAccent with a 4 dp dot below when active. */
@Composable
internal fun ToggleIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stateLabel: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val dot by animateFloatAsState(if (active) 1f else 0f, tween(Motion.SHORT), label = "dot")
    Column(
        modifier
            .size(48.dp)
            .pressScale(interaction)
            .clip(TuneShapes.circle)
            .clickable(interaction, indication = ripple(), role = Role.Switch, onClick = onClick)
            .semantics {
                this.contentDescription = contentDescription
                stateDescription = stateLabel ?: if (active) "On" else "Off"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = if (active) PlayerColors.Accent else PlayerColors.TextSecondary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Box(Modifier.size(4.dp).alpha(dot).clip(TuneShapes.circle).background(PlayerColors.Accent))
    }
}

/** Plain 48 dp icon button in player colours. */
@Composable
internal fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PlayerColors.TextSecondary,
    iconSize: Dp = 26.dp,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(48.dp)
            .pressScale(interaction)
            .clip(TuneShapes.circle)
            .clickable(interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .alpha(if (enabled) 1f else 0.38f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

// ---------------------------------------------------------------------------------------------
// Sleep timer button
// ---------------------------------------------------------------------------------------------

/** "m:ss" left on a minutes timer, "End" for end-of-track, null when no timer is set. */
internal fun sleepLabel(sleep: SleepState?, nowMs: Long): String? {
    if (sleep == null) return null
    if (sleep.endOfTrack) return "End of track"
    val ends = sleep.endsAtMs ?: return null
    val secs = ((ends - nowMs).coerceAtLeast(0) / 1000L)
    return "%d:%02d".format(secs / 60, secs % 60)
}

/** Moon button; when a timer runs it grows into a pill with the time left (ticks every second). */
/** "Sleep timer, 4:56 left" / "Sleep timer, stops at the end of this song" (QA playback D5). */
internal fun sleepDescription(sleep: SleepState?, label: String?): String = when {
    label == null -> "Sleep timer"
    sleep?.endOfTrack == true -> "Sleep timer, stops at the end of this song"
    else -> "Sleep timer, $label left"
}

@Composable
internal fun SleepButton(sleep: SleepState?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleep) {
        while (sleep?.endsAtMs != null) {
            now = System.currentTimeMillis()
            delay(1_000L - (now % 1_000L))
        }
    }
    val label = sleepLabel(sleep, now)
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(interaction)
            .clip(TuneShapes.pill)
            .clickable(interaction, indication = ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = sleepDescription(sleep, label) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Bedtime, null, tint = if (label != null) PlayerColors.Accent else PlayerColors.Text, modifier = Modifier.size(22.dp))
        AnimatedVisibility(
            visible = label != null,
            enter = expandHorizontally(tween(Motion.SHORT)) + fadeIn(tween(Motion.SHORT)),
            exit = shrinkHorizontally(tween(Motion.SHORT)) + fadeOut(tween(Motion.SHORT)),
        ) {
            Row {
                Spacer(Modifier.width(6.dp))
                Text(
                    label.orEmpty(),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = PlayerColors.Accent,
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Download button
// ---------------------------------------------------------------------------------------------

/**
 * Download control for the playing song. Not downloadable: a dimmed icon that explains why on
 * tap. Saving: a progress ring (tap stops it). Saved: a check (tap removes the download). Recordings: nothing.
 * The download runs in the app scope so collapsing the player does not cancel it.
 */
@Composable
internal fun PlayerDownloadButton(item: NowPlaying, modifier: Modifier = Modifier) {
    if (item.isRecording) return
    val container = LocalAppContainer.current
    val toast = LocalToast.current
    val items by container.downloads.items.collectAsState()
    val progressMap by container.downloads.progress.collectAsState()
    val saved = items.any { it.track.id == item.trackId }
    val progress = progressMap[item.trackId]
    val allowed = item.downloadable && !item.audioUrl.isNullOrBlank()
    val ring by animateFloatAsState(progress ?: 0f, tween(150), label = "dlRing")
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when {
            progress != null -> {
                PlayerIconButton(
                    icon = Icons.Rounded.Download,
                    contentDescription = "Downloading, ${(progress * 100).toInt()}%. Tap to stop",
                    onClick = { container.downloads.cancel(item.trackId) },
                    tint = PlayerColors.Accent,
                    iconSize = 16.dp,
                )
                Canvas(Modifier.size(30.dp)) {
                    val s = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(PlayerColors.Track, 0f, 360f, false, style = s)
                    drawArc(PlayerColors.Accent, -90f, 360f * ring.coerceAtLeast(0.04f), false, style = s)
                }
            }
            saved -> PlayerIconButton(
                icon = Icons.Rounded.DownloadDone,
                contentDescription = "Downloaded. Remove the download",
                onClick = {
                    container.appScope.launch {
                        container.downloads.remove(item.trackId)
                        toast.show("Removed from downloads")
                    }
                },
                tint = PlayerColors.Accent,
            )
            !allowed -> PlayerIconButton(
                icon = Icons.Rounded.FileDownloadOff,
                contentDescription = "Download not available: ${item.downloadReason ?: "this song can't be downloaded"}",
                onClick = { toast.show(item.downloadReason ?: "This song can't be downloaded.", ToastKind.Info) },
                tint = PlayerColors.TextDim,
            )
            else -> PlayerIconButton(
                icon = Icons.Rounded.Download,
                contentDescription = "Download for offline listening",
                onClick = {
                    val track = item.toTrackOut()
                    container.appScope.launch {
                        when (val r = container.downloads.download(track)) {
                            is DownloadResult.Saved -> toast.show("Saved on this phone", ToastKind.Ok)
                            is DownloadResult.NotAllowed -> toast.show(r.reason, ToastKind.Warn)
                            is DownloadResult.Failed -> toast.show(r.message, ToastKind.Warn)
                            DownloadResult.NoAccount -> toast.show("Sign in to save songs on this phone.", ToastKind.Warn)
                            DownloadResult.Cancelled -> toast.show("Download stopped", ToastKind.Info)
                        }
                    }
                },
            )
        }
    }
}
