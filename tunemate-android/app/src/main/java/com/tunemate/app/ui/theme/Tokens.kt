package com.tunemate.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Radii (DESIGN_SYSTEM.md §4). */
object TuneShapes {
    val xs = RoundedCornerShape(6.dp)
    val sm = RoundedCornerShape(10.dp)
    val md = RoundedCornerShape(16.dp)
    val lg = RoundedCornerShape(24.dp)
    val xl = RoundedCornerShape(32.dp)
    val sheet = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val pill = RoundedCornerShape(percent = 50)
    val circle = CircleShape

    val material = Shapes(
        extraSmall = xs,
        small = sm,
        medium = md,
        large = lg,
        extraLarge = xl,
    )
}

/** 4-dp grid (DESIGN_SYSTEM.md §5). */
object Spacing {
    val x1: Dp = 4.dp
    val x2: Dp = 8.dp
    val x3: Dp = 12.dp
    val x4: Dp = 16.dp
    val x5: Dp = 20.dp
    val x6: Dp = 24.dp
    val x8: Dp = 32.dp
    val x10: Dp = 40.dp
    val x12: Dp = 48.dp

    /** Screen gutter. */
    val gutter: Dp = 20.dp
    val section: Dp = 28.dp
    val headerToContent: Dp = 12.dp
    val railGap: Dp = 12.dp
    val gridGap: Dp = 10.dp
    val trackRowHeight: Dp = 64.dp
    val thumb: Dp = 48.dp
    val touch: Dp = 48.dp

    val navBarHeight: Dp = 64.dp
    val navBarBottomMargin: Dp = 12.dp
    val miniPlayerHeight: Dp = 64.dp
    val miniPlayerGap: Dp = 8.dp
    val contentMaxWidth: Dp = 720.dp
    val navMaxWidth: Dp = 420.dp
    /** The live logo of the launch intro. */
    val launchLogo: Dp = 96.dp
}

/** Motion (DESIGN_SYSTEM.md §9). Durations in ms. */
object Motion {
    const val MICRO = 100
    const val SHORT = 200
    const val MEDIUM = 300
    const val LONG = 400
    const val EXTRA_LONG = 500

    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Linear: Easing = LinearEasing

    fun <T> navPill(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 500f)
    fun <T> dragSettle(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 380f)
    fun <T> likePop(): SpringSpec<T> = spring(dampingRatio = 0.45f, stiffness = 600f)
    fun <T> lift(): SpringSpec<T> = spring(dampingRatio = 0.7f, stiffness = 700f)
    fun <T> gentle(): SpringSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
}
