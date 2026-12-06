package com.tunemate.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes

fun Tab.icon(): ImageVector = when (this) {
    Tab.Home -> Icons.Rounded.Home
    Tab.Search -> Icons.Rounded.Search
    Tab.Record -> Icons.Rounded.Mic
    Tab.ForYou -> Icons.Rounded.AutoAwesome
    Tab.Library -> Icons.Rounded.LibraryMusic
}

/**
 * Floating navy pill nav bar. The active tab grows into a cream pill with its label (spring),
 * inactive tabs show only the icon. The Record icon turns red while recording.
 */
@Composable
fun PillNavBar(current: Tab?, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, recording: Boolean = false) {
    Row(
        modifier
            .widthIn(max = Spacing.navMaxWidth)
            .fillMaxWidth()
            .padding(horizontal = Spacing.gutter)
            .height(Spacing.navBarHeight)
            .shadow(12.dp, TuneShapes.pill, ambientColor = TuneColors.ShadowSpot, spotColor = TuneColors.ShadowSpot)
            .clip(TuneShapes.pill)
            .background(TuneColors.Fill)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Tab.entries.forEach { tab ->
            NavItem(tab, selected = tab == current, recording = recording && tab == Tab.Record, onClick = { onSelect(tab) })
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, recording: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) TuneColors.NavSelected else Color.Transparent, tween(Motion.SHORT), label = "navBg")
    val fg by animateColorAsState(
        when {
            // Lighter red: Record red on navy was 1.9:1 (non-text content needs 3:1).
            recording -> com.tunemate.app.ui.theme.PlayerColors.Danger
            selected -> TuneColors.Navy
            else -> TuneColors.OnNavyMuted
        },
        tween(Motion.SHORT), label = "navFg",
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .height(48.dp)
            .widthIn(min = 48.dp)
            .animateContentSize(Motion.navPill())
            .clip(TuneShapes.pill)
            .background(bg)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Tab, onClick = onClick)
            .semantics {
                this.selected = selected
                if (recording) stateDescription = "Recording"
            }
            .padding(horizontal = if (selected) 16.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The selected tab shows its label as text: naming the icon too read it twice.
            Icon(tab.icon(), contentDescription = if (selected) null else tab.label, tint = fg, modifier = Modifier.size(24.dp))
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(tween(160, delayMillis = 80)) + expandHorizontally(Motion.navPill()),
                exit = fadeOut(tween(100)) + shrinkHorizontally(Motion.navPill()),
            ) {
                Row {
                    Spacer(Modifier.width(8.dp))
                    Text(tab.label, style = MaterialTheme.typography.labelLarge, color = TuneColors.Navy, maxLines = 1)
                }
            }
        }
    }
}
