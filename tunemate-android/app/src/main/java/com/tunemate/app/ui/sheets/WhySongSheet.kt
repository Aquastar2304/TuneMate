package com.tunemate.app.ui.sheets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.Reason
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ToastController
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/**
 * "Not for me" (F-057): hides the song from every mix at once (Home, For You, the Mix screen),
 * tells the server, and offers Undo. If the server call fails the song comes back.
 */
fun markNotForMe(container: AppContainer, toast: ToastController, track: TrackOut) {
    if (!container.recoHidden.hide(track.id)) return
    container.appScope.launch {
        try {
            container.api.recoFeedback(track.id, "not_interested")
            toast.showAction("Removed from your mixes", "Undo") {
                container.recoHidden.unhide(track.id)
                container.appScope.launch {
                    runCatching { container.api.recoFeedback(track.id, "not_interested", undo = true) }
                }
            }
        } catch (e: ApiException) {
            container.recoHidden.unhide(track.id)
            toast.show(e.message, ToastKind.Warn)
        }
    }
}

/** "Why this song?" for a mix track: the reason, factor bars, More like this, Not for me (F-057). */
@Composable
fun WhySongSheet(track: TrackOut, mixKey: String, dismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    val factors: List<Reason> = track.factors.ifEmpty { listOfNotNull(track.reason) }.filter { it.text.isNotBlank() }
    val isDaily = mixKey.startsWith("daily:")

    fun notForMe() {
        markNotForMe(container, toast, track)
        dismiss()
    }

    fun moreLikeThis() {
        busy = true
        scope.launch {
            try {
                container.api.recoFeedback(track.id, "more_like_this")
                said = "yes"
                toast.show("Got it. You'll see more like this.", ToastKind.Ok)
            } catch (e: ApiException) {
                said = "error"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.gutter)
            .padding(bottom = Spacing.x4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = TuneColors.Ocean, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (isDaily) "WHY IT'S IN TODAY'S PLAYLIST" else "WHY THIS SONG?",
                style = MaterialTheme.typography.labelSmall, color = TuneColors.Ocean,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.coverUrl, track.id, Modifier.size(56.dp), style = track.styles.firstOrNull(), shape = TuneShapes.sm)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(Spacing.x5))
        if (factors.isEmpty()) {
            Text("Picked for you.", style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextSecondary)
        } else {
            factors.forEachIndexed { i, f -> FactorRow(f, i) }
        }

        AnimatedVisibility(said != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(
                when (said) {
                    "yes" -> "Got it. You'll see more like this."
                    else -> "That didn't save. Try again."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (said == "yes") TuneColors.Success else TuneColors.Danger,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        Spacer(Modifier.height(Spacing.x5))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlineButton("Not for me", onClick = { notForMe() }, enabled = !busy, icon = Icons.Rounded.ThumbDown, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            PrimaryButton(
                "More like this", onClick = { moreLikeThis() }, enabled = !busy && said != "yes",
                loading = busy && said == null, icon = Icons.Rounded.ThumbUp, modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "\"Not for me\" takes the song out of every mix, for good.",
            style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
        )
    }
}

@Composable
private fun FactorRow(f: Reason, index: Int) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val share = f.share
    val target = if (share == null) 0f else share.toFloat().coerceIn(0.06f, 1f)
    val width by animateFloatAsState(
        if (shown) target else 0f,
        tween(Motion.LONG, delayMillis = 60 * index, easing = Motion.EmphasizedDecelerate),
        label = "factor",
    )
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.text, style = MaterialTheme.typography.bodyLarge, color = TuneColors.Navy, modifier = Modifier.weight(1f))
            if (share != null) {
                Text("${(share * 100).toInt().coerceIn(0, 100)}%", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
            }
        }
        if (share != null) {
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(TuneShapes.pill)
                    .background(TuneColors.SurfaceDim)
                    .semantics { contentDescription = "${(share * 100).toInt()} percent of the match" },
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(width).clip(TuneShapes.pill).background(if (index == 0) TuneColors.Navy else TuneColors.Ocean))
            }
        }
    }
}
