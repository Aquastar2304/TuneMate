package com.tunemate.app.ui.screens.record

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.record.CleanReport
import com.tunemate.app.record.RecordProcessor
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** mm:ss for the record timer and the preview. */
internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

internal fun megabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 10) "%.1f MB".format(mb) else "%.0f MB".format(mb)
}

/** Fewer, wider bars on a narrow view: each shows the loudest of its group (web `fit`). */
internal fun fitPeaks(values: List<Double>, count: Int): List<Double> {
    if (values.size <= count) return values
    return List(count) { i ->
        val from = i * values.size / count
        val to = max(from + 1, (i + 1) * values.size / count)
        values.subList(from, to).maxOrNull() ?: 0.0
    }
}

/**
 * The still waveform of a version: tap or drag to seek. [progress] 0..1 colours the played part.
 */
@Composable
internal fun SeekWave(
    peaks: List<Double>,
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    played: Color = TuneColors.Navy,
    rest: Color = TuneColors.Taupe,
    label: String = "Position",
) {
    val values = if (peaks.isEmpty()) List(80) { 0.1 } else peaks
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
            }
            .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ -> seek((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        val bar = 3.dp.toPx()
        val gap = 2.dp.toPx()
        val count = max(24, ((size.width + gap) / (bar + gap)).toInt())
        val bars = fitPeaks(values, count)
        val step = size.width / bars.size
        bars.forEachIndexed { i, v ->
            val h = max(size.height * 0.06f, (v.toFloat() * size.height))
            val x = i * step + (step - bar) / 2
            drawRoundRect(
                color = if ((i + 0.5f) / bars.size <= progress) played else rest,
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

/**
 * Live waveform while recording, in the voice-memo style: bars mirrored about the middle line,
 * the newest level at the centre playhead and older ones scrolling away to the left; the time
 * still to come is a dotted line on the right. Every bar is a real input level from the
 * microphone (about 47 a second), drawn as it arrives, with no easing (DESIGN_SYSTEM §9).
 */
@Composable
internal fun LiveWave(levels: FloatArray, active: Boolean, modifier: Modifier = Modifier, color: Color = TuneColors.OnNavy, accent: Color = TuneColors.Record) {
    Canvas(modifier.fillMaxWidth().height(112.dp)) {
        val bar = 3.dp.toPx()
        val gap = 3.dp.toPx()
        val mid = size.height / 2f
        val centre = size.width / 2f
        val count = (centre / (bar + gap)).toInt().coerceAtLeast(1)
        val start = (levels.size - count).coerceAtLeast(0)
        val shown = levels.size - start
        val maxH = size.height - 8.dp.toPx()
        for (i in 0 until shown) {
            val v = levels[start + i]
            // The newest bar sits at the playhead; older bars step left.
            val stepsBack = shown - 1 - i
            val x = centre - bar - stepsBack * (bar + gap)
            val h = max(3.dp.toPx(), v * maxH)
            val age = stepsBack.toFloat() / count
            val alpha = (1f - 0.7f * age) * (if (active) 1f else 0.5f)
            drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(x, mid - h / 2),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
        // Before the first level: a quiet dotted line, as on the right.
        val firstX = centre - bar - (shown - 1).coerceAtLeast(0) * (bar + gap)
        var dx = firstX - (bar + gap) * 2
        while (dx > 0f) {
            drawCircle(color.copy(alpha = 0.25f), radius = 1.4.dp.toPx(), center = Offset(dx, mid))
            dx -= bar + gap * 2
        }
        var fx = centre + 10.dp.toPx()
        while (fx < size.width) {
            drawCircle(color.copy(alpha = 0.3f), radius = 1.4.dp.toPx(), center = Offset(fx, mid))
            fx += bar + gap * 2
        }
        // Playhead with a dot on top.
        val px = centre + 3.dp.toPx()
        drawLine(
            color = accent, start = Offset(px, 6.dp.toPx()), end = Offset(px, size.height),
            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
        )
        drawCircle(accent, radius = 4.dp.toPx(), center = Offset(px, 6.dp.toPx()))
    }
}

/** The waiting state of [LiveWave]: just the dotted line and the playhead, nothing invented. */
@Composable
internal fun IdleLine(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(112.dp)) {
        val mid = size.height / 2f
        var x = 0f
        while (x < size.width) {
            drawCircle(TuneColors.OnNavy.copy(alpha = 0.3f), radius = 1.4.dp.toPx(), center = Offset(x, mid))
            x += 9.dp.toPx()
        }
        val px = size.width / 2f
        drawLine(TuneColors.OnNavy.copy(alpha = 0.35f), Offset(px, 6.dp.toPx()), Offset(px, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(TuneColors.OnNavy.copy(alpha = 0.35f), radius = 4.dp.toPx(), center = Offset(px, 6.dp.toPx()))
    }
}

/** A thin horizontal input level meter. */
@Composable
internal fun LevelMeter(level: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(TuneShapes.pill).background(TuneColors.OnNavy.copy(alpha = 0.15f))) {
        Box(
            Modifier
                .fillMaxWidth(level.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(TuneShapes.pill)
                .background(if (level > 0.92f) TuneColors.Record else TuneColors.Sage),
        )
    }
}

/** Progress ring + percent + the current stage, and the step list (web processing view). */
@Composable
internal fun ProcessingView(stage: String, progress: Float, modifier: Modifier = Modifier, onDark: Boolean = false) {
    val animated by animateFloatAsState(progress, tween(Motion.MEDIUM), label = "ring")
    val fg = if (onDark) TuneColors.OnNavy else TuneColors.Navy
    val track = if (onDark) TuneColors.OnNavy.copy(alpha = 0.18f) else TuneColors.Cream
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(132.dp).semantics {
                contentDescription = "Cleaning the recording"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 8.dp.toPx()
                drawArc(track, 0f, 360f, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w))
                drawArc(
                    TuneColors.Ocean, -90f, 360f * animated, false, topLeft = Offset(w / 2, w / 2),
                    size = Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round),
                )
            }
            Text("${(animated * 100).roundToInt()}%", style = MaterialTheme.typography.headlineSmall, color = fg)
        }
        Spacer(Modifier.height(12.dp))
        Text("$stage…", style = MaterialTheme.typography.bodyLarge, color = fg, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ProcessingSteps(stage: String, modifier: Modifier = Modifier) {
    val steps = RecordProcessor.STEPS
    val at = steps.indexOf(stage)
    Column(modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        steps.forEachIndexed { i, s ->
            val done = stage == "Ready" || (at >= 0 && i < at)
            val now = i == at
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(
                        when {
                            done -> TuneColors.Success
                            now -> TuneColors.Ocean
                            else -> TuneColors.Cream
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) Icon(Icons.Rounded.Check, null, tint = TuneColors.OnNavy, modifier = Modifier.size(14.dp))
                    else if (now) Box(Modifier.size(8.dp).clip(CircleShape).background(TuneColors.OnNavy))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    s, style = MaterialTheme.typography.bodyMedium,
                    color = if (done || now) TuneColors.Navy else TuneColors.TextSecondary,
                    fontWeight = if (now) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

/** What cleaning did, as chips (web `Summary`), plus the clipped warning and the honest note. */
@Composable
internal fun CleanSummary(report: CleanReport?, modifier: Modifier = Modifier) {
    if (report == null) return
    val chips = remember(report) {
        buildList {
            if ((report.noiseReducedDb ?: 0.0) > 0.5) add("Background noise −${report.noiseReducedDb} dB")
            add("Rumble below 50 Hz filtered")
            for (m in report.eq) {
                val name = when {
                    m.freq <= 400 -> "Low-mid"
                    m.freq <= 5000 -> "Presence"
                    else -> "Air"
                }
                add("$name ${if (m.gainDb > 0) "+" else "−"}${abs(m.gainDb)} dB")
            }
            if ((report.compressionDb ?: 0.0) > 0.2) add("Gentle compression ${report.compressionDb} dB")
            report.loudnessAfterLufs?.let { add("Loudness $it LUFS") }
            val trimmed = (report.trimmedStartS ?: 0.0) + (report.trimmedEndS ?: 0.0)
            if (trimmed >= 0.3) add("%.1f s of silence trimmed".format(trimmed))
        }
    }
    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { c ->
                Text(
                    c,
                    style = MaterialTheme.typography.labelMedium,
                    color = TuneColors.Navy,
                    modifier = Modifier.clip(TuneShapes.pill).background(TuneColors.Sage.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        if (report.clipped) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = TuneColors.Warning, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Parts were louder than the microphone could take. Cleaning can't undo that distortion.",
                    style = MaterialTheme.typography.bodySmall, color = TuneColors.Warning,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Cleaning lowers steady background sound like hiss, hum, fans and traffic, and evens out the tone and loudness. " +
                "It can't separate the song from people talking or other changing sounds nearby.",
            style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
        )
    }
}

/**
 * A recording's cover drawn from its own waveform (web `recordingArt`): a gradient whose hue comes
 * from the id, 24 bars from the peaks and a small microphone badge. The same every time.
 */
@Composable
fun RecordingCover(id: Long, peaks: List<Double>, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val hue = (((id * 47 + 262) % 360 + 360) % 360).toFloat()
    val top = remember(hue) { Color.hsl(hue, 0.62f, 0.34f) }
    val bottom = remember(hue) { Color.hsl((hue + 50) % 360, 0.70f, 0.14f) }
    val values = if (peaks.isEmpty()) listOf(0.3, 0.6, 0.9, 0.5, 0.8, 0.4, 0.7, 0.35) else peaks
    Box(modifier.size(size).clip(TuneShapes.sm).background(Brush.linearGradient(listOf(top, bottom)))) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = this.size.width / 120f
            val bars = 24
            for (i in 0 until bars) {
                val v = values.getOrElse((i.toFloat() / bars * values.size).toInt()) { 0.4 }.toFloat()
                val h = (8 + v * 46) * unit
                val x = (12 + i * 4) * unit
                drawRoundRect(
                    color = TuneColors.OnNavy.copy(alpha = 0.55f + v * 0.4f),
                    topLeft = Offset(x, 60 * unit - h / 2),
                    size = Size(2.4f * unit, h),
                    cornerRadius = CornerRadius(1.2f * unit),
                )
            }
            drawCircle(TuneColors.OnNavy.copy(alpha = 0.16f), radius = 9 * unit, center = Offset(96 * unit, 22 * unit))
        }
        Icon(
            Icons.Rounded.Mic, null, tint = TuneColors.OnNavy.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = size * 0.11f, end = size * 0.11f).size(size * 0.13f),
        )
    }
}
