package com.tunemate.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes

/** Shimmer band moving left to right over 1200 ms (DESIGN_SYSTEM.md §8.11). */
fun Modifier.shimmer(dark: Boolean = false): Modifier = composed {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "shimmerX",
    )
    val base = if (dark) PlayerColors.Raised else TuneColors.SurfaceDim
    val high = if (dark) PlayerColors.RaisedHighlight else TuneColors.Paper
    background(
        Brush.linearGradient(
            colors = listOf(base, high, base),
            start = Offset(x * 600f - 300f, 0f),
            end = Offset(x * 600f, 300f),
        )
    )
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = TuneShapes.sm, dark: Boolean = false) {
    Box(modifier.clip(shape).shimmer(dark))
}

/** A 64 dp track-row placeholder. */
@Composable
fun SkeletonTrackRow(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(Spacing.trackRowHeight).padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBox(Modifier.size(Spacing.thumb))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            SkeletonBox(Modifier.fillMaxWidth(0.6f).height(14.dp), TuneShapes.xs)
            Spacer(Modifier.height(8.dp))
            SkeletonBox(Modifier.fillMaxWidth(0.35f).height(10.dp), TuneShapes.xs)
        }
    }
}

/** A list of [rows] skeleton rows. */
@Composable
fun SkeletonList(rows: Int = 6, modifier: Modifier = Modifier) {
    Column(modifier) { repeat(rows) { SkeletonTrackRow() } }
}

/** A square-card placeholder. */
@Composable
fun SkeletonCard(size: Dp = 148.dp, modifier: Modifier = Modifier) {
    Column(modifier.width(size)) {
        SkeletonBox(Modifier.size(size), TuneShapes.md)
        Spacer(Modifier.height(8.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(12.dp), TuneShapes.xs)
    }
}

@Composable
private fun StateLayout(
    icon: ImageVector,
    title: String,
    message: String?,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(96.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = TuneColors.Navy, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            PrimaryButton(actionLabel, onAction)
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(10.dp))
            SecondaryButton(secondaryLabel, onSecondary)
        }
    }
}

/** Empty list: icon in a cream circle, a title, one line of guidance and one action. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) = StateLayout(icon, title, message, actionLabel, onAction, modifier)

/**
 * Error: the mapped message and "Try again". Never a blank screen. An optional second action
 * (e.g. "Play your downloads" when offline) sits under it.
 */
@Composable
fun ErrorState(
    message: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) = StateLayout(
    if (offline) Icons.Rounded.CloudOff else Icons.Rounded.ErrorOutline,
    if (offline) "You're offline" else "Something went wrong",
    message,
    if (onRetry != null) "Try again" else null,
    onRetry,
    modifier,
    secondaryLabel,
    onSecondary,
)

/** Slim bar: offline (navy) or waking (ocean). */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, color: Color = TuneColors.Navy, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().background(color).padding(horizontal = Spacing.gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavy, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) TuneTextButton(actionLabel, onAction, color = TuneColors.Cream)
    }
}

/**
 * Screen header row for inner screens: back arrow (pops one screen) and a title.
 * Pressing the arrow is the same as Back (it goes through the Navigator, not a BackHandler).
 */
@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, showBack: Boolean = true, actions: @Composable () -> Unit = {}) {
    val navigator = LocalNavigator.current
    Row(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { navigator.pop() })
        else Spacer(Modifier.width(16.dp))
        Text(
            title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        actions()
    }
}
