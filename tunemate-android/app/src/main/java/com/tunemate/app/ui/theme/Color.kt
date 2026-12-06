package com.tunemate.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Light app palette (DESIGN_SYSTEM.md §2.1). Use these tokens, never raw hex in screens. */
@Immutable
object TuneColors {
    val Paper = Color(0xFFF4F1EA)
    val Cream = Color(0xFFDFD9CB)
    val Surface = Color(0xFFFFFBF8)
    val SurfaceDim = Color(0xFFEBE6DC)
    val Taupe = Color(0xFFC5BFB3)
    val Navy = Color(0xFF2F4463)
    val NavyPressed = Color(0xFF253752)
    val OnNavy = Color(0xFFFFFBF8)
    val OnNavyMuted = Color(0xB8FFFBF8)
    val TextPrimary = Navy
    val TextSecondary = Color(0xFF4A5B75)
    val TextPlaceholder = Color(0xFF3D4F6B)
    val TextDisabled = Color(0xFF8A93A0)
    val Ocean = Color(0xFF4F779B)
    val Sage = Color(0xFFB2C7B6)
    // Darkened from #54848E so OnNavy text on it reaches WCAG AA 4.5:1 (5.0:1).
    val Teal = Color(0xFF467480)
    val Plum = Color(0xFF6B5B7A)
    val Success = Color(0xFF3A7254)
    val Warning = Color(0xFF8A6420)
    val Danger = Color(0xFFB3473F)
    val Record = Color(0xFFC8372D)
    val Divider = Color(0x1A2F4463)
    val Scrim = Color(0x7A0B1220)
    val ShadowSpot = Color(0x380B1220)
}

/** Dark immersive player palette (DESIGN_SYSTEM.md §2.2). */
@Immutable
object PlayerColors {
    val Abyss = Color(0xFF0B1220)
    val Deep = Color(0xFF121B2C)
    val Surface = Color(0xFF1A2639)
    val Raised = Color(0xFF22314A)
    val RaisedHighlight = Color(0xFF2A3B57)
    val PlayerNavy = Color(0xFF2F4463)
    val Text = Color(0xFFEFEBE2)
    val TextSecondary = Color(0xFFC5BFB3)
    val TextDim = Color(0xFF8E9792)
    val Accent = Color(0xFFB2C7B6)
    val Track = Color(0x3DEFEBE2)
    val Glass = Color(0x1FFFFFFF)
    val GlassHairline = Color(0x1AFFFFFF)
    val Danger = Color(0xFFD9776F)
    val Vinyl = Color(0xFF121214)
    val Groove = Color(0x0FFFFFFF)
    val TonearmLight = Color(0xFFC9CDD3)
    val TonearmDark = Color(0xFF8C939C)
}

/** Browse tile fills (with the text colour to use on each). */
val BrowseTileColors: List<Pair<Color, Color>> = listOf(
    TuneColors.Navy to TuneColors.OnNavy,
    TuneColors.Ocean to TuneColors.OnNavy,
    TuneColors.Teal to TuneColors.OnNavy,
    TuneColors.Sage to TuneColors.Navy,
    TuneColors.Cream to TuneColors.Navy,
    TuneColors.Plum to TuneColors.OnNavy,
)
