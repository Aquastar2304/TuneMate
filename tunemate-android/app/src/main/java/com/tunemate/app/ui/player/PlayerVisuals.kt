package com.tunemate.app.ui.player

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.tunemate.app.core.prefs.ArtworkMode
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.ui.components.ArtSeed
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.rememberLocalCover
import com.tunemate.app.ui.sharedArtwork
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// Motion helpers
// ---------------------------------------------------------------------------------------------

/** False when the system "Remove animations" setting is on (ANIMATOR_DURATION_SCALE == 0). */
@Composable
internal fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    fun read() = android.provider.Settings.Global.getFloat(
        context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) > 0f
    val enabled = remember(context) { androidx.compose.runtime.mutableStateOf(read()) }
    // Re-read on every resume: "Remove animations" may have been changed while the app was open.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) enabled.value = read()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return enabled.value
}

/**
 * A rotation angle that turns at [degreesPerSecond] while [spinning], eases up to speed in 400 ms,
 * and on stop decelerates to rest over 600 ms, keeping its angle so it resumes from the same spot.
 * Read `.value` in a draw/graphicsLayer lambda so only the layer is invalidated per frame.
 */
@Composable
internal fun rememberSpinAngle(spinning: Boolean, degreesPerSecond: Float): State<Float> {
    val angle = remember { mutableFloatStateOf(0f) }
    val speed = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        val target = if (spinning) 1f else 0f
        if (!spinning && speed.floatValue == 0f) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtMs = ((now - last) / 1_000_000f).coerceIn(0f, 64f)
            last = now
            val s = speed.floatValue
            val next = if (target > s) min(1f, s + dtMs / 400f) else max(0f, s - dtMs / 600f)
            speed.floatValue = next
            angle.floatValue = (angle.floatValue + next * degreesPerSecond * dtMs / 1000f) % 360f
            if (!spinning && next == 0f) break
        }
    }
    return angle
}

// ---------------------------------------------------------------------------------------------
// Artwork-derived colour (DESIGN_SYSTEM.md §2.3)
// ---------------------------------------------------------------------------------------------

/** [base] tints the background gradient (clamped dark), [glow] is a lighter tone for blobs/glow. */
@Immutable
internal data class ArtworkColors(val base: Color, val glow: Color)

internal val DefaultArtworkColors = ArtworkColors(PlayerColors.PlayerNavy, PlayerColors.Accent)

/** In-memory results per cover (or per generated-art seed); recomputing is cheap but flickers. */
private val artworkColorCache = LruCache<String, ArtworkColors>(64)

private fun colorKey(item: NowPlaying): String =
    item.coverUrl?.takeIf { it.isNotBlank() } ?: "seed:${item.trackId}:${item.styles.firstOrNull().orEmpty()}"

/** Palette colours for the current cover; falls back to the generated art's hue. */
@Composable
internal fun rememberArtworkColors(item: NowPlaying?): ArtworkColors {
    val context = LocalContext.current
    val key = item?.let(::colorKey)
    var colors by remember { mutableStateOf(key?.let { artworkColorCache.get(it) } ?: DefaultArtworkColors) }
    LaunchedEffect(key) {
        if (item == null || key == null) return@LaunchedEffect
        artworkColorCache.get(key)?.let { colors = it; return@LaunchedEffect }
        val computed: ArtworkColors? = try {
            computeArtworkColors(context.applicationContext, item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (computed == null) return@LaunchedEffect
        artworkColorCache.put(key, computed)
        colors = computed
    }
    return colors
}

private suspend fun computeArtworkColors(context: Context, item: NowPlaying): ArtworkColors = withContext(Dispatchers.Default) {
    val url = item.coverUrl?.takeIf { it.isNotBlank() && !it.startsWith("data:image/svg") }
    var baseRgb: Int? = null
    var glowRgb: Int? = null
    if (url != null) {
        val request = ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
        val result = SingletonImageLoader.get(context).execute(request)
        val bitmap = (result as? SuccessResult)?.image?.toBitmap()
        if (bitmap != null) {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            baseRgb = (palette.darkVibrantSwatch ?: palette.vibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch)?.rgb
            glowRgb = (palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch)?.rgb
        }
    }
    val fallback = ArtSeed(item.trackId, item.styles.firstOrNull()).let { Color.hsl(it.hue.toFloat(), 0.70f, 0.52f).toArgb() }
    ArtworkColors(base = clampBase(baseRgb ?: fallback), glow = clampGlow(glowRgb ?: baseRgb ?: fallback))
}

/** Cap saturation at 0.55 and darken until relative luminance ≤ 0.06 (pText stays ≥ 8:1). */
private fun clampBase(argb: Int): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[1] = min(hsl[1], 0.55f)
    var c = ColorUtils.HSLToColor(hsl)
    var guard = 0
    while (ColorUtils.calculateLuminance(c) > 0.06 && guard < 60) {
        hsl[2] = max(0f, hsl[2] - 0.015f)
        c = ColorUtils.HSLToColor(hsl)
        guard++
    }
    return Color(c)
}

/** A visible but calm tone for blobs and the glow behind the artwork. */
private fun clampGlow(argb: Int): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    hsl[1] = hsl[1].coerceIn(0.25f, 0.6f)
    hsl[2] = hsl[2].coerceIn(0.5f, 0.68f)
    return Color(ColorUtils.HSLToColor(hsl))
}

// ---------------------------------------------------------------------------------------------
// Artwork modes
// ---------------------------------------------------------------------------------------------

/**
 * The full player's artwork in the chosen [mode]. [modifier] sizes it (square); the shared
 * element (mini → full morph) is applied to the main visual of each mode.
 */
@Composable
internal fun PlayerArtwork(
    item: NowPlaying,
    mode: ArtworkMode,
    playing: Boolean,
    glow: Color,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    when (mode) {
        ArtworkMode.Turntable -> Turntable(item, playing, animate, modifier)
        ArtworkMode.Disc -> Disc(item, playing, glow, animate, modifier)
        ArtworkMode.Square -> SquareCover(item, playing, animate, modifier)
    }
}

/** Cover image that crossfades (300 ms) when the track changes. */
@Composable
private fun CoverCrossfade(item: NowPlaying, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape) {
    AnimatedContent(
        targetState = item,
        contentKey = { it.mediaId },
        transitionSpec = { fadeIn(tween(Motion.MEDIUM)) togetherWith fadeOut(tween(Motion.MEDIUM)) },
        modifier = modifier,
        label = "cover",
    ) { shown ->
        Artwork(
            shown.coverUrl, shown.trackId, Modifier.fillMaxSize(),
            style = shown.styles.firstOrNull(), shape = shape,
            contentDescription = "${shown.title} cover art",
            localFile = rememberLocalCover(shown.trackId, enabled = !shown.isRecording),
        )
    }
}

/** Plinth, spinning vinyl with the cover as the label, and a tonearm that swings in on play. */
@Composable
private fun Turntable(item: NowPlaying, playing: Boolean, animate: Boolean, modifier: Modifier) {
    val angle = rememberSpinAngle(playing && animate, 200f) // 33⅓ rpm: 1800 ms per turn
    val arm by animateFloatAsState(
        targetValue = if (playing) 22f else 0f,
        animationSpec = if (animate) tween(450, easing = Motion.Standard) else snap(),
        label = "tonearm",
    )
    Box(
        modifier
            .aspectRatio(1f)
            .sharedArtwork()
            .shadow(24.dp, TuneShapes.xl, ambientColor = PlayerColors.Abyss, spotColor = PlayerColors.Abyss)
            .clip(TuneShapes.xl)
            .background(Brush.verticalGradient(listOf(PlayerColors.RaisedHighlight, PlayerColors.PlayerNavy, PlayerColors.Raised))),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = maxWidth
            val record = w * 0.80f
            Box(
                Modifier
                    .offset(x = w * 0.44f - record / 2, y = w * 0.52f - record / 2)
                    .size(record),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) { drawVinyl() }
                Box(
                    Modifier.fillMaxSize().graphicsLayer { rotationZ = angle.value },
                    contentAlignment = Alignment.Center,
                ) {
                    // A faint mark on the record so the spin reads even on plain labels.
                    Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2
                        drawArc(
                            PlayerColors.Text.copy(alpha = 0.10f), -80f, 26f, false,
                            topLeft = Offset(center.x - r * 0.72f, center.y - r * 0.72f), size = Size(r * 1.44f, r * 1.44f),
                            style = Stroke(r * 0.03f, cap = StrokeCap.Round),
                        )
                    }
                    CoverCrossfade(item, Modifier.fillMaxSize(0.45f), TuneShapes.circle)
                }
                Canvas(Modifier.fillMaxSize()) { drawVinylSheen() }
            }
            Canvas(Modifier.fillMaxSize()) { drawTonearm(arm) }
        }
    }
}

private fun DrawScope.drawVinyl() {
    val r = size.minDimension / 2
    val c = center
    drawCircle(PlayerColors.Vinyl, r, c)
    var g = r * 0.5f
    val groove = Stroke(width = 0.8.dp.toPx())
    while (g < r * 0.96f) {
        drawCircle(PlayerColors.Groove, g, c, style = groove)
        g += r * 0.034f
    }
    drawCircle(PlayerColors.Abyss, r - r * 0.01f, c, style = Stroke(r * 0.02f))
}

private fun DrawScope.drawVinylSheen() {
    val r = size.minDimension / 2
    val c = center
    val box = Size(r * 1.8f, r * 1.8f)
    val tl = Offset(c.x - r * 0.9f, c.y - r * 0.9f)
    drawArc(PlayerColors.Text.copy(alpha = 0.07f), 200f, 50f, false, tl, box, style = Stroke(r * 0.08f, cap = StrokeCap.Round))
    drawArc(PlayerColors.Text.copy(alpha = 0.05f), 20f, 40f, false, tl, box, style = Stroke(r * 0.06f, cap = StrokeCap.Round))
    // Spindle.
    drawCircle(PlayerColors.TonearmDark, r * 0.035f, c)
    drawCircle(PlayerColors.TonearmLight, r * 0.022f, c)
}

private fun DrawScope.drawTonearm(angle: Float) {
    val w = size.width
    val pivot = Offset(w * 0.86f, w * 0.15f)
    val metal = Brush.linearGradient(
        listOf(PlayerColors.TonearmLight, PlayerColors.TonearmDark),
        start = Offset(pivot.x - w * 0.05f, pivot.y), end = Offset(pivot.x + w * 0.05f, pivot.y + w * 0.6f),
    )
    drawCircle(PlayerColors.Raised, w * 0.085f, pivot)
    drawCircle(brush = metal, radius = w * 0.06f, center = pivot)
    rotate(angle, pivot) {
        // Counterweight behind the pivot.
        drawRoundRect(
            brush = metal,
            topLeft = Offset(pivot.x - w * 0.035f, pivot.y - w * 0.13f),
            size = Size(w * 0.07f, w * 0.075f),
            cornerRadius = CornerRadius(w * 0.014f),
        )
        val elbow = Offset(pivot.x, pivot.y + w * 0.48f)
        val head = Offset(pivot.x - w * 0.06f, pivot.y + w * 0.60f)
        val arm = Path().apply {
            moveTo(pivot.x, pivot.y)
            lineTo(elbow.x, elbow.y)
            lineTo(head.x, head.y)
        }
        drawPath(arm, brush = metal, style = Stroke(width = w * 0.022f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        rotate(28f, head) {
            drawRoundRect(
                brush = metal,
                topLeft = Offset(head.x - w * 0.03f, head.y - w * 0.02f),
                size = Size(w * 0.06f, w * 0.085f),
                cornerRadius = CornerRadius(w * 0.012f),
            )
        }
        drawCircle(PlayerColors.TonearmLight, w * 0.024f, pivot)
        drawCircle(PlayerColors.TonearmDark, w * 0.01f, pivot)
    }
}

/** Round cover with breathing organic blobs and a soft glow behind it. */
@Composable
private fun Disc(item: NowPlaying, playing: Boolean, glow: Color, animate: Boolean, modifier: Modifier) {
    val angle = rememberSpinAngle(playing && animate, 18f) // one turn per 20 s
    val amplitude by animateFloatAsState(
        targetValue = if (playing) 1.04f else 1.01f,
        animationSpec = if (animate) tween(600) else snap(),
        label = "blobAmp",
    )
    val zero = remember { mutableFloatStateOf(0f) }
    val phases: List<State<Float>> = if (animate) {
        val transition = rememberInfiniteTransition(label = "blobs")
        listOf(6000, 7500, 9000).map { ms ->
            transition.animateFloat(
                initialValue = 0f, targetValue = (2 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(ms, easing = LinearEasing)), label = "blob$ms",
            )
        }
    } else {
        listOf(zero, zero, zero)
    }
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.39f
            drawCircle(
                Brush.radialGradient(listOf(glow.copy(alpha = 0.35f), Color.Transparent), center, size.minDimension * 0.55f),
                radius = size.minDimension * 0.55f, center = center,
            )
            val breathe = { p: Float -> 1f + (amplitude - 1f) * (0.5f + 0.5f * sin(p * 2f)) }
            val p1 = phases[0].value
            val p2 = phases[1].value
            val p3 = phases[2].value
            drawPath(blobPath(center, r * 1.22f * breathe(p3), p3, 7, 0.06f), glow.copy(alpha = 0.16f))
            drawPath(blobPath(center, r * 1.15f * breathe(p2), p2, 3, 0.05f), PlayerColors.Accent.copy(alpha = 0.22f))
            drawPath(blobPath(center, r * 1.08f * breathe(p1), p1, 0, 0.04f), glow.copy(alpha = 0.45f))
        }
        Box(
            Modifier
                .fillMaxSize(0.78f)
                .sharedArtwork()
                .shadow(20.dp, TuneShapes.circle, ambientColor = PlayerColors.Abyss, spotColor = PlayerColors.Abyss)
                .graphicsLayer { rotationZ = angle.value }
                .clip(TuneShapes.circle),
        ) {
            CoverCrossfade(item, Modifier.fillMaxSize(), TuneShapes.circle)
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(PlayerColors.Text.copy(alpha = 0.10f), r - 1.dp.toPx(), center, style = Stroke(1.dp.toPx()))
                drawCircle(PlayerColors.Abyss.copy(alpha = 0.85f), r * 0.07f, center)
                drawCircle(PlayerColors.Glass, r * 0.12f, center, style = Stroke(r * 0.03f))
            }
        }
    }
}

/** A smooth closed blob around [c] whose radius wobbles with [phase]. */
private fun blobPath(c: Offset, radius: Float, phase: Float, seed: Int, wobble: Float): Path {
    val n = 9
    val pts = List(n) { i ->
        val a = (i.toFloat() / n) * (2 * PI).toFloat()
        val k = 1f + wobble * (0.6f * sin(phase + i * 1.7f + seed) + 0.4f * sin(2 * phase + i * 0.9f + seed * 2))
        Offset(c.x + cos(a) * radius * k, c.y + sin(a) * radius * k)
    }
    fun mid(a: Offset, b: Offset) = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    return Path().apply {
        val start = mid(pts[n - 1], pts[0])
        moveTo(start.x, start.y)
        for (i in 0 until n) {
            val p = pts[i]
            val m = mid(p, pts[(i + 1) % n])
            quadraticTo(p.x, p.y, m.x, m.y)
        }
        close()
    }
}

/** Big rounded cover that settles slightly smaller while paused. */
@Composable
private fun SquareCover(item: NowPlaying, playing: Boolean, animate: Boolean, modifier: Modifier) {
    val scale by animateFloatAsState(
        targetValue = if (playing) 1f else 0.9f,
        animationSpec = if (animate) Motion.dragSettle() else snap(),
        label = "coverScale",
    )
    Box(
        modifier
            .aspectRatio(1f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .sharedArtwork()
            .shadow(24.dp, TuneShapes.xl, ambientColor = PlayerColors.Abyss, spotColor = PlayerColors.Abyss)
            .clip(TuneShapes.xl),
    ) {
        CoverCrossfade(item, Modifier.fillMaxSize(), TuneShapes.xl)
    }
}
