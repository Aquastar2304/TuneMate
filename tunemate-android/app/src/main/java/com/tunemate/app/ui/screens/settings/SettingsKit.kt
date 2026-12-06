package com.tunemate.app.ui.screens.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes

/*
 * Small building blocks shared by the account screens (Auth, Onboarding, Profile, Settings):
 * grouped setting cards, rows, the navy switch and the text field. Kept in this package so the
 * shared ui/components stay untouched.
 */

/** A titled group of rows on one `surface` card (DESIGN_SYSTEM.md §10 Settings). */
@Composable
fun SettingsGroup(
    title: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
        if (title != null) {
            Text(
                title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = TuneColors.TextSecondary,
                modifier = Modifier.padding(start = Spacing.x1, bottom = Spacing.x2),
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(TuneShapes.md).background(TuneColors.Surface).animateContentSize(tween(Motion.MEDIUM, easing = Motion.Standard)),
            content = content,
        )
        if (footer != null) {
            Text(
                footer,
                style = MaterialTheme.typography.bodySmall,
                color = TuneColors.TextSecondary,
                modifier = Modifier.padding(start = Spacing.x1, top = Spacing.x2, end = Spacing.x1),
            )
        }
    }
}

/** Hairline between rows inside a [SettingsGroup]. */
@Composable
fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 64.dp), thickness = 1.dp, color = TuneColors.Divider)
}

/** Round icon well used at the start of setting rows. */
@Composable
fun SettingIcon(icon: ImageVector, modifier: Modifier = Modifier, tint: androidx.compose.ui.graphics.Color = TuneColors.Navy) {
    Box(modifier.size(36.dp).clip(TuneShapes.circle).background(TuneColors.SurfaceDim), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/**
 * One setting: icon, title, optional subtitle, optional trailing control and optional content
 * below (an inline form). The whole row is the click target when [onClick] is set.
 */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
                else Modifier
            )
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = Spacing.x4, vertical = Spacing.x3)
            .animateContentSize(tween(Motion.MEDIUM, easing = Motion.Standard)),
    ) {
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                SettingIcon(icon, tint = if (destructive) TuneColors.Danger else TuneColors.Navy)
                Spacer(Modifier.width(Spacing.x3))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (destructive) TuneColors.Danger else TuneColors.Navy,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(Spacing.x2))
                // A switch in the trailing slot is announced with the row's title (QA screens D13).
                androidx.compose.runtime.CompositionLocalProvider(LocalSwitchLabel provides title) { trailing() }
            }
        }
        if (below != null) {
            Column(Modifier.fillMaxWidth().padding(start = if (icon != null) 48.dp else 0.dp, top = Spacing.x3), content = below)
        }
    }
}

/** Label for a [TuneSwitch] with none of its own (set by [SettingRow] to its title). */
val LocalSwitchLabel = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** Navy Material switch. [label] (or the enclosing SettingRow's title) is its accessible name. */
@Composable
fun TuneSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true, modifier: Modifier = Modifier, label: String? = null) {
    val name = label ?: LocalSwitchLabel.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier.then(
            if (name != null) Modifier.semantics { contentDescription = name } else Modifier,
        ),
        colors = SwitchDefaults.colors(
            checkedThumbColor = TuneColors.OnNavy,
            checkedTrackColor = TuneColors.Primary,
            checkedBorderColor = TuneColors.Primary,
            uncheckedThumbColor = TuneColors.TextSecondary,
            uncheckedTrackColor = TuneColors.SurfaceDim,
            uncheckedBorderColor = TuneColors.Taupe,
            disabledCheckedTrackColor = TuneColors.Navy.copy(alpha = 0.38f),
            disabledCheckedThumbColor = TuneColors.OnNavy,
            disabledUncheckedTrackColor = TuneColors.SurfaceDim,
            disabledUncheckedThumbColor = TuneColors.TextDisabled,
            disabledUncheckedBorderColor = TuneColors.Taupe,
        ),
    )
}

/**
 * The app's text field: label above, a `surfaceDim` box (md radius) with an optional leading icon
 * and trailing slot, a hint or error line below. Border turns navy while focused, danger on error.
 */
@Composable
fun TuneField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    leading: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    hint: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: (() -> Unit)? = null,
    maxLength: Int = 200,
    singleLine: Boolean = true,
    autofill: ContentType? = null,
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        when {
            error != null -> TuneColors.Danger
            focused -> TuneColors.Navy
            else -> TuneColors.SurfaceDim
        },
        tween(Motion.SHORT),
        label = "fieldBorder",
    )
    Column(modifier) {
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, modifier = Modifier.padding(start = Spacing.x1, bottom = 6.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(maxLength)) },
            enabled = enabled,
            singleLine = singleLine,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = TuneColors.Navy),
            cursorBrush = SolidColor(TuneColors.Navy),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = imeAction, autoCorrectEnabled = !password && keyboardType == KeyboardType.Text),
            keyboardActions = KeyboardActions(onAny = { if (onImeAction != null) onImeAction() else defaultKeyboardAction(imeAction) }),
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .then(if (autofill != null) Modifier.semantics { contentType = autofill } else Modifier),
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(TuneShapes.md)
                        .background(TuneColors.SurfaceDim)
                        .border(1.5.dp, borderColor, TuneShapes.md)
                        .padding(horizontal = Spacing.x4, vertical = Spacing.x3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (leading != null) {
                        Icon(leading, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(Spacing.x3))
                    }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(Spacing.x2))
                        trailing()
                    }
                }
            },
        )
        val below = error ?: hint
        if (below != null) {
            Text(
                below,
                style = MaterialTheme.typography.bodySmall,
                color = if (error != null) TuneColors.Danger else TuneColors.TextSecondary,
                modifier = Modifier.padding(start = Spacing.x1, top = Spacing.x1),
            )
        }
    }
}

/** A small pill button used inside rows ("Edit", "Clear", "Add"). */
@Composable
fun RowPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, filled: Boolean = false, destructive: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val fg = when {
        filled -> TuneColors.OnNavy
        destructive -> TuneColors.Danger
        else -> TuneColors.Navy
    }
    Box(
        modifier
            .height(36.dp)
            .pressScale(interaction)
            .clip(TuneShapes.pill)
            .background(if (filled) TuneColors.Primary else TuneColors.SurfaceDim)
            .clickable(interaction, androidx.compose.material3.ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = Spacing.x4),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
    }
}

/** Row of evenly spaced items used for inline forms. */
@Composable
fun InlineActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.x3), horizontalArrangement = Arrangement.spacedBy(Spacing.x2), verticalAlignment = Alignment.CenterVertically) {
        content()
    }
}
