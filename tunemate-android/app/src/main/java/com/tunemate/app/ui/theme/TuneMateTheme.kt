package com.tunemate.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private val LightScheme = lightColorScheme(
    primary = TuneColors.Navy,
    onPrimary = TuneColors.OnNavy,
    primaryContainer = TuneColors.Cream,
    onPrimaryContainer = TuneColors.Navy,
    secondary = TuneColors.Ocean,
    onSecondary = TuneColors.OnNavy,
    secondaryContainer = TuneColors.Sage,
    onSecondaryContainer = TuneColors.Navy,
    tertiary = TuneColors.Teal,
    onTertiary = TuneColors.OnNavy,
    background = TuneColors.Paper,
    onBackground = TuneColors.Navy,
    surface = TuneColors.Surface,
    onSurface = TuneColors.Navy,
    surfaceVariant = TuneColors.SurfaceDim,
    onSurfaceVariant = TuneColors.TextSecondary,
    surfaceContainer = TuneColors.Surface,
    surfaceContainerHigh = TuneColors.SurfaceDim,
    surfaceContainerHighest = TuneColors.SurfaceDim,
    surfaceContainerLow = TuneColors.Paper,
    outline = TuneColors.Taupe,
    outlineVariant = TuneColors.Divider,
    error = TuneColors.Danger,
    onError = TuneColors.OnNavy,
    scrim = TuneColors.Scrim,
)

private val PlayerScheme = darkColorScheme(
    primary = PlayerColors.Accent,
    onPrimary = PlayerColors.Abyss,
    secondary = PlayerColors.TextSecondary,
    background = PlayerColors.Abyss,
    onBackground = PlayerColors.Text,
    surface = PlayerColors.Surface,
    onSurface = PlayerColors.Text,
    surfaceVariant = PlayerColors.Raised,
    onSurfaceVariant = PlayerColors.TextSecondary,
    outline = PlayerColors.GlassHairline,
    error = PlayerColors.Danger,
    scrim = TuneColors.Scrim,
)

/** The light cream/navy app theme. The app does not follow system dark mode in 3.0.0. */
@Composable
fun TuneMateTheme(content: @Composable () -> Unit) {
    val typography = remember(Manrope.family) { tuneTypography() }
    MaterialTheme(colorScheme = LightScheme, typography = typography, shapes = TuneShapes.material, content = content)
}

/** Dark immersive theme for the full player, queue and player sheets. */
@Composable
fun PlayerTheme(content: @Composable () -> Unit) {
    val typography = remember(Manrope.family) { tuneTypography() }
    MaterialTheme(colorScheme = PlayerScheme, typography = typography, shapes = TuneShapes.material, content = content)
}
