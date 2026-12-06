package com.tunemate.app.core.auth

import com.tunemate.app.core.net.Api
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.AuthMethods
import com.tunemate.app.core.net.CodeSent
import com.tunemate.app.core.net.CodeStart
import com.tunemate.app.core.net.CodeVerify
import com.tunemate.app.core.net.RegisterRequest
import com.tunemate.app.core.net.SignupStarted
import com.tunemate.app.core.net.TokenResponse
import com.tunemate.app.core.net.UserOut
import com.tunemate.app.core.net.UserUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Sign in, sign up, codes and profile. On sign-out (or a 401 session code) it runs the registered
 * cleanup hooks: cancel reminders, stop playback, cancel the updates worker, clear account-scoped
 * prefs. Downloads are kept per user id (hidden from other accounts), not deleted.
 */
class AuthRepository(
    private val api: Api,
    private val session: SessionStore,
) {
    private val signOutHooks = CopyOnWriteArrayList<suspend () -> Unit>()
    private val signInHooks = CopyOnWriteArrayList<suspend (UserOut) -> Unit>()

    /** Cleanup to run when the session ends (registered once by AppContainer). */
    fun onSignOut(hook: suspend () -> Unit) {
        signOutHooks += hook
    }

    /** Work to run after a successful sign-in (schedule workers, sync reminders...). */
    fun onSignIn(hook: suspend (UserOut) -> Unit) {
        signInHooks += hook
    }

    // ------------------------------------------------------------------ sign in

    suspend fun methods(): AuthMethods = api.authMethods()

    suspend fun login(email: String, password: String): UserOut =
        store(api.login(email.trim().lowercase(), password))

    /**
     * Sign-up step 1. When the server has email off it answers with a token at once (returned user
     * is non-null and the session is saved); otherwise a code was emailed.
     */
    suspend fun registerStart(
        email: String,
        password: String,
        displayName: String,
        timezone: String = com.tunemate.app.core.data.Format.canonicalZone(TimeZone.getDefault().id),
    ): SignupStarted {
        val started = api.registerStart(RegisterRequest(email.trim().lowercase(), password, displayName.trim(), timezone))
        val token = started.accessToken
        val user = started.user
        if (!token.isNullOrBlank() && user != null) store(TokenResponse(token, started.tokenType, user))
        return started
    }

    suspend fun registerVerify(email: String, code: String): UserOut =
        store(api.registerVerify(email.trim().lowercase(), code.trim()))

    suspend fun registerResend(email: String): SignupStarted = api.registerResend(email.trim().lowercase())

    /** Passwordless code by "email", "sms" or "call". */
    suspend fun codeStart(channel: String, email: String? = null, phone: String? = null): CodeSent =
        api.codeStart(CodeStart(channel, email?.trim()?.lowercase(), phone?.trim()))

    suspend fun codeVerify(code: String, email: String? = null, phone: String? = null): UserOut =
        store(api.codeVerify(CodeVerify(email?.trim()?.lowercase(), phone?.trim(), code.trim())))

    // ------------------------------------------------------------------ profile

    /** Refreshes the cached user from GET /auth/me. */
    suspend fun me(): UserOut {
        val user = api.me()
        session.updateUser(user)
        return user
    }

    suspend fun updateProfile(displayName: String? = null, timezone: String? = null): UserOut {
        val user = api.updateMe(UserUpdate(displayName?.trim(), timezone))
        session.updateUser(user)
        return user
    }

    suspend fun setAvatar(dataUrl: String): UserOut = api.setAvatar(dataUrl).also { session.updateUser(it) }

    suspend fun removeAvatar(): UserOut = api.removeAvatar().also { session.updateUser(it) }

    suspend fun phoneStart(phone: String, channel: String = "sms"): CodeSent = api.phoneStart(phone.trim(), channel)

    suspend fun phoneVerify(phone: String, code: String): UserOut =
        api.phoneVerify(phone.trim(), code.trim()).also { session.updateUser(it) }

    suspend fun removePhone(): UserOut = api.removePhone().also { session.updateUser(it) }

    // ------------------------------------------------------------------ sign out

    /** User-initiated sign out. Tokens are stateless, so this is all client-side. */
    suspend fun signOut() = endSession(null)

    private val ending = Mutex()

    /**
     * Called by ApiClient on 401 session codes (and by [signOut]). Serialized: several requests
     * failing with 401 at once end the session once. The check reads the stored token itself, not
     * the StateFlow, which may lag behind a clear that just finished.
     *
     * [rejectedToken] is the token the failing request carried. When it is no longer the stored
     * token (the request was sent before a sign-in, or by the previous account), the 401 is about
     * an old session and the current one is kept (account switch, QA screens D1).
     *
     * Never await this from inside a sign-out hook's request path: the Mutex is not reentrant.
     * ApiClient's callback launches it instead (AppContainer).
     */
    suspend fun endSession(reason: String?, rejectedToken: String? = null) = ending.withLock {
        if (!shouldEnd(session.storedToken(), rejectedToken)) return@withLock
        runHooks()
        api.client.clearCache()
        session.clear(reason)
    }

    companion object {
        /** Whether a 401 for [rejectedToken] (null: user sign-out) ends the session holding [stored]. */
        internal fun shouldEnd(stored: String?, rejectedToken: String?): Boolean = when {
            stored.isNullOrBlank() -> false
            rejectedToken == null -> true
            else -> stored == rejectedToken
        }
    }

    private suspend fun runHooks() {
        for (hook in signOutHooks) {
            try {
                hook()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cleanup is best effort; one failing hook must not block sign-out.
            }
        }
    }

    private suspend fun store(response: TokenResponse): UserOut {
        if (response.accessToken.isBlank()) throw ApiException.unexpected(200)
        api.client.clearCache()
        session.save(response.accessToken, response.user)
        for (hook in signInHooks) {
            try {
                hook(response.user)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return response.user
    }
}
