package com.tunemate.app.core.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.core.net.UserOut
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

/** A signed-in session: the JWT plus the last known user. */
data class Session(val token: String, val user: UserOut?) {
    val userId: Long? get() = user?.id
}

sealed interface SessionState {
    /** DataStore not read yet (the splash stays up). */
    data object Loading : SessionState
    data object SignedOut : SessionState
    data class SignedIn(val session: Session) : SessionState
}

/**
 * The single source of truth for "who is signed in". Token and cached user JSON live in DataStore
 * (file session.preferences_pb), never in backups (allowBackup=false).
 */
class SessionStore(context: Context, scope: CoroutineScope) {

    private val store = context.applicationContext.sessionDataStore

    val state: StateFlow<SessionState> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> toState(prefs) }
        .stateIn(scope, SharingStarted.Eagerly, SessionState.Loading)

    private val _signedOut = MutableSharedFlow<String?>(extraBufferCapacity = 4)

    /** Emits the reason (or null) every time the session is cleared. */
    val signedOut: SharedFlow<String?> = _signedOut.asSharedFlow()

    /** Last sign-out reason, shown once by the Auth screen ("Your session ended..."). */
    @Volatile
    var lastSignOutReason: String? = null
        private set

    val current: Session? get() = (state.value as? SessionState.SignedIn)?.session
    val userId: Long? get() = current?.userId

    /**
     * Token for the Authorization header. Always read from DataStore (served from its memory cache),
     * never from [state]: the StateFlow lags a save by a dispatch, and a request sent in that gap
     * (the sign-in hook's hobby sync) went out without a token, got 401 and wiped the new session.
     */
    suspend fun token(): String? = storedToken()

    /** The token stored right now (reads DataStore, not the possibly lagging [state]). */
    suspend fun storedToken(): String? = store.data.first()[KEY_TOKEN]?.takeIf { it.isNotBlank() }

    /** True when a token is stored right now. */
    suspend fun hasStoredToken(): Boolean = storedToken() != null

    /** Waits until DataStore has been read once. */
    suspend fun awaitLoaded(): SessionState = state.first { it !is SessionState.Loading }

    suspend fun save(token: String, user: UserOut) {
        lastSignOutReason = null
        store.edit {
            it[KEY_TOKEN] = token
            it[KEY_USER] = TuneJson.encodeToString(UserOut.serializer(), user)
        }
    }

    suspend fun updateUser(user: UserOut) {
        store.edit { prefs ->
            if (prefs[KEY_TOKEN] != null) prefs[KEY_USER] = TuneJson.encodeToString(UserOut.serializer(), user)
        }
    }

    suspend fun clear(reason: String? = null) {
        lastSignOutReason = reason
        store.edit { it.clear() }
        _signedOut.tryEmit(reason)
    }

    fun consumeSignOutReason(): String? = lastSignOutReason.also { lastSignOutReason = null }

    private fun toState(prefs: Preferences): SessionState {
        val token = prefs[KEY_TOKEN]
        if (token.isNullOrBlank()) return SessionState.SignedOut
        val user = prefs[KEY_USER]?.let {
            runCatching { TuneJson.decodeFromString(UserOut.serializer(), it) }.getOrNull()
        }
        return SessionState.SignedIn(Session(token, user))
    }

    private companion object {
        val KEY_TOKEN = stringPreferencesKey("token")
        val KEY_USER = stringPreferencesKey("user")
    }
}
