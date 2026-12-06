package com.tunemate.app

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.navigation.DeepLink
import com.tunemate.app.navigation.DeepLinks
import com.tunemate.app.navigation.Gate
import com.tunemate.app.navigation.Navigator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Activity-scoped holder of the [Navigator]: survives configuration changes, and saves the back
 * stack into the SavedStateRegistry for process death. Also applies the session gate
 * (signed out → Auth, onboarding unfinished → Onboarding) outside composition, so the first frame
 * is already right.
 */
class MainViewModel(application: Application, private val handle: SavedStateHandle) : AndroidViewModel(application) {

    private val container = (application as TuneMateApp).container
    val navigator = Navigator()

    private var initialized = false
    private var refreshedMe = false

    private val _ready = MutableStateFlow(false)

    /** False until the session was read and the gate applied (keeps the splash on screen). */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    init {
        handle.setSavedStateProvider(KEY) { Bundle().apply { putString(KEY_JSON, navigator.save()) } }
    }

    /**
     * Builds the initial stack once per ViewModel. A genuine launch uses [link] ([Home] or
     * [Home, destination]); a recreation restores the saved stack.
     */
    fun initialize(genuineLaunch: Boolean, link: DeepLink?) {
        if (initialized) return
        initialized = true
        val saved = if (genuineLaunch) null else handle.get<Bundle>(KEY)?.getString(KEY_JSON)
        if (saved == null || !navigator.restore(saved)) {
            navigator.resetTo(DeepLinks.initialStack(link))
            navigator.applyLinkExtras(link)
        }
        viewModelScope.launch {
            var signedInAs: Long? = null
            container.session.state.collect { state ->
                when (state) {
                    SessionState.Loading -> Unit
                    SessionState.SignedOut -> {
                        refreshedMe = false
                        // A deliberate sign-out (no reason) drops the screen; an expired session
                        // keeps it so the same user comes back to it after signing in again.
                        val deliberate = signedInAs != null && container.session.lastSignOutReason == null
                        navigator.applyGate(Gate.SignedOut, userId = signedInAs, keepDestination = !deliberate)
                        signedInAs = null
                        _ready.value = true
                    }
                    is SessionState.SignedIn -> {
                        val user = state.session.user
                        signedInAs = state.session.userId
                        val gate = if (user != null && !user.onboardingCompleted) Gate.Onboarding else Gate.Ready
                        navigator.applyGate(gate, userId = signedInAs)
                        _ready.value = true
                        refreshMeOnce()
                    }
                }
            }
        }
    }

    /** onNewIntent: go to the destination without duplicating screens (player links keep the stack). */
    fun onNewLink(link: DeepLink) = navigator.openLink(link)

    /** Verifies the token and refreshes the cached user (onboarding flag) once per sign-in. */
    private fun refreshMeOnce() {
        if (refreshedMe) return
        refreshedMe = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                container.auth.me()
            } catch (_: ApiException) {
                // Offline or waking: keep the cached user; session-ended codes sign out by themselves.
            }
        }
    }

    private companion object {
        const val KEY = "tm.nav"
        const val KEY_JSON = "json"
    }
}
