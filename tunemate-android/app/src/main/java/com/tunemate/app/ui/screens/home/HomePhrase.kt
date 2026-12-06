package com.tunemate.app.ui.screens.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemate.app.ui.player.rememberAnimationsEnabled
import com.tunemate.app.ui.theme.Manrope
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class PhraseSymbol { Note, Wave, Sparkle, Rhythm }

/** The Home phrases, each paired with the symbol that appears beside it. */
internal val HOME_PHRASES: List<Pair<String, PhraseSymbol>> = listOf(
    "Music that moves with you." to PhraseSymbol.Note,
    "Your rhythm. Your world." to PhraseSymbol.Rhythm,
    "Every moment has a soundtrack." to PhraseSymbol.Wave,
    "Find your next favourite." to PhraseSymbol.Sparkle,
    "Let the music take over." to PhraseSymbol.Wave,
    "Made for your everyday rhythm." to PhraseSymbol.Rhythm,
    "Your day, in perfect harmony." to PhraseSymbol.Note,
    "Feel every moment." to PhraseSymbol.Sparkle,
)

/** Where the phrases start: different on each visit, then they follow in order. */
internal fun phraseStart(seed: Long): Int {
    val n = HOME_PHRASES.size
    return (((seed % n) + n) % n).toInt()
}

/** One phrase's cycle, in ms. */
private object C {
    const val TEXT_IN = 450f
    const val SYMBOL_IN_AT = 150f
    const val SYMBOL_IN = 420f
    const val VANISH_AT = 4_600f
    const val VANISH = 340f
    const val TEXT_OUT_AT = 4_700f
    const val TEXT_OUT = 300f
    const val TOTAL = 5_100f
}

private fun seg(t: Float, start: Float, duration: Float): Float = ((t - start) / duration).coerceIn(0f, 1f)
private fun easeOut(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)
private fun easeIn(x: Float): Float = x * x * x
private fun backOut(x: Float): Float {
    val c1 = 1.70158f
    val y = x - 1f
    return 1f + (c1 + 1f) * y * y * y + c1 * y * y
}

/**
 * The Home header's big script phrase (like the "What Will You Listen Today?" reference): one
 * short phrase at a time in a script face, with a small symbol on its right. Each phrase rises in,
 * its symbol pops in (from alternating sides) and moves gently; after about 5 s the symbol
 * vanishes in a burst of dots, the phrase fades, and the next one comes in with a new symbol.
 * With "Remove animations" on, one phrase shows still.
 */
@Composable
internal fun HomePhrase(modifier: Modifier = Modifier) {
    val animate = rememberAnimationsEnabled()
    var index by remember { mutableIntStateOf(phraseStart(System.currentTimeMillis() / 60_000)) }
    var t by remember { mutableFloatStateOf(if (animate) 0f else C.TEXT_IN + C.SYMBOL_IN) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        while (true) {
            animate(0f, C.TOTAL, animationSpec = tween(C.TOTAL.toInt(), easing = LinearEasing)) { v, _ -> t = v }
            index = (index + 1) % HOME_PHRASES.size
        }
    }
    val (text, symbol) = HOME_PHRASES[index]
    val fromSide = if (index % 2 == 0) 1f else -1f
    val textAlpha = { easeOut(seg(t, 0f, C.TEXT_IN)) * (1f - seg(t, C.TEXT_OUT_AT, C.TEXT_OUT)) }
    val textShift = { (1f - easeOut(seg(t, 0f, C.TEXT_IN))) * 12f - easeIn(seg(t, C.TEXT_OUT_AT, C.TEXT_OUT)) * 10f }
    val symbolIn = { if (t < C.SYMBOL_IN_AT) 0f else backOut(seg(t, C.SYMBOL_IN_AT, C.SYMBOL_IN)) }
    val vanish = { seg(t, C.VANISH_AT, C.VANISH) }
    val life = { seg(t, C.SYMBOL_IN_AT, C.VANISH_AT - C.SYMBOL_IN_AT) }

    Row(
        modifier
            .fillMaxWidth()
            .height(128.dp)
            .padding(horizontal = Spacing.gutter)
            .clearAndSetSemantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = TextStyle(fontFamily = Manrope.script, fontSize = 46.sp, lineHeight = 54.sp, color = TuneColors.Navy),
            maxLines = 2,
            // Script swashes reach left of the first letter and below the line: give them room
            // and let them draw past the text box instead of being clipped.
            overflow = TextOverflow.Visible,
            modifier = Modifier.weight(1f).padding(start = 6.dp, top = 2.dp, bottom = 8.dp).graphicsLayer {
                alpha = textAlpha()
                translationY = textShift() * density
            },
        )
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            // The burst of dots left when the symbol vanishes.
            Canvas(Modifier.size(56.dp)) {
                val out = vanish()
                if (out <= 0f || out >= 1f) return@Canvas
                val c = Offset(size.width / 2f, size.height / 2f)
                val dist = size.minDimension * (0.15f + 0.5f * easeOut(out))
                for (i in 0 until 7) {
                    val a = (i / 7f) * 2f * PI.toFloat() + 0.4f
                    drawCircle(
                        TuneColors.Highlight.copy(alpha = (1f - out) * 0.9f),
                        radius = 2.8.dp.toPx() * (1f - out * 0.6f),
                        center = Offset(c.x + cos(a) * dist, c.y + sin(a) * dist),
                    )
                }
            }
            Box(
                Modifier.size(48.dp).graphicsLayer {
                    val inP = symbolIn().coerceAtLeast(0f)
                    val out = vanish()
                    val s = inP * (1f - 0.8f * easeIn(out))
                    scaleX = s
                    scaleY = s
                    alpha = inP.coerceAtMost(1f) * (1f - out)
                    translationX = (1f - inP.coerceAtMost(1f)) * fromSide * 24.dp.toPx()
                    rotationZ = out * 120f
                },
                contentAlignment = Alignment.Center,
            ) {
                PhraseSymbolView(symbol, life)
            }
        }
    }
}

/** The small symbols, each with its own gentle movement (driven by [life], 0..1). */
@Composable
private fun PhraseSymbolView(symbol: PhraseSymbol, life: () -> Float) {
    when (symbol) {
        PhraseSymbol.Note -> Icon(
            Icons.Rounded.MusicNote, null, tint = TuneColors.Highlight,
            modifier = Modifier.size(42.dp).graphicsLayer {
                val l = life()
                translationY = -sin(l * 4f * PI.toFloat()) * 4.dp.toPx()
                rotationZ = sin(l * 6f * PI.toFloat()) * 8f
            },
        )
        PhraseSymbol.Sparkle -> Icon(
            Icons.Rounded.AutoAwesome, null, tint = TuneColors.Highlight,
            modifier = Modifier.size(38.dp).graphicsLayer {
                val l = life()
                val tw = 1f + 0.14f * sin(l * 6f * PI.toFloat())
                scaleX = tw
                scaleY = tw
                rotationZ = l * 60f
            },
        )
        PhraseSymbol.Wave -> Canvas(Modifier.size(40.dp)) {
            val l = life()
            val bars = 5
            val w = size.width / (bars * 2f - 1f)
            for (i in 0 until bars) {
                val h = size.height * (0.3f + 0.6f * (0.5f + 0.5f * sin(l * 10f * PI.toFloat() + i * 1.1f)))
                drawRoundRect(
                    TuneColors.Highlight,
                    topLeft = Offset(i * 2f * w, (size.height - h) / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(w / 2f),
                )
            }
        }
        PhraseSymbol.Rhythm -> Canvas(Modifier.size(40.dp)) {
            val l = life()
            val r = size.width * 0.11f
            for (i in 0 until 3) {
                val bounce = sin((l * 6f - i * 0.18f) * 2f * PI.toFloat()).coerceAtLeast(0f)
                val x = size.width * (0.2f + 0.3f * i)
                val y = size.height * 0.62f - bounce * size.height * 0.3f
                drawCircle(if (i == 1) TuneColors.Highlight else TuneColors.Highlight, radius = r, center = Offset(x, y))
            }
        }
    }
}
