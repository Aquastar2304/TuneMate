package com.tunemate.app.core.net

import com.tunemate.app.core.config.AppConfig
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for the backend to wake up (Render's free tier sleeps). It is only used after a request
 * failed with a timeout or a bare 502/503/504, so a cold start never waits on /health when the
 * server is already awake.
 *
 * Polls [check] (GET /health) with [gapMs] between polls; the state switches from Checking to
 * Waking after [switchMs] so the UI only shows "waking" when it is really slow; it gives up
 * after [giveUpMs] (state Down). Concurrent callers share one wake.
 */
class ServerWake(
    private val check: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val switchMs: Long = AppConfig.WAKE_SWITCH_MS,
    private val gapMs: Long = AppConfig.WAKE_POLL_GAP_MS,
    private val giveUpMs: Long = AppConfig.WAKE_GIVE_UP_MS,
) {
    enum class State { Unknown, Checking, Waking, Ready, Down }

    private val _state = MutableStateFlow(State.Unknown)
    val state: StateFlow<State> = _state.asStateFlow()

    private val mutex = Mutex()
    private var readyAt = Long.MIN_VALUE

    /** True when the server answered; false after giving up. */
    suspend fun wake(): Boolean {
        if (_state.value == State.Ready && now() - readyAt < RECENT_MS) return true
        return mutex.withLock {
            // Another caller may have finished the wake while we waited for the lock.
            if (_state.value == State.Ready && now() - readyAt < RECENT_MS) return@withLock true
            poll()
        }
    }

    /** Called by the UI's "Try again" after Down. */
    suspend fun retry(): Boolean {
        _state.value = State.Unknown
        return wake()
    }

    /** Marks the server as awake: ApiClient calls this after every answer from the server itself. */
    fun markReady() {
        readyAt = now()
        _state.value = State.Ready
    }

    private suspend fun poll(): Boolean = coroutineScope {
        val start = now()
        _state.value = State.Checking
        val switcher = launch {
            delay(switchMs)
            if (_state.value == State.Checking) _state.value = State.Waking
        }
        try {
            while (true) {
                val remaining = giveUpMs - (now() - start)
                if (remaining <= 0) break
                val ok = withTimeoutOrNull(remaining) {
                    try {
                        check()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                } ?: false
                if (ok) {
                    markReady()
                    return@coroutineScope true
                }
                if (now() - start + gapMs >= giveUpMs) break
                delay(gapMs)
            }
            _state.value = State.Down
            false
        } finally {
            switcher.cancel()
            // Cancelled mid-poll (the screen that asked went away): do not leave "Waking" showing.
            if (_state.value == State.Checking || _state.value == State.Waking) _state.value = State.Unknown
        }
    }

    private companion object {
        const val RECENT_MS = 5_000L
    }
}
