package com.tunemate.app.ui.screens.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * The TuneMate mark drawn in Compose (two bars over a smile), in navy. With [live] the bars
 * breathe gently, like the web's live logo.
 */
@Composable
fun TuneLogo(size: Dp, modifier: Modifier = Modifier, live: Boolean = true, color: Color = TuneColors.Navy) {
    val transition = rememberInfiniteTransition(label = "logo")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "logoPhase",
    )
    Canvas(modifier.size(size).semantics { contentDescription = "TuneMate" }) {
        val w = this.size.width
        val h = this.size.height
        val t = if (live) phase else 0.25f
        val a = 0.5f + 0.5f * sin(2 * PI * t).toFloat()
        val b = 0.5f + 0.5f * sin(2 * PI * (t + 0.33f)).toFloat()
        val barW = w * 0.12f
        val bottom = h * 0.54f
        val shortH = h * (0.16f + 0.06f * a)
        val tallH = h * (0.28f + 0.06f * b)
        val radius = CornerRadius(barW * 0.3f, barW * 0.3f)
        drawRoundRect(color, Offset(w * 0.34f, bottom - shortH), Size(barW, shortH), radius)
        drawRoundRect(color, Offset(w * 0.52f, bottom - tallH), Size(barW, tallH), radius)
        drawArc(
            color = color,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(w * 0.2f, h * 0.18f),
            size = Size(w * 0.6f, h * 0.58f),
            style = Stroke(width = w * 0.09f, cap = StrokeCap.Round),
        )
    }
}

/** Drifting colour orbs and a quiet equaliser behind the Auth hero. Decorative only. */
@Composable
fun AuthBackdrop(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "backdrop")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
        label = "drift",
    )
    val beat by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "beat",
    )
    val orbs = remember {
        listOf(
            Triple(TuneColors.Ocean, 0.15f, 0.25f),
            Triple(TuneColors.Sage, 0.85f, 0.2f),
            Triple(TuneColors.Teal, 0.6f, 0.75f),
        )
    }
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        orbs.forEachIndexed { i, (color, x, y) ->
            val angle = 2 * PI * (drift + i / 3f)
            val cx = w * x + (w * 0.08f) * sin(angle).toFloat()
            val cy = h * y + (h * 0.06f) * sin(angle * 1.3 + i).toFloat()
            val r = w * (0.42f + 0.05f * i)
            drawCircle(
                brush = Brush.radialGradient(listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0f)), center = Offset(cx, cy), radius = r),
                radius = r,
                center = Offset(cx, cy),
            )
        }
        // Equaliser along the bottom edge.
        val bars = 32
        val gap = w / bars
        val barW = gap * 0.42f
        for (i in 0 until bars) {
            val base = 0.3f + ((i * 47) % 70) / 100f
            val wave = 0.5f + 0.5f * sin(2 * PI * (beat + (i * 0.37f) % 1.6f / 1.6f)).toFloat()
            val bh = h * 0.16f * base * (0.45f + 0.55f * wave)
            drawRoundRect(
                color = TuneColors.Navy.copy(alpha = 0.10f),
                topLeft = Offset(i * gap + (gap - barW) / 2, h - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2, barW / 2),
            )
        }
    }
}

/** One word at a time, sliding up into place every 2.4 s ("Music for your morning run"). */
@Composable
fun RotatingWord(words: List<String>, modifier: Modifier = Modifier, color: Color = TuneColors.Ocean) {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(words) {
        while (true) {
            delay(2400)
            index = (index + 1) % words.size
        }
    }
    AnimatedContent(
        targetState = index,
        transitionSpec = {
            (slideInVertically(tween(Motion.LONG, easing = Motion.EmphasizedDecelerate)) { it } + fadeIn(tween(Motion.LONG))) togetherWith
                (slideOutVertically(tween(Motion.SHORT)) { -it } + fadeOut(tween(Motion.SHORT)))
        },
        modifier = modifier,
        label = "rotatingWord",
    ) { i ->
        Text(words[i], style = MaterialTheme.typography.headlineMedium, color = color, maxLines = 1)
    }
}

/**
 * Six code boxes over one hidden field: typing auto-advances, Backspace goes back, paste and
 * SMS autofill (one-time-code content type) fill every box at once.
 */
@Composable
fun CodeBoxes(
    code: String,
    onCodeChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checking: Boolean = false,
    length: Int = 6,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onDone: () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pulse = rememberInfiniteTransition(label = "checking")
    val checkingAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "checkingAlpha",
    )
    BasicTextField(
        value = code,
        onValueChange = { raw -> onCodeChange(raw.filter { it.isDigit() }.take(length)) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
        interactionSource = interaction,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics { contentType = ContentType.SmsOtpCode },
        decorationBox = { _ ->
            Row(
                Modifier.fillMaxWidth().alpha(if (checking) checkingAlpha else 1f),
                horizontalArrangement = Arrangement.spacedBy(Spacing.x2, Alignment.CenterHorizontally),
            ) {
                repeat(length) { i ->
                    val digit = code.getOrNull(i)?.toString().orEmpty()
                    val active = focused && enabled && (i == code.length || (i == length - 1 && code.length == length))
                    CodeBox(digit, active, Modifier.weight(1f))
                }
            }
        },
    )
}

@Composable
private fun CodeBox(digit: String, active: Boolean, modifier: Modifier) {
    val border by animateColorAsState(
        when {
            active -> TuneColors.Navy
            digit.isNotEmpty() -> TuneColors.Ocean
            else -> TuneColors.SurfaceDim
        },
        tween(Motion.SHORT),
        label = "codeBorder",
    )
    val scale by animateFloatAsState(if (digit.isNotEmpty()) 1f else 0.94f, Motion.likePop(), label = "codePop")
    Box(
        modifier
            .widthIn(max = 54.dp)
            .height(58.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(TuneShapes.md)
            .background(if (digit.isNotEmpty()) TuneColors.Surface else TuneColors.SurfaceDim)
            .border(if (active) 2.dp else 1.5.dp, border, TuneShapes.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(digit, style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy)
    }
}
