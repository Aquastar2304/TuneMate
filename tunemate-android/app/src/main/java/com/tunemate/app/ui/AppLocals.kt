package com.tunemate.app.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tunemate.app.AppContainer
import com.tunemate.app.playback.PlayerConnection
import com.tunemate.app.ui.components.ToastController

/** Every singleton (Api, repositories, stores). */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer provided") }

/** Playback commands + state (LocalPlayer.current.playTracks(...), .state.collectAsState()). */
val LocalPlayer = staticCompositionLocalOf<PlayerConnection> { error("No PlayerConnection provided") }

/** In-app toasts: LocalToast.current.show("Added to playlist"). */
val LocalToast = staticCompositionLocalOf<ToastController> { error("No ToastController provided") }

/**
 * Bottom padding screens must add to their scrolling content so the last row clears the floating
 * nav bar, the mini player and the system navigation bar. Top padding = status bar.
 */
val LocalChromePadding = compositionLocalOf { PaddingValues(0.dp) }

/** Shared-element scopes for the mini → full player artwork morph (null outside the transition). */
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

const val SHARED_ARTWORK_KEY = "player-artwork"

/** Applies the player artwork shared element when both scopes are available. */
@Composable
fun Modifier.sharedArtwork(key: String = SHARED_ARTWORK_KEY): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalAnimatedVisibilityScope.current ?: return this
    return with(shared) {
        this@sharedArtwork.sharedElement(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
        )
    }
}
