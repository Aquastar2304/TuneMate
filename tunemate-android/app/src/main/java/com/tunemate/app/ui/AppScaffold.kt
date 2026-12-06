package com.tunemate.app.ui

import android.app.Activity
import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tunemate.app.ui.player.rememberAnimationsEnabled
import com.tunemate.app.ui.screens.auth.TuneLogo
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.tunemate.app.AppContainer
import com.tunemate.app.R
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.net.ServerWake
import com.tunemate.app.navigation.BackOutcome
import com.tunemate.app.navigation.Entry
import com.tunemate.app.navigation.LocalEntryId
import com.tunemate.app.navigation.LocalEntryViewModelStoreOwner
import com.tunemate.app.navigation.Route
import com.tunemate.app.record.RecordingStatus
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.LocalOverlayId
import com.tunemate.app.navigation.NavDirection
import com.tunemate.app.navigation.Navigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.isGate
import com.tunemate.app.ui.components.Banner
import com.tunemate.app.ui.components.MiniPlayer
import com.tunemate.app.ui.components.OverlayHost
import com.tunemate.app.ui.components.PillNavBar
import com.tunemate.app.ui.components.ToastController
import com.tunemate.app.ui.components.ToastHost
import com.tunemate.app.ui.player.FullPlayer
import com.tunemate.app.ui.screens.system.ServerDownScreen
import com.tunemate.app.ui.screens.system.WakingScreen
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.PlayerTheme
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The app root: current stack entry with direction-aware transitions and a SaveableStateHolder per
 * entry id (scroll positions survive going back), mini player + pill nav bar, overlays, toasts,
 * the full player (shared-element artwork morph), waking/down states, and the ONLY back handler in
 * the app (a PredictiveBackHandler), which asks the Navigator and performs the one resulting action.
 */
@Composable
fun AppScaffold(container: AppContainer, navigator: Navigator, onExit: () -> Unit) {
    val nav by navigator.state.collectAsState()
    // Only "is there a queue" at the root: the full player state changes 4 times a second while
    // playing, and collecting it here would recompose the whole app at that rate.
    val hasQueue by container.player.hasQueue.collectAsState()
    val wake by container.serverWake.state.collectAsState()
    val session by container.session.state.collectAsState()
    val toast = remember { ToastController() }
    val backPreview = remember { BackPreviewState() }
    val holder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val pressBackAgain = androidx.compose.ui.res.stringResource(R.string.press_back_again)

    val gate = nav.root.isGate
    val fullOpen = nav.fullPlayerOpen
    val signedIn = session is SessionState.SignedIn
    val online by container.network.online.collectAsState()
    val downloadItems by container.downloads.items.collectAsState()
    val hasDownloads = downloadItems.isNotEmpty()

    // F-098: keep the bell fresh while signed in and the app is visible (every 60 s, also after
    // signing in mid-session), and shortly after moving to another screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(signedIn, lifecycleOwner) {
        if (!signedIn) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            container.notifications.startPolling()
            try {
                awaitCancellation()
            } finally {
                container.notifications.stopPolling()
            }
        }
    }
    LaunchedEffect(signedIn, gate, nav.top.id) {
        if (!signedIn || gate) return@LaunchedEffect
        delay(2_000)
        container.notifications.refresh()
    }
    // Recomposes only when the keyboard appears or goes away, not on every animation frame.
    val ime = WindowInsets.ime
    val imeVisible by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    val showNav = !gate && !fullOpen && !imeVisible
    // Signed out, a shared-link play (F-065) still gets the mini player on the Shared screen.
    val onShared = nav.top.route is Route.Shared
    val showMini = (!gate || onShared) && hasQueue && !fullOpen && !imeVisible
    val navInset = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    val chromeBottom = navInset +
        (if (showNav) Spacing.navBarHeight + Spacing.navBarBottomMargin else 0.dp) +
        (if (showMini) Spacing.miniPlayerHeight + Spacing.miniPlayerGap else 0.dp)
    val chromePadding = PaddingValues(bottom = chromeBottom + 8.dp)

    // Forget saved UI state (and per-entry ViewModels) of entries that left the stack.
    val known = remember { mutableSetOf<Long>() }
    val entryStores = remember { mutableMapOf<Long, ViewModelStore>() }
    LaunchedEffect(nav.entries) {
        val ids = nav.entries.map { it.id }.toSet()
        (known - ids).forEach { holder.removeState(it) }
        (entryStores.keys - ids).forEach { entryStores.remove(it)?.clear() }
        known.clear()
        known.addAll(ids)
    }

    // A signed-out shared-link play stops when the user leaves the Shared screen (to Auth, or
    // back), so it never keeps playing on Auth or shows up in the next account's player (QA screens D2).
    LaunchedEffect(signedIn, onShared, hasQueue) {
        if (!signedIn && !onShared && hasQueue && session is SessionState.SignedOut) container.player.clear()
    }

    // Offline / waking / down banner: pushes the screen down instead of covering its top (QA playback D1).
    val onDownloads = nav.top.route == Route.Downloads
    val bannerShown = signedIn && !fullOpen && !gate && (
        (!online && !onDownloads) || wake == ServerWake.State.Waking || wake == ServerWake.State.Down
        )
    var bannerHeightPx by remember { mutableIntStateOf(0) }
    val bannerHeight = if (bannerShown) with(density) { bannerHeightPx.toDp() } else 0.dp

    // Light status-bar icons over the dark full player, the navy Recap page and any navy band a
    // screen reports (LightStatusBarIcons), dark elsewhere.
    val view = LocalView.current
    val darkTop = fullOpen || nav.top.route is Route.Recap || nav.top.id in SystemBars.lightIconEntries
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !darkTop
            isAppearanceLightNavigationBars = !fullOpen
        }
    }

    CompositionLocalProvider(
        LocalNavigator provides navigator,
        LocalAppContainer provides container,
        LocalPlayer provides container.player,
        LocalToast provides toast,
        LocalBackPreview provides backPreview,
    ) {
        SharedTransitionLayout(Modifier.fillMaxSize().background(TuneColors.Paper)) {
            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                Box(Modifier.fillMaxSize()) {
                    val direction = nav.direction
                    // While a banner shows, the screen starts below it and its own status-bar
                    // padding is consumed (the banner already covers the status bar).
                    val contentModifier = if (bannerShown && bannerHeight > 0.dp) {
                        Modifier.padding(top = bannerHeight).consumeWindowInsets(WindowInsets.statusBars)
                    } else {
                        Modifier
                    }
                    // TalkBack must not reach the screen behind an open player, sheet or dialog
                    // (review-security-ux #1): its semantics are cleared while any overlay shows.
                    val underOverlay = nav.overlays.isNotEmpty()
                    AnimatedContent(
                        targetState = nav.top,
                        modifier = contentModifier.hiddenFromAccessibility(underOverlay),
                        contentKey = { it.id },
                        transitionSpec = { screenTransition(direction) },
                        label = "screens",
                    ) { entry: Entry ->
                        val entryOwner = remember(entry.id) {
                            val store = entryStores.getOrPut(entry.id) { ViewModelStore() }
                            object : ViewModelStoreOwner {
                                override val viewModelStore: ViewModelStore get() = store
                            }
                        }
                        CompositionLocalProvider(
                            LocalEntryId provides entry.id,
                            LocalEntryViewModelStoreOwner provides entryOwner,
                            LocalChromePadding provides chromePadding,
                            LocalAnimatedVisibilityScope provides null,
                        ) {
                            // The top screen follows a back gesture (in-app predictive back, D4).
                            Box(Modifier.fillMaxSize().backPreviewScreen(backPreview, entry.id)) {
                                holder.SaveableStateProvider(entry.id) { ScreenContent(entry.route) }
                            }
                        }
                    }

                    // Paper scrim under the status bar on paper-topped screens (QA screens D4/D5).
                    if (!gate && !fullOpen && !bannerShown && !darkTop && SystemBars.paperTop(nav.top.route)) {
                        Box(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                                .windowInsetsTopHeight(WindowInsets.statusBars)
                                .background(SystemBars.scrimColor(nav.top.route).copy(alpha = 0.96f)),
                        )
                    }

                    // Offline / waking / down banner for signed-in users (Home keeps working from
                    // cache, downloads always play). Downloads shows its own offline banner.
                    if (bannerShown) {
                        val openDownloads = { navigator.navigate(Route.Downloads) }
                        Column(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                                .onSizeChanged { bannerHeightPx = it.height },
                        ) {
                            Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
                            when {
                                !online -> if (!onDownloads) {
                                    Banner("You're offline. Downloaded songs still play.", actionLabel = "Downloads", onAction = openDownloads)
                                }
                                wake == ServerWake.State.Waking -> Banner("Waking up the server… this can take up to a minute", color = TuneColors.Ocean)
                                wake == ServerWake.State.Down -> Column {
                                    Banner("The server is not answering", actionLabel = "Try again", onAction = { scope.launch { container.serverWake.retry() } })
                                    if (hasDownloads && !onDownloads) {
                                        Banner("Your downloads still play.", actionLabel = "Play your downloads", onAction = openDownloads)
                                    }
                                }
                            }
                        }
                    }

                    // Paper fade behind the bottom chrome: rows never show beside the pill or under
                    // the 3-button navigation icons (QA nav D3, screens D6, perf D3).
                    if (!gate && !fullOpen) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .height(chromeBottom + 20.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to TuneColors.Paper.copy(alpha = 0f),
                                        0.45f to TuneColors.Paper.copy(alpha = 0.9f),
                                        1f to TuneColors.Paper,
                                    ),
                                ),
                        )
                    }

                    // Bottom chrome: mini player above the floating nav bar.
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                            .hiddenFromAccessibility(underOverlay),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedVisibility(
                            visible = showMini,
                            enter = slideInVertically(tween(Motion.MEDIUM)) { it } + fadeIn(tween(Motion.SHORT)),
                            exit = slideOutVertically(tween(Motion.SHORT)) { it } + fadeOut(tween(Motion.SHORT)),
                        ) {
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                Column {
                                    // The position ticks (4x/s) only redraw the progress line: the row
                                    // gets the state without the position and recomposes on real changes.
                                    val rawPlayer = container.player.state.collectAsState()
                                    val playerState by remember(rawPlayer) {
                                        derivedStateOf(structuralEqualityPolicy()) { rawPlayer.value.copy(positionMs = 0L) }
                                    }
                                    MiniPlayer(
                                        state = playerState,
                                        progress = { rawPlayer.value.progress },
                                        onExpand = { navigator.openOverlay(Overlay.FullPlayer) },
                                        onToggle = container.player::toggle,
                                        onNext = container.player::next,
                                        onPrevious = container.player::previous,
                                    )
                                    Spacer(Modifier.height(Spacing.miniPlayerGap))
                                }
                            }
                        }
                        AnimatedVisibility(
                            visible = showNav,
                            enter = slideInVertically(tween(Motion.MEDIUM)) { it } + fadeIn(tween(Motion.SHORT)),
                            exit = slideOutVertically(tween(Motion.SHORT)) { it } + fadeOut(tween(Motion.SHORT)),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                val recordingLive by RecordingStatus.live.collectAsState()
                                PillNavBar(current = nav.currentTab, onSelect = navigator::selectTab, recording = recordingLive)
                                Spacer(Modifier.height(Spacing.navBarBottomMargin))
                            }
                        }
                    }

                    // Full player (dark), morphing from the mini player's artwork.
                    AnimatedVisibility(
                        visible = fullOpen,
                        enter = slideInVertically(tween(Motion.LONG, easing = Motion.EmphasizedDecelerate)) { it / 3 } + fadeIn(tween(Motion.MEDIUM)),
                        exit = slideOutVertically(tween(350, easing = Motion.EmphasizedAccelerate)) { it / 3 } + fadeOut(tween(Motion.MEDIUM)),
                    ) {
                        val playerOverlayId = nav.overlays.lastOrNull { it.overlay == Overlay.FullPlayer }?.id
                        // A sheet or dialog above the player hides the player from TalkBack too.
                        val coveredPlayer = nav.overlays.lastOrNull()?.overlay.let { it != null && it != Overlay.FullPlayer }
                        CompositionLocalProvider(
                            LocalAnimatedVisibilityScope provides this,
                            LocalOverlayId provides playerOverlayId,
                        ) {
                            Box(Modifier.hiddenFromAccessibility(coveredPlayer).backPreviewPlayer(backPreview, playerOverlayId)) {
                                FullPlayer(onCollapse = { navigator.closeOverlay(Overlay.FullPlayer) })
                            }
                        }
                    }

                    // Sheets and dialogs (in-window).
                    OverlayHost(nav.overlays, navigator) { overlay, dismiss ->
                        if (overlay == Overlay.Queue || overlay == Overlay.SleepTimer || (overlay is Overlay.Sheet && overlay.dark)) {
                            PlayerTheme { OverlayContent(overlay, dismiss) }
                        } else {
                            OverlayContent(overlay, dismiss)
                        }
                    }

                    ToastHost(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = chromeBottom + 8.dp))

                    // Signed out (or nothing cached): full-screen waking / down states.
                    if (session is SessionState.SignedOut) {
                        when (wake) {
                            ServerWake.State.Waking -> WakingScreen()
                            ServerWake.State.Down -> ServerDownScreen(onRetry = { scope.launch { container.serverWake.retry() } })
                            else -> Unit
                        }
                    }

                    LaunchIntro()
                }
            }
        }
    }

    // The ONE back handler (in-app predictive back, D4). Exactly one action per back event, decided
    // by BackPolicy when the gesture commits. While the finger moves, the layer that Back would
    // remove (top screen, sheet, dialog or full player) follows it; a cancelled gesture puts it
    // back. Guards, the exit hint and the exit get no preview. 3-button Back and key presses
    // arrive as a gesture with no progress and commit at once. Monotonic clock for the 2 s exit
    // window (a wall-clock change cannot shorten or stretch it).
    PredictiveBackHandler(enabled = true) { events ->
        val token = backPreview.start(BackPreviewTarget.of(navigator.peekBack(SystemClock.uptimeMillis()), navigator.current))
        try {
            events.collect { e -> backPreview.update(token, e.progress, e.swipeEdge == BackEventCompat.EDGE_LEFT) }
        } catch (e: CancellationException) {
            scope.launch { backPreview.cancel(token) }
            throw e
        }
        val outcome = navigator.back(SystemClock.uptimeMillis())
        val stillShown = backPreview.stillShown(navigator.current)
        scope.launch { backPreview.finish(token, stillShown) }
        when (outcome) {
            BackOutcome.Handled -> Unit
            BackOutcome.ExitHint -> toast.show(pressBackAgain, durationMs = 2_000)
            BackOutcome.Exit -> {
                toast.dismiss()
                onExit()
            }
        }
    }
}

/** Clears this subtree's semantics while [hidden] (content covered by an overlay). */
private fun Modifier.hiddenFromAccessibility(hidden: Boolean): Modifier =
    if (hidden) this.clearAndSetSemantics { } else this

/** Shown once per process (F-112), so a rotation or a return from the background never repeats it. */
private var launchIntroShown = false

/**
 * The launch intro after the system splash (F-112): the live TuneMate mark on paper for about
 * 900 ms, then it scales up and fades out. Skipped when the system "Remove animations" setting
 * is on. It draws above everything but takes no input, so the app is usable underneath at once.
 */
@Composable
private fun LaunchIntro() {
    val animations = rememberAnimationsEnabled()
    var visible by remember { mutableStateOf(!launchIntroShown && animations) }
    if (!visible) return
    val alpha = remember { Animatable(1f) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launchIntroShown = true
        delay(650)
        launch { scale.animateTo(1.25f, tween(Motion.MEDIUM, easing = Motion.EmphasizedAccelerate)) }
        alpha.animateTo(0f, tween(Motion.MEDIUM))
        visible = false
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(TuneColors.Paper),
        contentAlignment = Alignment.Center,
    ) {
        TuneLogo(
            size = Spacing.launchLogo,
            live = true,
            modifier = Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        )
    }
}

private fun screenTransition(direction: NavDirection): ContentTransform {
    val enter = tween<androidx.compose.ui.unit.IntOffset>(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)
    val exit = tween<androidx.compose.ui.unit.IntOffset>(Motion.MEDIUM, easing = Motion.EmphasizedAccelerate)
    return when (direction) {
        NavDirection.Forward ->
            (slideInHorizontally(enter) { it / 6 } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                (slideOutHorizontally(exit) { -it / 12 } + fadeOut(tween(Motion.MEDIUM)))
        NavDirection.Back ->
            (slideInHorizontally(enter) { -it / 12 } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                (slideOutHorizontally(exit) { it / 6 } + fadeOut(tween(Motion.MEDIUM)))
        NavDirection.Tab, NavDirection.Replace ->
            fadeIn(tween(Motion.SHORT)) togetherWith fadeOut(tween(Motion.SHORT))
    }
}
