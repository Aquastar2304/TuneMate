package com.tunemate.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay

enum class ToastKind { Info, Ok, Warn }

data class ToastMessage(
    val text: String,
    val kind: ToastKind = ToastKind.Info,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val durationMs: Long = if (actionLabel != null) 4_500 else 4_000,
    val id: Long = System.nanoTime(),
)

/** Snackbar-like toasts. A new toast replaces the current one. Never takes Back. */
@Stable
class ToastController {
    var current by mutableStateOf<ToastMessage?>(null)
        private set

    fun show(message: ToastMessage) {
        current = message
    }

    fun show(text: String, kind: ToastKind = ToastKind.Info, durationMs: Long = 4_000) =
        show(ToastMessage(text, kind, durationMs = durationMs))

    fun showAction(text: String, actionLabel: String, onAction: () -> Unit) =
        show(ToastMessage(text, actionLabel = actionLabel, onAction = onAction))

    fun dismiss(id: Long? = null) {
        if (id == null || current?.id == id) current = null
    }
}

/** Draws the current toast as a navy pill above the bottom chrome. */
@Composable
fun ToastHost(controller: ToastController, modifier: Modifier = Modifier) {
    val message = controller.current
    val a11y = LocalAccessibilityManager.current
    LaunchedEffect(message?.id) {
        val m = message ?: return@LaunchedEffect
        // TalkBack / switch users get the system's recommended (longer) time to reach Undo.
        val ms = a11y?.calculateRecommendedTimeoutMillis(
            m.durationMs, containsIcons = m.kind != ToastKind.Info, containsText = true, containsControls = m.actionLabel != null,
        ) ?: m.durationMs
        delay(ms)
        controller.dismiss(m.id)
    }
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = slideInVertically(tween(200)) { it / 4 } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(150)) { it / 4 } + fadeOut(tween(150)),
    ) {
        val m = message ?: return@AnimatedVisibility
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp)
                .shadow(12.dp, TuneShapes.pill, ambientColor = TuneColors.ShadowSpot, spotColor = TuneColors.ShadowSpot)
                .clip(TuneShapes.pill)
                .background(TuneColors.Navy)
                // A light hairline keeps the pill readable over navy cards (QA nav D5).
                .border(1.dp, TuneColors.OnNavy.copy(alpha = 0.28f), TuneShapes.pill)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .clickable(onClickLabel = "Dismiss") { controller.dismiss(m.id) }
                .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (m.kind) {
                ToastKind.Ok -> Icon(Icons.Rounded.CheckCircle, null, tint = TuneColors.Sage, modifier = Modifier.size(20.dp))
                ToastKind.Warn -> Icon(Icons.Rounded.ErrorOutline, null, tint = TuneColors.Danger, modifier = Modifier.size(20.dp))
                ToastKind.Info -> Unit
            }
            if (m.kind != ToastKind.Info) Spacer(Modifier.width(10.dp))
            Text(m.text, style = MaterialTheme.typography.bodyMedium, color = TuneColors.OnNavy, modifier = Modifier.weight(1f, fill = false))
            if (m.actionLabel != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.heightIn(min = 48.dp).clip(TuneShapes.pill).clickable(role = Role.Button) {
                        m.onAction?.invoke(); controller.dismiss(m.id)
                    }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(m.actionLabel, style = MaterialTheme.typography.labelLarge, color = TuneColors.Cream)
                }
            } else {
                Spacer(Modifier.width(10.dp))
            }
        }
    }
}
