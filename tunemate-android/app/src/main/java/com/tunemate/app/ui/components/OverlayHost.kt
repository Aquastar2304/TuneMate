package com.tunemate.app.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalOverlayId
import com.tunemate.app.navigation.Navigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.OverlayEntry
import com.tunemate.app.ui.LocalBackPreview
import com.tunemate.app.ui.backPreviewDialog
import com.tunemate.app.ui.backPreviewSheet
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.PlayerColors
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Draws the Navigator's overlays (except the full player, which AppScaffold draws for the shared
 * artwork transition) inside the activity window, with enter/exit animations. Sheets slide up and
 * can be dragged down to dismiss; dialogs fade and scale. Tapping the scrim closes the overlay.
 * Back is handled by the single root back handler (Navigator closes the top overlay, running a
 * dialog's onDismiss first). Each overlay's content gets LocalOverlayId, so a BackGuard inside it
 * belongs to that overlay.
 */
@Composable
fun OverlayHost(
    overlays: List<OverlayEntry>,
    navigator: Navigator,
    content: @Composable (overlay: Overlay, dismiss: () -> Unit) -> Unit,
) {
    val drawn = overlays.filter { it.overlay != Overlay.FullPlayer }
    val preview = LocalBackPreview.current
    val displayed = remember { mutableStateListOf<OverlayEntry>() }
    LaunchedEffect(drawn) {
        drawn.forEach { e -> if (displayed.none { it.id == e.id }) displayed.add(e) }
    }
    displayed.toList().forEach { entry ->
        key(entry.id) {
            val visible = drawn.any { it.id == entry.id }
            val state = remember { MutableTransitionState(false) }
            state.targetState = visible
            if (!visible && state.isIdle && !state.currentState) {
                LaunchedEffect(Unit) { displayed.removeAll { it.id == entry.id } }
            }
            val dismiss = { navigator.closeOverlay(entry.id) }
            CompositionLocalProvider(LocalOverlayId provides entry.id) {
                when (val overlay = entry.overlay) {
                    is Overlay.Dialog -> DialogLayer(state, overlay.spec, dismiss, Modifier.backPreviewDialog(preview, entry.id))
                    else -> SheetLayer(
                        state,
                        dark = overlay.isDark(),
                        onDismiss = dismiss,
                        // The queue panel is the deepest player surface (DESIGN_SYSTEM §10).
                        darkColor = if (overlay == Overlay.Queue) PlayerColors.Deep else PlayerColors.Surface,
                        modifier = Modifier.backPreviewSheet(preview, entry.id),
                    ) { content(overlay, dismiss) }
                }
            }
        }
    }
}

private fun Overlay.isDark(): Boolean = when (this) {
    Overlay.Queue, Overlay.SleepTimer -> true
    is Overlay.Sheet -> dark
    else -> false
}

@Composable
private fun Scrim(state: MutableTransitionState<Boolean>, onDismiss: () -> Unit) {
    AnimatedVisibility(state, enter = fadeIn(tween(Motion.SHORT)), exit = fadeOut(tween(Motion.SHORT))) {
        // Tap outside closes; hidden from TalkBack (an unlabeled screen-sized "Button"), where
        // Back closes the layer instead.
        Box(
            Modifier.fillMaxSize().background(TuneColors.Scrim)
                .clearAndSetSemantics { }
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
        )
    }
}

/** Bottom sheet: xl top corners, drag handle, max 90% height, drag down / scrim tap to dismiss. */
@Composable
fun SheetLayer(
    state: MutableTransitionState<Boolean>,
    dark: Boolean,
    onDismiss: () -> Unit,
    /** Applied to the sheet card (the in-app back preview moves it). */
    modifier: Modifier = Modifier,
    darkColor: Color = PlayerColors.Surface,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Scrim(state, onDismiss)
        AnimatedVisibility(
            state,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it },
            exit = slideOutVertically(tween(250, easing = Motion.EmphasizedAccelerate)) { it },
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val maxH = maxHeight * 0.9f
                val density = LocalDensity.current
                val offset = remember { Animatable(0f) }
                val scope = rememberCoroutineScope()
                var heightPx by remember { mutableStateOf(1) }
                val dragState = rememberDraggableState { delta ->
                    scope.launch { offset.snapTo((offset.value + delta).coerceAtLeast(0f)) }
                }
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .then(modifier)
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxH)
                        .offset { IntOffset(0, offset.value.roundToInt()) }
                        .shadow(16.dp, TuneShapes.sheet)
                        .clip(TuneShapes.sheet)
                        .background(if (dark) darkColor else TuneColors.Surface)
                        // Swallow taps so they never reach the scrim, without the merged
                        // no-op "Button" semantics a clickable would add (review #2).
                        .pointerInput(Unit) { detectTapGestures { } }
                        .semantics { paneTitle = "Sheet" }
                        .draggable(
                            dragState, Orientation.Vertical,
                            onDragStopped = { velocity ->
                                if (offset.value > heightPx * 0.25f || velocity > with(density) { 1200.dp.toPx() }) onDismiss()
                                else offset.animateTo(0f, Motion.dragSettle())
                            },
                        )
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .onSizeChanged { heightPx = it.height.coerceAtLeast(1) },
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp, 4.dp).clip(TuneShapes.pill).background(if (dark) PlayerColors.TextDim else TuneColors.Taupe))
                    }
                    content()
                }
            }
        }
    }
}

/** Centred dialog card (confirm / name input), fade + scale 0.94 → 1. */
@Composable
fun DialogLayer(state: MutableTransitionState<Boolean>, spec: DialogSpec, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    var value by remember { mutableStateOf(spec.input?.initial.orEmpty()) }
    val cancel = {
        spec.onDismiss()
        onDismiss()
    }
    Box(Modifier.fillMaxSize()) {
        Scrim(state, cancel)
        AnimatedVisibility(
            state,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(Motion.SHORT)) + scaleIn(tween(Motion.SHORT), initialScale = 0.94f),
            exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.94f),
        ) {
            Column(
                Modifier
                    .windowInsetsPadding(WindowInsets.ime)
                    .then(modifier)
                    .padding(24.dp)
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .shadow(16.dp, TuneShapes.lg)
                    .clip(TuneShapes.lg)
                    .background(TuneColors.Surface)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .semantics { paneTitle = spec.title }
                    .padding(24.dp),
            ) {
                Text(spec.title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
                if (spec.message != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(spec.message, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                }
                val input = spec.input
                if (input != null) {
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it.take(input.maxLength) },
                        label = { Text(input.label) },
                        singleLine = input.singleLine,
                        shape = TuneShapes.md,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TuneColors.Navy, unfocusedBorderColor = TuneColors.Taupe,
                            focusedLabelColor = TuneColors.Navy, cursorColor = TuneColors.Navy,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (spec.dismissLabel != null) TuneTextButton(spec.dismissLabel, cancel)
                    Spacer(Modifier.size(8.dp))
                    val confirm = {
                        spec.onConfirm(value.trim())
                        onDismiss()
                    }
                    val enabled = input == null || value.isNotBlank()
                    if (spec.destructive) DangerButton(spec.confirmLabel, confirm, enabled = enabled)
                    else PrimaryButton(spec.confirmLabel, confirm, enabled = enabled)
                }
            }
        }
    }
}

/** Simple list row for sheets (icon optional). */
@Composable
fun SheetRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, dark: Boolean = false, leading: (@Composable () -> Unit)? = null, destructive: Boolean = false) {
    Row(
        modifier.fillMaxWidth().height(56.dp).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.size(16.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = when {
                destructive -> if (dark) PlayerColors.Danger else TuneColors.Danger
                dark -> PlayerColors.Text
                else -> TuneColors.Navy
            },
            textAlign = TextAlign.Start,
        )
    }
}
