package com.tunemate.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.tunemate.app.ui.LocalAppContainer
import java.io.File
import com.tunemate.app.ui.theme.TuneShapes
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A cover image (Coil) that falls back to deterministic generated music artwork when there is no
 * URL or it fails to load — a Kotlin port of frontend/src/art.js (same seed, hues and motifs:
 * vinyl, waveform, equaliser, rings, sound hills), so a song looks the same on web and Android.
 */
@Composable
fun Artwork(
    url: String?,
    seedId: Long,
    modifier: Modifier = Modifier,
    style: String? = null,
    shape: Shape = TuneShapes.sm,
    contentDescription: String? = null,
    localFile: File? = null,
) {
    // A saved cover (downloaded song, F-083) comes first, so artwork shows offline; if it can't
    // be read, the URL is tried, then the generated art.
    var localFailed by remember(localFile) { mutableStateOf(false) }
    var failed by remember(url) { mutableStateOf(false) }
    val useLocal = localFile != null && !localFailed
    val real = useLocal || (!url.isNullOrBlank() && !url.startsWith("data:image/svg") && !failed)
    Box(modifier.clip(shape)) {
        // Generated art underneath: shown while loading (and under the cover's crossfade), and
        // when there is no or a broken cover. It replays a recorded layer, so it costs little.
        GeneratedArt(seedId, style, Modifier.fillMaxSize())
        if (real) {
            AsyncImage(
                model = if (useLocal) localFile else url,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { if (useLocal) localFailed = true else failed = true },
            )
        }
    }
}

/** The saved cover of a downloaded song for the current account, or null (index lookup only). */
@Composable
fun rememberLocalCover(trackId: Long, enabled: Boolean = true): File? {
    val downloads = LocalAppContainer.current.downloads
    val items by downloads.items.collectAsState()
    return remember(items, trackId, enabled) { if (enabled && trackId > 0) downloads.localCover(trackId) else null }
}

/** Seeded values for the generated art (pure; unit tested against art.js numbers). */
class ArtSeed(val id: Long, style: String?) {
    val hue: Int
    val hue2: Int
    val motif: Int = (abs(id) % MOTIFS).toInt()
    private val rng = Mulberry32(((id * 2654435761L + 17) and 0xFFFFFFFFL).toInt())

    init {
        val base = style?.let { STYLE_HUES[it] }
        hue = if (base != null) (base + (rng.next() * 40).roundToInt() - 20 + 360) % 360 else (rng.next() * 360).roundToInt()
        hue2 = (hue + 30 + (rng.next() * 40).roundToInt()) % 360
    }

    fun next(): Double = rng.next()

    companion object {
        const val MOTIFS = 5
        val STYLE_HUES = mapOf(
            "folk" to 28, "classical" to 262, "devotional" to 42, "traditional" to 12,
            "regional_pop" to 320, "indie" to 190, "instrumental" to 160, "modern_regional" to 280,
        )
    }
}

/** mulberry32, identical to art.js (32-bit integer maths). */
class Mulberry32(seed: Int) {
    private var a = seed

    fun next(): Double {
        a += 0x6d2b79f5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
    }
}

private fun hsl(h: Int, s: Float, l: Float, a: Float = 1f) = Color.hsl(((h % 360) + 360f) % 360f, s, l, a)

@Composable
fun GeneratedArt(seedId: Long, style: String? = null, modifier: Modifier = Modifier) {
    // Recorded into a graphics layer once per size (and seed): scrolling and recomposition replay
    // the display list instead of rebuilding gradients and motifs on every draw.
    Spacer(
        modifier.drawWithCache {
            val layer = obtainGraphicsLayer()
            val k = size.minDimension / 120f
            layer.record { scale(k, k, pivot = Offset.Zero) { drawArt(ArtSeed(seedId, style)) } }
            onDrawBehind { drawLayer(layer) }
        },
    )
}

/**
 * The same generated art as a plain bitmap, for places outside Compose (the media notification
 * and lock screen use it when a song has no cover, or the cover cannot be fetched).
 */
fun renderGeneratedArt(seedId: Long, style: String?, sizePx: Int = 512): android.graphics.Bitmap {
    val image = androidx.compose.ui.graphics.ImageBitmap(sizePx, sizePx)
    val canvas = androidx.compose.ui.graphics.Canvas(image)
    val k = sizePx / 120f
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
        androidx.compose.ui.unit.Density(1f),
        androidx.compose.ui.unit.LayoutDirection.Ltr,
        canvas,
        Size(sizePx.toFloat(), sizePx.toFloat()),
    ) {
        scale(k, k, pivot = Offset.Zero) { drawArt(ArtSeed(seedId, style)) }
    }
    return image.asAndroidBitmap()
}

private fun DrawScope.drawArt(seed: ArtSeed) {
    val box = Size(120f, 120f)
    drawRect(Brush.linearGradient(listOf(hsl(seed.hue, 0.70f, 0.52f), hsl(seed.hue2, 0.65f, 0.16f)), Offset.Zero, Offset(120f, 120f)), size = box)
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), Offset(30f, 24f), 108f), size = box)
    val r = { seed.next().toFloat() }
    when (seed.motif) {
        0 -> { // vinyl
            val cx = 62 + r() * 10
            val cy = 64 + r() * 8
            val c = Offset(cx, cy)
            drawCircle(Color(0xFF111111).copy(alpha = 0.92f), 48f, c)
            var g = 20f
            while (g < 46f) {
                drawCircle(Color.White.copy(alpha = 0.07f), g, c, style = Stroke(0.8f)); g += 3.2f
            }
            drawCircle(hsl(seed.hue + 160, 0.75f, 0.62f), 15f, c)
            drawCircle(Color(0xFF111111), 2.6f, c)
            drawArc(Color.White.copy(alpha = 0.22f), 200f, 50f, false, Offset(cx - 42, cy - 42), Size(84f, 84f), style = Stroke(3f, cap = StrokeCap.Round))
        }
        1 -> { // waveform
            val n = 26
            for (i in 0 until n) {
                val x = 10 + i * (100f / n)
                val h = 6 + abs(sin(i * 0.55 + r() * 2)).toFloat() * 34 * (0.5f + r() * 0.5f)
                drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(x, 60 - h / 2), Size(2.2f, h), CornerRadius(1.1f))
            }
        }
        2 -> { // equaliser
            for (i in 0 until 9) {
                val h = 18 + r() * 66
                drawRoundRect(hsl(seed.hue + i * 9, 0.9f, 0.85f, 0.55f + r() * 0.4f), Offset(12 + i * 11.2f, 108 - h), Size(7f, h), CornerRadius(3.5f))
            }
        }
        3 -> { // rings
            val c = Offset(30 + r() * 60, 30 + r() * 60)
            for (ring in 1..7) {
                drawCircle(Color.White.copy(alpha = (0.42f - ring * 0.05f).coerceAtLeast(0f)), ring * 11f, c, style = Stroke(2.6f - ring * 0.25f))
            }
            drawCircle(Color.White.copy(alpha = 0.9f), 6f, c)
        }
        else -> { // sound hills
            for (layer in 0 until 4) {
                val base = 62f + layer * 14
                val amp = 6 + r() * 10
                val ph = r() * 6
                val path = Path().apply {
                    moveTo(0f, base)
                    var x = 0
                    while (x <= 120) {
                        lineTo(x.toFloat(), base + sin(x / 18f + ph) * amp); x += 10
                    }
                    lineTo(120f, 120f); lineTo(0f, 120f); close()
                }
                drawPath(path, hsl(seed.hue + 20 + layer * 14, 0.70f, (70 - layer * 12) / 100f, 0.55f))
            }
            drawCircle(Color.White.copy(alpha = 0.8f), 11f, Offset(84 + r() * 16, 28 + r() * 10))
        }
    }
}
