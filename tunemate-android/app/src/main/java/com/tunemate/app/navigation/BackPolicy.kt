package com.tunemate.app.navigation

import com.tunemate.app.core.config.AppConfig

/** What one Back press does. Exactly one action per back event. */
sealed interface BackAction {
    /** The top overlay registered a guard (e.g. a sheet with unsaved input): run it. */
    data object RunOverlayGuard : BackAction
    data object CloseTopOverlay : BackAction
    data object RunGuard : BackAction
    data object Pop : BackAction
    /** Show "Press back again to exit" and remember the time. */
    data object ArmExit : BackAction
    /** activity.moveTaskToBack(true): the app goes to the background, music keeps playing. */
    data object MoveTaskToBack : BackAction
}

/** Everything the policy needs to decide. */
data class BackState(
    val overlayCount: Int,
    val hasGuard: Boolean,
    val stackSize: Int,
    /** When the exit hint was shown, or null (monotonic clock: SystemClock.uptimeMillis). */
    val exitArmedAt: Long?,
    /** The top overlay registered a guard. */
    val hasOverlayGuard: Boolean = false,
)

/**
 * The back rules (ARCHITECTURE.md §5.2), as a pure function:
 * 1. an overlay is open → run its guard if it registered one, else close only the top overlay
 *    (a dialog closed this way runs its onDismiss);
 * 2. the top screen registered a guard → run it;
 * 3. more than one screen → pop;
 * 4. at the root (Home, or a gate) → first press arms the exit hint;
 * 5. a second press within [windowMs] → move the task to the back.
 */
object BackPolicy {
    fun decide(state: BackState, nowMs: Long, windowMs: Long = AppConfig.EXIT_WINDOW_MS): BackAction = when {
        state.overlayCount > 0 && state.hasOverlayGuard -> BackAction.RunOverlayGuard
        state.overlayCount > 0 -> BackAction.CloseTopOverlay
        state.hasGuard -> BackAction.RunGuard
        state.stackSize > 1 -> BackAction.Pop
        state.exitArmedAt != null && nowMs - state.exitArmedAt in 0L until windowMs -> BackAction.MoveTaskToBack
        else -> BackAction.ArmExit
    }
}

/** What the root BackHandler must do after Navigator.back(). */
enum class BackOutcome {
    /** The navigator handled it (overlay closed, guard ran, screen popped). */
    Handled,
    /** Show the "Press back again to exit" toast. */
    ExitHint,
    /** Call activity.moveTaskToBack(true). */
    Exit,
}
