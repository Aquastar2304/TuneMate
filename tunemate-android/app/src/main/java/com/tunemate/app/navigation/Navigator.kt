package com.tunemate.app.navigation

import com.tunemate.app.core.net.TuneJson
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** How the last change moved, for direction-aware transitions. */
enum class NavDirection { Forward, Back, Tab, Replace }

/** Snapshot of navigation. [entries] always has at least one entry (the root). */
data class NavState(
    val entries: List<Entry>,
    val overlays: List<OverlayEntry> = emptyList(),
    val direction: NavDirection = NavDirection.Replace,
    val exitArmedAt: Long? = null,
) {
    val top: Entry get() = entries.last()
    val root: Route get() = entries.first().route
    val topOverlay: Overlay? get() = overlays.lastOrNull()?.overlay
    val fullPlayerOpen: Boolean get() = overlays.any { it.overlay == Overlay.FullPlayer }

    /** The highlighted bottom tab, or null on gates. */
    val currentTab: Tab?
        get() = when {
            root.isGate -> null
            entries.size == 1 -> Tab.Home
            else -> Tab.ofRoot(entries[1].route) ?: Tab.Home
        }
}

/** Gates decided by the session (signed out, onboarding not finished, ready). */
enum class Gate { SignedOut, Onboarding, Ready }

/**
 * The single source of truth for navigation: (a) the screen back stack, (b) the overlay stack,
 * (c) back guards registered by screens (never their own BackHandler). Pure Kotlin, unit tested.
 */
class Navigator(initial: List<Route> = listOf(Route.Home)) {

    private var nextId = 1L
    private val _state = MutableStateFlow(NavState(entries = initial.ifEmpty { listOf(Route.Home) }.map { newEntry(it) }))
    val state: StateFlow<NavState> = _state.asStateFlow()

    private val _reselect = MutableSharedFlow<Tab>(extraBufferCapacity = 4)

    /** Emits when the current tab is tapped again at its root ("scroll to top"). */
    val reselect: SharedFlow<Tab> = _reselect.asSharedFlow()

    private val _pendingAutoplay = MutableStateFlow<Long?>(null)

    /** Hobby playlist id waiting to autoplay ("Play now" from a reminder). */
    val pendingAutoplay: StateFlow<Long?> = _pendingAutoplay.asStateFlow()

    /** Deep-link routes waiting behind the Auth/Onboarding gate. */
    private var pendingAfterGate: List<Route> = emptyList()

    /**
     * The account whose screen [pendingAfterGate] holds (null: a deep link, fine for anyone). A
     * different account signing in does not inherit the previous user's screen.
     */
    private var pendingOwner: Long? = null

    /** A guard belongs to a screen entry, or (when [overlayId] is set) to one overlay. */
    private data class Guard(val id: String, val entryId: Long, val overlayId: Long?, val onBack: () -> Unit)

    private val guards = mutableListOf<Guard>()

    val current: NavState get() = _state.value

    // ------------------------------------------------------------------ stack

    /** Opens [route] on top, unless it is already the top screen (no duplicates). */
    fun navigate(route: Route) {
        _state.update { s ->
            if (s.top.route == route) s
            else s.copy(entries = s.entries + newEntry(route), overlays = emptyList(), direction = NavDirection.Forward, exitArmedAt = null)
        }
    }

    /** Alias of [navigate]. */
    fun push(route: Route) = navigate(route)

    /**
     * Opens [route] from a notification or deep link while the app runs: nothing if it is already
     * on top; otherwise the stack becomes [root, route] and overlays close.
     */
    fun navigateSingleTop(route: Route) {
        if (current.root.isGate) {
            if (route is Route.Shared && current.root == Route.Auth) {
                _state.update { s ->
                    if (s.top.route == route) s
                    else s.copy(entries = listOf(s.entries.first(), newEntry(route)), overlays = emptyList(), direction = NavDirection.Forward)
                }
            } else if (route != Route.Home) {
                // A Home link adds nothing to wait for, so it keeps a destination already waiting.
                pendingAfterGate = listOf(route)
                pendingOwner = null
            }
            return
        }
        _state.update { s ->
            when {
                s.top.route == route && s.overlays.isEmpty() -> s
                s.top.route == route -> s.copy(overlays = emptyList())
                route == Route.Home -> s.copy(entries = listOf(s.entries.first()), overlays = emptyList(), direction = NavDirection.Back, exitArmedAt = null)
                else -> s.copy(
                    entries = listOf(s.entries.first(), newEntry(route)),
                    overlays = emptyList(),
                    direction = NavDirection.Forward,
                    exitArmedAt = null,
                )
            }
        }
    }

    /**
     * "Play now" from a reminder while the app runs (RM-05): keeps the user's place. Already on
     * top: only overlays close. Deeper in the stack: pops back to that entry (no duplicate).
     * Otherwise it is pushed on top of the current stack. Behind a gate it waits like any link.
     */
    fun pushOrReturnTo(route: Route) {
        if (current.root.isGate) {
            navigateSingleTop(route)
            return
        }
        _state.update { s ->
            val idx = s.entries.indexOfLast { it.route == route }
            when {
                idx == s.entries.lastIndex -> if (s.overlays.isEmpty()) s else s.copy(overlays = emptyList())
                idx >= 0 -> s.copy(entries = s.entries.take(idx + 1), overlays = emptyList(), direction = NavDirection.Back, exitArmedAt = null)
                else -> s.copy(entries = s.entries + newEntry(route), overlays = emptyList(), direction = NavDirection.Forward, exitArmedAt = null)
            }
        }
    }

    /** Replaces the top screen (e.g. Search query typing: no new entries). Keeps the entry id. */
    fun replaceTop(route: Route) {
        _state.update { s ->
            if (s.top.route == route) s
            else s.copy(entries = s.entries.dropLast(1) + s.top.copy(route = route), direction = NavDirection.Replace)
        }
    }

    /** Replaces the top screen with a new entry (fresh state). */
    fun replace(route: Route) {
        _state.update { s ->
            if (s.entries.size == 1) s.copy(entries = listOf(newEntry(route)), overlays = emptyList(), direction = NavDirection.Replace)
            else s.copy(entries = s.entries.dropLast(1) + newEntry(route), overlays = emptyList(), direction = NavDirection.Replace)
        }
    }

    /** Pops one screen (never the root). Returns false at the root. */
    fun pop(): Boolean {
        var popped = false
        _state.update { s ->
            if (s.entries.size <= 1) s
            else {
                popped = true
                s.copy(entries = s.entries.dropLast(1), direction = NavDirection.Back, exitArmedAt = null)
            }
        }
        return popped
    }

    /** Replaces the whole stack (gates, sign-out). */
    fun resetTo(routes: List<Route>) {
        val list = routes.ifEmpty { listOf(Route.Home) }
        _state.value = NavState(entries = list.map { newEntry(it) }, direction = NavDirection.Replace)
        guards.clear()
    }

    // ------------------------------------------------------------------ tabs

    /**
     * Home → [Home]; another tab → [Home, Tab]; tapping the current tab pops back to its root,
     * or (already at the root) emits [reselect] so the screen scrolls to the top. Overlays close.
     */
    fun selectTab(tab: Tab) {
        val s = current
        if (s.root.isGate) return
        val home = s.entries.first()
        if (tab == Tab.Home) {
            if (s.entries.size == 1) {
                if (s.overlays.isEmpty()) _reselect.tryEmit(tab) else _state.value = s.copy(overlays = emptyList())
            } else {
                _state.value = s.copy(entries = listOf(home), overlays = emptyList(), direction = NavDirection.Tab, exitArmedAt = null)
            }
            return
        }
        val second = s.entries.getOrNull(1)
        if (second != null && tab.isRoot(second.route)) {
            if (s.entries.size > 2) {
                _state.value = s.copy(entries = s.entries.take(2), overlays = emptyList(), direction = NavDirection.Back, exitArmedAt = null)
            } else if (s.overlays.isNotEmpty()) {
                _state.value = s.copy(overlays = emptyList())
            } else {
                _reselect.tryEmit(tab)
            }
            return
        }
        _state.value = s.copy(entries = listOf(home, newEntry(tab.root)), overlays = emptyList(), direction = NavDirection.Tab, exitArmedAt = null)
    }

    // ------------------------------------------------------------------ overlays

    fun openOverlay(overlay: Overlay): Long {
        val entry = OverlayEntry(nextId++, overlay)
        _state.update { s ->
            if (s.topOverlay == overlay) s else s.copy(overlays = s.overlays + entry, exitArmedAt = null)
        }
        return entry.id
    }

    /** Closes the overlay with [id] (and nothing else). */
    fun closeOverlay(id: Long) {
        _state.update { s -> s.copy(overlays = s.overlays.filterNot { it.id == id }) }
    }

    /** Closes the given overlay instance (first match from the top). */
    fun closeOverlay(overlay: Overlay) {
        _state.update { s ->
            val idx = s.overlays.indexOfLast { it.overlay == overlay }
            if (idx < 0) s else s.copy(overlays = s.overlays.toMutableList().apply { removeAt(idx) })
        }
    }

    fun closeTopOverlay(): Boolean {
        var closed = false
        _state.update { s ->
            if (s.overlays.isEmpty()) s else {
                closed = true
                s.copy(overlays = s.overlays.dropLast(1))
            }
        }
        return closed
    }

    fun closeAllOverlays() {
        _state.update { it.copy(overlays = emptyList()) }
    }

    fun showDialog(spec: DialogSpec): Long = openOverlay(Overlay.Dialog(spec))

    /**
     * Shows the full player: opens it, or, when it is already open under other overlays (queue,
     * sheets), closes those so the player is on top again. Never stacks a second player.
     */
    fun showFullPlayer() {
        _state.update { s ->
            val idx = s.overlays.indexOfLast { it.overlay == Overlay.FullPlayer }
            when {
                idx < 0 -> s.copy(overlays = s.overlays + OverlayEntry(nextId++, Overlay.FullPlayer), exitArmedAt = null)
                idx == s.overlays.lastIndex -> s
                else -> s.copy(overlays = s.overlays.take(idx + 1), exitArmedAt = null)
            }
        }
    }

    // ------------------------------------------------------------------ links

    /**
     * A notification or deep link while the app runs (onNewIntent). A link with a route goes there
     * single-top; a player-only link (tunemate://player) keeps the stack and only shows the player.
     * A reminder's "Play now" (a trusted autoplay link) keeps the user's place instead: the
     * playlist goes on top of the current stack ([pushOrReturnTo]). Behind a gate the route waits
     * (see [navigateSingleTop]) and no overlay opens over Auth or Onboarding; a "Play now" request
     * is kept for when the playlist screen opens.
     */
    fun openLink(link: DeepLink) {
        link.route?.let { route ->
            if (link.autoplayPlaylistId != null) pushOrReturnTo(route) else navigateSingleTop(route)
        }
        applyLinkExtras(link)
    }

    /** "Play now" and "open the player" parts of [link] (also used for the cold-start link). */
    fun applyLinkExtras(link: DeepLink?) {
        link ?: return
        link.autoplayPlaylistId?.let(::requestAutoplay)
        if (link.openPlayer && !current.root.isGate) showFullPlayer()
    }

    // ------------------------------------------------------------------ guards

    /**
     * A screen asks to handle Back itself while [onBack] is registered (e.g. Record: stop and keep
     * the take; Onboarding: previous step). Only guards of the top entry are considered.
     */
    fun registerGuard(id: String, entryId: Long, onBack: () -> Unit) {
        guards.removeAll { it.id == id }
        guards += Guard(id, entryId, null, onBack)
    }

    /**
     * A guard inside an overlay (sheet, dialog, full player): while that overlay is on top, Back
     * runs [onBack] instead of closing it (e.g. "Discard changes?" in a sheet with a form).
     */
    fun registerOverlayGuard(id: String, overlayId: Long, onBack: () -> Unit) {
        guards.removeAll { it.id == id }
        guards += Guard(id, 0L, overlayId, onBack)
    }

    fun unregisterGuard(id: String) {
        guards.removeAll { it.id == id }
    }

    private fun topGuard(s: NavState): Guard? = guards.lastOrNull { it.overlayId == null && it.entryId == s.top.id }

    private fun topOverlayGuard(s: NavState): Guard? {
        val top = s.overlays.lastOrNull() ?: return null
        return guards.lastOrNull { it.overlayId == top.id }
    }

    // ------------------------------------------------------------------ back

    /**
     * What [back] would do now, without doing it. The predictive-back preview asks this when a
     * gesture starts, so it only animates a real pop or a real overlay close (never a guard, the
     * exit hint or the exit itself). [back] still decides again when the gesture commits.
     */
    fun peekBack(nowMs: Long): BackAction = BackPolicy.decide(backState(current), nowMs)

    private fun backState(s: NavState): BackState =
        BackState(s.overlays.size, topGuard(s) != null, s.entries.size, s.exitArmedAt, hasOverlayGuard = topOverlayGuard(s) != null)

    /** Applies [BackPolicy] and performs exactly one action. */
    fun back(nowMs: Long): BackOutcome {
        val s = current
        val guard = topGuard(s)
        val overlayGuard = topOverlayGuard(s)
        return when (BackPolicy.decide(backState(s), nowMs)) {
            BackAction.RunOverlayGuard -> {
                overlayGuard?.onBack?.invoke(); BackOutcome.Handled
            }
            BackAction.CloseTopOverlay -> {
                // Back on a dialog is a cancel: run its onDismiss like the scrim and Cancel do.
                (s.topOverlay as? Overlay.Dialog)?.spec?.onDismiss?.invoke()
                closeTopOverlay(); BackOutcome.Handled
            }
            BackAction.RunGuard -> {
                guard?.onBack?.invoke(); BackOutcome.Handled
            }
            BackAction.Pop -> {
                pop(); BackOutcome.Handled
            }
            BackAction.ArmExit -> {
                _state.update { it.copy(exitArmedAt = nowMs) }
                BackOutcome.ExitHint
            }
            BackAction.MoveTaskToBack -> {
                _state.update { it.copy(exitArmedAt = null) }
                BackOutcome.Exit
            }
        }
    }

    // ------------------------------------------------------------------ gates and autoplay

    /**
     * Applies the session gate: signed out → [Auth] (a Shared deep link may sit above it);
     * onboarding unfinished → [Onboarding]; ready → leaves a gate for [Home] plus any deep link that
     * arrived while gated. Ready on a non-gate stack changes nothing.
     *
     * [userId] is the account concerned: for SignedOut the account that was signed in (its screen
     * is kept to come back to), for Onboarding/Ready the signed-in account. A kept screen is only
     * restored for the same account. [keepDestination] = false (the user signed out on purpose)
     * drops the current screen instead of keeping it for the next sign-in.
     */
    fun applyGate(gate: Gate, userId: Long? = null, keepDestination: Boolean = true) {
        val s = current
        when (gate) {
            Gate.SignedOut -> {
                if (s.root == Route.Auth) return
                val waiting = when {
                    !keepDestination -> emptyList()
                    s.root.isGate -> pendingAfterGate
                    else -> s.entries.drop(1).map { it.route }.takeLast(1)
                }
                if (!s.root.isGate) pendingOwner = userId
                val shared = waiting.lastOrNull() as? Route.Shared
                pendingAfterGate = if (shared != null) emptyList() else waiting
                if (pendingAfterGate.isEmpty()) pendingOwner = null
                resetTo(listOfNotNull(Route.Auth, shared))
            }
            Gate.Onboarding -> {
                if (s.root == Route.Onboarding) return
                if (!s.root.isGate) {
                    pendingAfterGate = s.entries.drop(1).map { it.route }.takeLast(1)
                    pendingOwner = userId
                } else if (isOtherAccount(userId)) {
                    pendingAfterGate = emptyList()
                    pendingOwner = null
                }
                resetTo(listOf(Route.Onboarding))
            }
            Gate.Ready -> {
                if (!s.root.isGate) return
                val waiting = if (isOtherAccount(userId)) emptyList() else pendingAfterGate
                pendingAfterGate = emptyList()
                pendingOwner = null
                resetTo(listOf(Route.Home) + waiting)
            }
        }
    }

    /**
     * Signed out on a screen above Auth (a shared playlist): come back to [route] after signing
     * in (through onboarding too) instead of landing on Home. Any account may use it (a link).
     */
    fun returnAfterSignIn(route: Route) {
        if (current.root == Route.Auth) {
            pendingAfterGate = listOf(route)
            pendingOwner = null
        }
    }

    private fun isOtherAccount(userId: Long?): Boolean {
        val owner = pendingOwner
        return owner != null && userId != null && owner != userId
    }

    fun requestAutoplay(playlistId: Long) {
        _pendingAutoplay.value = playlistId
    }

    /** The hobby screen calls this; true once for the matching playlist. */
    fun consumeAutoplay(playlistId: Long): Boolean {
        if (_pendingAutoplay.value != playlistId) return false
        _pendingAutoplay.value = null
        return true
    }

    // ------------------------------------------------------------------ saved state

    @Serializable
    private data class Saved(val entries: List<Entry>, val pending: List<Route> = emptyList(), val pendingOwner: Long? = null)

    /** The stack as JSON (overlays and guards are transient and not saved). */
    fun save(): String = TuneJson.encodeToString(Saved.serializer(), Saved(current.entries, pendingAfterGate, pendingOwner))

    /** Restores a stack saved by [save]; returns false (and changes nothing) on bad input. */
    fun restore(json: String?): Boolean {
        if (json.isNullOrBlank()) return false
        val saved = try {
            TuneJson.decodeFromString(Saved.serializer(), json)
        } catch (_: SerializationException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (saved.entries.isEmpty()) return false
        nextId = (saved.entries.maxOf { it.id } + 1).coerceAtLeast(nextId)
        pendingAfterGate = saved.pending
        pendingOwner = saved.pendingOwner
        guards.clear()
        _state.value = NavState(entries = saved.entries, direction = NavDirection.Replace)
        return true
    }

    private fun newEntry(route: Route) = Entry(nextId++, route)

    companion object {
        /** Stack for a genuine launch: [Home], or [Home, destination] for a deep link. */
        fun initialStack(target: Route?): List<Route> =
            if (target == null || target == Route.Home) listOf(Route.Home) else listOf(Route.Home, target)
    }
}
