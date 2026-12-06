package com.tunemate.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The approved dark azure palette (design review, 7 Dec 2026):
 * Dark Azure #00638E, deep azure #004A6B, mist azure #8CB9CC, Light Azure #BFD8E3,
 * Onyx #000000 / #141414, Charcoal #2B2B2B, Paper White #FFFFFF (text only, never a big box).
 * Token names are kept from the first design so every screen picks the palette up unchanged.
 */
private object Azure {
    val Dark = Color(0xFF00638E)
    val Deep = Color(0xFF004A6B)
    val Mist = Color(0xFF8CB9CC)
    val Light = Color(0xFFBFD8E3)
    val Onyx = Color(0xFF000000)
    val Onyx2 = Color(0xFF141414)
    val Charcoal = Color(0xFF2B2B2B)
    val White = Color(0xFFFFFFFF)
}

/** App palette. Use these tokens, never raw hex in screens. */
@Immutable
object TuneColors {
    /** The page base (under the gradient, see [Backdrop]). */
    val Paper = Azure.Onyx
    /** Secondary surfaces: chips, search box, small round buttons. */
    val Cream = Azure.Charcoal
    /** Cards, sheets and dialogs. */
    val Surface = Azure.Onyx2
    val SurfaceDim = Azure.Charcoal
    /** Hairline borders. */
    val Taupe = Azure.Light.copy(alpha = 0.18f)
    /** Main text and icons (the name is historical). */
    val Navy = Azure.White
    val NavyPressed = Azure.Deep
    /** Text and icons on fills and buttons. */
    val OnNavy = Azure.White
    val OnNavyMuted = Azure.White.copy(alpha = 0.72f)
    val TextPrimary = Navy
    /** Dark fills: panels, the nav bar, icon circles. */
    val Fill = Azure.Onyx2
    /** Main buttons and play buttons. */
    val Primary = Azure.Dark
    /** The selected tab's pill. */
    val NavSelected = Azure.Dark
    /** Small decorative accents that must show on the azure gradient (the Home phrase symbol). */
    val Highlight = Azure.Light
    val TextSecondary = Azure.Mist
    val TextPlaceholder = Azure.Mist.copy(alpha = 0.85f)
    val TextDisabled = Azure.Light.copy(alpha = 0.40f)
    /** Accent fills (accent buttons, accent mix cards). */
    val Ocean = Azure.Dark
    val Sage = Azure.Charcoal
    val Teal = Azure.Deep
    val Plum = Azure.Charcoal
    val Success = Color(0xFF5FB38A)
    val Warning = Color(0xFFD9A441)
    /** Destructive actions and errors keep a red so they still read as "danger". */
    val Danger = Color(0xFFE5534B)
    /** The record button keeps its red so it still reads as "recording". */
    val Record = Color(0xFFC8372D)
    val Divider = Azure.Light.copy(alpha = 0.10f)
    val Scrim = Color(0xB3000000)
    val ShadowSpot = Color(0x66000000)
}

/** The page background: deep azure at the top fading into black (the approved gradient). */
object Backdrop {
    val Top = Azure.Deep
    val page: Brush = Brush.verticalGradient(
        0f to Azure.Deep,
        0.22f to Color(0xFF002C40),
        0.5f to Azure.Onyx,
        1f to Azure.Onyx,
    )
}

/** Dark immersive player palette, in the same azure family. */
@Immutable
object PlayerColors {
    val Abyss = Azure.Onyx
    val Deep = Color(0xFF071015)
    val Surface = Azure.Onyx2
    val Raised = Azure.Charcoal
    val RaisedHighlight = Color(0xFF34393D)
    val PlayerNavy = Azure.Deep
    val Text = Azure.White
    val TextSecondary = Azure.Light
    val TextDim = Color(0xFF8AA3AE)
    val Accent = Azure.Mist
    val Track = Color(0x3DFFFFFF)
    val Glass = Color(0x1FFFFFFF)
    val GlassHairline = Color(0x1AFFFFFF)
    val Danger = Color(0xFFE5534B)
    val Vinyl = Color(0xFF121214)
    val Groove = Color(0x0FFFFFFF)
    val TonearmLight = Color(0xFFC9CDD3)
    val TonearmDark = Color(0xFF8C939C)
}

/** Browse tile fills (with the text colour to use on each). */
val BrowseTileColors: List<Pair<Color, Color>> = listOf(
    TuneColors.Fill to TuneColors.OnNavy,
    TuneColors.Ocean to TuneColors.OnNavy,
    TuneColors.Teal to TuneColors.OnNavy,
    TuneColors.Sage to TuneColors.Navy,
    TuneColors.Cream to TuneColors.Navy,
    TuneColors.Plum to TuneColors.OnNavy,
)
