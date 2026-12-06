package com.tunemate.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.tunemate.app.navigation.BackAction
import com.tunemate.app.navigation.NavState
import com.tunemate.app.ui.theme.Motion
import kotlinx.coroutines.delay

/** What an in-app predictive back gesture is previewing (D4). */
sealed interface BackPreviewTarget {
    /** The top screen, about to be popped. */
    data class Screen(val entryId: Long) : BackPreviewTarget

    /** The top overlay (sheet, dialog or the full player), about to close. */
    data class Layer(val overlayId: Long) : BackPreviewTarget

    companion object {
        /**
         * The preview for what Back would do ([com.tunemate.app.navigation.Navigator.peekBack]):
         * only a real pop or a real overlay close is animated. A guard (it may ask "Discard?"),
         * the exit hint on Home and the exit itself get no preview, so nothing pretends to pop.
         */
        fun of(action: BackAction, nav: NavState): BackPreviewTarget? = when (action) {
            BackAction.Pop -> Screen(nav.top.id)
            BackAction.CloseTopOverlay -> nav.overlays.lastOrNull()?.let { Layer(it.id) }
            BackAction.RunOverlayGuard, BackAction.RunGuard, BackAction.ArmExit, BackAction.MoveTaskToBack -> null
        }
    }
}

/**
 * State of the in-app back preview. The ONE back handler (AppScaffold's PredictiveBackHandler)
 * drives it; screens, sheets and the full player only read it, in the graphics layer phase, so a
 * gesture never recomposes them. [com.tunemate.app.navigation.BackPolicy] stays the only place
 * that decides what Back does: this class only animates the decision.
 */
@Stable
class BackPreviewState {
    var target by mutableStateOf<BackPreviewTarget?>(null)
        private set

    /** Left-edge swipe (the layer shifts right) or right-edge swipe (it shifts left). */
    var fromLeft by mutableStateOf(true)
        private set

    private val progress = Animatable(0f)
    private var gesture = 0

    /** A gesture started: returns its token, used by the later calls. */
    suspend fun start(target: BackPreviewTarget?): Int {
        gesture++
        this.target = target
        progress.snapTo(0f)
        return gesture
    }

    /** The finger moved ([value] 0..1 from the system). */
    suspend fun update(token: Int, value: Float, leftEdge: Boolean) {
        if (token != gesture || target == null) return
        fromLeft = leftEdge
        progress.snapTo(value.coerceIn(0f, 1f))
    }

    /** The gesture was cancelled: the layer slides back into place. */
    suspend fun cancel(token: Int) {
        if (token != gesture) return
        progress.animateTo(0f, tween(Motion.SHORT))
        if (token == gesture) target = null
    }

    /**
     * Back committed. When the previewed layer is gone ([stillShown] false), it keeps its
     * transform while its own exit animation plays, then the state resets. When it is still
     * there (the stack changed under the gesture and Back did something else), it springs back.
     */
    suspend fun finish(token: Int, stillShown: Boolean) {
        if (token != gesture) return
        if (stillShown) {
            cancel(token)
            return
        }
        delay(EXIT_HOLD_MS)
        if (token != gesture) return
        target = null
        progress.snapTo(0f)
    }

    /** Whether [target] is still on screen in [nav] (the commit did not remove it). */
    fun stillShown(nav: NavState): Boolean = when (val t = target) {
        null -> false
        is BackPreviewTarget.Screen -> nav.entries.any { it.id == t.entryId }
        is BackPreviewTarget.Layer -> nav.overlays.any { it.id == t.overlayId }
    }

    /** Progress for one screen entry (0 when it is not the previewed one). Read it in a layer block. */
    fun screenProgress(entryId: Long): Float =
        if ((target as? BackPreviewTarget.Screen)?.entryId == entryId) progress.value else 0f

    /** Progress for one overlay (0 when it is not the previewed one). Read it in a layer block. */
    fun layerProgress(overlayId: Long?): Float =
        if (overlayId != null && (target as? BackPreviewTarget.Layer)?.overlayId == overlayId) progress.value else 0f

    private companion object {
        /** Longer than the slowest exit animation (full player 350 ms). */
        const val EXIT_HOLD_MS = 450L
    }
}

/** The app's back preview (AppScaffold provides it). */
val LocalBackPreview = staticCompositionLocalOf { BackPreviewState() }

/** Top screen during a back gesture: shrinks toward 90 %, shifts with the finger, rounds its corners. */
fun Modifier.backPreviewScreen(preview: BackPreviewState, entryId: Long): Modifier = graphicsLayer {
    val p = preview.screenProgress(entryId)
    if (p > 0f) {
        val scale = 1f - 0.1f * p
        scaleX = scale
        scaleY = scale
        translationX = (if (preview.fromLeft) 1f else -1f) * p * (size.width / 20f - 8.dp.toPx()).coerceAtLeast(0f)
        shape = RoundedCornerShape((28 * p).dp)
        clip = true
    }
}

/** Bottom sheet during a back gesture: follows the swipe down a little and narrows from the bottom. */
fun Modifier.backPreviewSheet(preview: BackPreviewState, overlayId: Long): Modifier = graphicsLayer {
    val p = preview.layerProgress(overlayId)
    if (p > 0f) {
        transformOrigin = TransformOrigin(0.5f, 1f)
        val scale = 1f - 0.05f * p
        scaleX = scale
        scaleY = scale
        translationY = p * size.height * 0.12f
    }
}

/** Centred dialog during a back gesture: shrinks and fades slightly. */
fun Modifier.backPreviewDialog(preview: BackPreviewState, overlayId: Long): Modifier = graphicsLayer {
    val p = preview.layerProgress(overlayId)
    if (p > 0f) {
        val scale = 1f - 0.08f * p
        scaleX = scale
        scaleY = scale
        alpha = 1f - 0.3f * p
    }
}

/** Full player during a back gesture: drops down with the finger, shrinks a little, rounds its top. */
fun Modifier.backPreviewPlayer(preview: BackPreviewState, overlayId: Long?): Modifier = graphicsLayer {
    val p = preview.layerProgress(overlayId)
    if (p > 0f) {
        transformOrigin = TransformOrigin(0.5f, 1f)
        val scale = 1f - 0.06f * p
        scaleX = scale
        scaleY = scale
        translationY = p * size.height * 0.1f
        shape = RoundedCornerShape((32 * p).dp)
        clip = true
    }
}
