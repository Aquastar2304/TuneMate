package com.tunemate.app.ui.screens.insights

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlin.math.min

/*
 * Charts for Insights and the monthly recap, drawn with Compose Canvas (no chart library).
 * Every chart grows in once and carries a one-line summary for screen readers.
 */

/** Colours for a chart on a light card or on the navy recap page. */
internal data class ChartColors(
    val bar: Color,
    val peak: Color,
    val track: Color,
    val label: Color,
    val text: Color,
) {
    companion object {
        val Light = ChartColors(
            bar = TuneColors.Ocean.copy(alpha = 0.55f), peak = TuneColors.Navy,
            track = TuneColors.SurfaceDim, label = TuneColors.TextSecondary, text = TuneColors.Navy,
        )
        val OnNavy = ChartColors(
            bar = TuneColors.OnNavy.copy(alpha = 0.35f), peak = TuneColors.Sage,
            track = TuneColors.OnNavy.copy(alpha = 0.08f), label = TuneColors.OnNavyMuted, text = TuneColors.OnNavy,
        )
    }
}

/** Animates 0 → 1 once per [key] (bars grow in). */
@Composable
private fun rememberGrow(key: Any?): Float {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { anim.animateTo(1f, tween(Motion.EXTRA_LONG + 200, easing = Motion.EmphasizedDecelerate)) }
    return anim.value
}

/**
 * Vertical capsule bars, one per value; the highest bar is highlighted. Labels under the bars,
 * shown every [every] bars.
 */
@Composable
internal fun BarChart(
    values: List<Long>,
    labels: List<String>,
    summaryTitle: String,
    format: (Long) -> String,
    modifier: Modifier = Modifier,
    every: Int = 1,
    height: Dp = 120.dp,
    colors: ChartColors = ChartColors.Light,
) {
    if (values.isEmpty()) return
    val max = values.maxOrNull() ?: 0L
    val peak = values.indexOf(max)
    val summary = if (max > 0) "$summaryTitle: most at ${labels.getOrElse(peak) { "" }}, ${format(max)}." else "$summaryTitle: nothing yet."
    val grow = rememberGrow(values)
    Column(modifier.fillMaxWidth().semantics { contentDescription = summary }) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val n = values.size
            val slot = size.width / n
            val barW = min(slot * 0.62f, 22.dp.toPx())
            val radius = CornerRadius(barW / 2, barW / 2)
            for (i in 0 until n) {
                val x = i * slot + (slot - barW) / 2
                // Faint full-height track behind every bar.
                drawRoundRect(colors.track, Offset(x, 0f), Size(barW, size.height), radius)
                val v = values[i]
                if (max > 0 && v > 0) {
                    val h = (v.toFloat() / max * size.height * grow).coerceAtLeast(barW.coerceAtMost(size.height))
                    drawRoundRect(if (i == peak) colors.peak else colors.bar, Offset(x, size.height - h), Size(barW, h), radius)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, l ->
                Text(
                    if (i % every == 0) l else "",
                    style = MaterialTheme.typography.labelSmall, color = colors.label,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                    textAlign = if (every > 1) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** One row of a share list. [fraction] 0..1 of the widest row. */
internal data class ShareRow(val label: String, val fraction: Float, val value: String, val onClick: (() -> Unit)? = null)

/** Horizontal capsule bars: label, bar, value. */
@Composable
internal fun ShareBars(rows: List<ShareRow>, modifier: Modifier = Modifier, colors: ChartColors = ChartColors.Light, summaryTitle: String = "") {
    val grow = rememberGrow(rows)
    val summary = rows.take(3).joinToString(", ") { "${it.label} ${it.value}" }
    Column(modifier.fillMaxWidth().semantics { contentDescription = "$summaryTitle: $summary" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEachIndexed { i, r ->
            Row(
                Modifier.fillMaxWidth().clip(TuneShapes.xs)
                    .then(if (r.onClick != null) Modifier.clickable(onClick = r.onClick) else Modifier)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(r.label, style = MaterialTheme.typography.labelLarge, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.38f))
                Spacer(Modifier.width(8.dp))
                Canvas(Modifier.weight(0.47f).height(10.dp)) {
                    val r2 = CornerRadius(size.height / 2, size.height / 2)
                    drawRoundRect(colors.track, size = size, cornerRadius = r2)
                    val w = (size.width * r.fraction.coerceIn(0.03f, 1f) * grow).coerceAtLeast(size.height)
                    drawRoundRect(if (i == 0) colors.peak else colors.bar, size = Size(w, size.height), cornerRadius = r2)
                }
                Spacer(Modifier.width(8.dp))
                Text(r.value, style = MaterialTheme.typography.labelMedium, color = colors.label, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.weight(0.15f))
            }
        }
    }
}

/** A capsule split into coloured segments (top genres) with a legend under it. */
@Composable
internal fun StackedShareBar(rows: List<Pair<String, Double>>, modifier: Modifier = Modifier, onNavy: Boolean = false) {
    if (rows.isEmpty()) return
    val palette = if (onNavy) listOf(TuneColors.Sage, TuneColors.Ocean, TuneColors.Teal, TuneColors.Cream, TuneColors.Plum, TuneColors.Taupe)
    else listOf(TuneColors.Fill, TuneColors.Ocean, TuneColors.Teal, TuneColors.Sage, TuneColors.Plum, TuneColors.Taupe)
    val top = rows.take(5)
    val rest = (1.0 - top.sumOf { it.second }).coerceAtLeast(0.0)
    val segments = if (rest > 0.01) top + ("Other" to rest) else top
    val total = segments.sumOf { it.second }.takeIf { it > 0 } ?: 1.0
    val grow = rememberGrow(rows)
    val textColor = if (onNavy) TuneColors.OnNavy else TuneColors.Navy
    val subColor = if (onNavy) TuneColors.OnNavyMuted else TuneColors.TextSecondary
    Column(modifier.fillMaxWidth().semantics { contentDescription = "Top genres: " + top.joinToString(", ") { "${it.first} ${pct(it.second)}" } }) {
        Canvas(Modifier.fillMaxWidth().height(18.dp).clip(TuneShapes.pill)) {
            var x = 0f
            val gap = 2.dp.toPx()
            segments.forEachIndexed { i, (_, share) ->
                val w = (share / total).toFloat() * size.width * grow
                if (w > gap) drawRect(palette[i % palette.size], Offset(x, 0f), Size(w - gap, size.height))
                x += w
            }
        }
        Spacer(Modifier.height(12.dp))
        segments.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                pair.forEach { (label, share) ->
                    val i = segments.indexOfFirst { it.first == label }
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(10.dp)) { drawCircle(palette[i.coerceAtLeast(0) % palette.size]) }
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(6.dp))
                        Text(pct(share), style = MaterialTheme.typography.labelMedium, color = subColor)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Donut ring (e.g. finished vs skipped) with text in the middle. */
@Composable
internal fun RingStat(fraction: Float, centre: String, modifier: Modifier = Modifier, size: Dp = 88.dp, colors: ChartColors = ChartColors.Light) {
    val grow = rememberGrow(fraction)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(colors.track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(colors.peak, -90f, 360f * fraction.coerceIn(0f, 1f) * grow, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(centre, style = MaterialTheme.typography.titleMedium, color = colors.text)
    }
}

/** "42%"; a small but real share reads "<1%", never "0%" (QA screens D14). */
internal fun pct(share: Double): String {
    val rounded = Math.round(share * 100)
    return if (rounded == 0L && share > 0.0) "<1%" else "$rounded%"
}
