package com.tunemate.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes

/** Press feedback: scale to 0.96 while pressed (100 ms). */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(Motion.MICRO), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
private fun BaseButton(
    text: String,
    onClick: () -> Unit,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    border: BorderStroke? = null,
    height: Dp = 52.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = height)
            .pressScale(interaction)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(TuneShapes.pill)
            .background(container)
            .then(if (border != null) Modifier.border(border, TuneShapes.pill) else Modifier)
            .clickable(interaction, indication = androidx.compose.material3.ripple(), enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), color = content, strokeWidth = 2.dp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Navy fill: one per screen (Sign in, Save, Play). */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: ImageVector? = null) =
    BaseButton(text, onClick, TuneColors.Primary, TuneColors.OnNavy, modifier, enabled, loading, icon)

/** Cream fill (Shuffle, Cancel next to a primary). */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: ImageVector? = null) =
    BaseButton(text, onClick, TuneColors.Cream, TuneColors.Navy, modifier, enabled, loading, icon)

/** Ocean fill for accent actions. */
@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: ImageVector? = null) =
    BaseButton(text, onClick, TuneColors.Ocean, TuneColors.OnNavy, modifier, enabled, loading, icon)

/** 1.5 dp navy outline. */
@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) =
    BaseButton(text, onClick, Color.Transparent, TuneColors.Navy, modifier, enabled, false, icon, BorderStroke(1.5.dp, TuneColors.Navy))

/** Destructive (Delete, Sign out). */
@Composable
fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) =
    BaseButton(text, onClick, TuneColors.Danger, TuneColors.OnNavy, modifier, enabled, loading)

/** Text-only button ("See all", "Resend code"). */
@Composable
fun TuneTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = TuneColors.Navy, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(TuneShapes.pill)
            .clickable(interaction, indication = androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/** 48 dp touch target with a 24 dp icon; [filled] = 44 dp navy circle. */
@Composable
fun TuneIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = TuneColors.Navy,
    filled: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    shape: Shape = TuneShapes.circle,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            // Never below a 48 dp touch target (review-security-ux #4); the icon keeps its size.
            .size(size.coerceAtLeast(48.dp))
            .pressScale(interaction)
            .clip(shape)
            .clickable(interaction, indication = androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f),
        contentAlignment = Alignment.Center,
    ) {
        if (filled) {
            Box(Modifier.size(44.dp).clip(TuneShapes.circle).background(TuneColors.Fill), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription, tint = TuneColors.OnNavy, modifier = Modifier.size(iconSize))
            }
        } else {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

/** 56 dp navy play circle for playlist headers. */
@Composable
fun PlayFab(onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.PlayArrow, contentDescription: String = "Play") {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(56.dp)
            .pressScale(interaction)
            .clip(TuneShapes.circle)
            .background(TuneColors.Primary)
            .clickable(interaction, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = TuneColors.OnNavy, modifier = Modifier.size(30.dp))
    }
}
