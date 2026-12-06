package com.tunemate.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/** The app's Navigator. Screens navigate with LocalNavigator.current.navigate(route). */
val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No Navigator provided") }

/** Id of the back-stack entry the current screen belongs to (provided by AppScaffold). */
val LocalEntryId = compositionLocalOf { 0L }

/**
 * A ViewModelStoreOwner that lives exactly as long as the current back-stack entry (provided by
 * AppScaffold; cleared when the entry leaves the stack). Null outside a screen. Use it for state
 * that belongs to one entry (two Genre screens on the stack); the default LocalViewModelStoreOwner
 * stays the activity, for state shared across entries (Record, per-account caches).
 */
val LocalEntryViewModelStoreOwner = compositionLocalOf<androidx.lifecycle.ViewModelStoreOwner?> { null }

/**
 * Id of the overlay the current content is drawn in (provided by OverlayHost for sheets and
 * dialogs, and by AppScaffold for the full player); null inside a screen.
 */
val LocalOverlayId = compositionLocalOf<Long?> { null }

/**
 * Lets a screen take over Back while [enabled] (Record: stop and keep; Onboarding: previous step;
 * Hobby review: "Discard your changes?"). This is NOT a BackHandler: the single root BackHandler
 * asks the Navigator, which runs the top screen's guard. Overlays still close first.
 *
 * Used inside an overlay (a sheet's content, the full player), the guard belongs to that overlay:
 * while it is the top overlay, Back runs [onBack] instead of closing it.
 */
@Composable
fun BackGuard(enabled: Boolean, onBack: () -> Unit) {
    val navigator = LocalNavigator.current
    val entryId = LocalEntryId.current
    val overlayId = LocalOverlayId.current
    val latest = rememberUpdatedState(onBack)
    val id = remember { "guard-" + System.identityHashCode(Any()) + "-" + System.nanoTime() }
    DisposableEffect(enabled, entryId, overlayId) {
        if (enabled) {
            if (overlayId != null) navigator.registerOverlayGuard(id, overlayId) { latest.value() }
            else navigator.registerGuard(id, entryId) { latest.value() }
        }
        onDispose { navigator.unregisterGuard(id) }
    }
}
