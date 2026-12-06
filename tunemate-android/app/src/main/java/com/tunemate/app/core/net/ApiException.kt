package com.tunemate.app.core.net

import kotlinx.serialization.json.Json

/** The one JSON configuration used for the API, files and saved state. */
val TuneJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
    isLenient = true
}

/**
 * Every API failure. [code] is the server's error code (e.g. EMAIL_TAKEN) or one of the client
 * codes below; [message] is safe to show to the user; [status] is the HTTP status (0 when there
 * was no response).
 */
class ApiException(
    val code: String,
    override val message: String,
    val status: Int,
    cause: Throwable? = null,
) : Exception(message, cause) {

    val isOffline: Boolean get() = code == OFFLINE
    val isWaking: Boolean get() = code == SERVER_WAKING
    val isSessionEnded: Boolean get() = code in SESSION_CODES && status == 401
    val isNotFound: Boolean get() = status == 404

    override fun toString(): String = "ApiException($code, $status, $message)"

    companion object {
        const val OFFLINE = "NETWORK_OFFLINE"
        const val SERVER_WAKING = "SERVER_WAKING"
        const val SERVER_DOWN = "SERVER_DOWN"
        const val UNEXPECTED = "UNEXPECTED"
        const val NOT_ALLOWED = "NOT_ALLOWED"

        /** 401 codes that mean the stored token is no longer usable. */
        val SESSION_CODES = setOf("NOT_AUTHENTICATED", "INVALID_TOKEN", "TOKEN_EXPIRED", "USER_NOT_FOUND")

        const val SESSION_ENDED_MESSAGE = "Your session ended. Please sign in again."
        const val OFFLINE_MESSAGE = "You're offline. Downloaded songs still play."
        const val WAKING_MESSAGE = "The server is waking up. This can take up to a minute."
        const val DOWN_MESSAGE = "The server is not answering. Try again in a moment."
        const val UNEXPECTED_MESSAGE = "Something went wrong. Try again."

        fun offline(cause: Throwable? = null) = ApiException(OFFLINE, OFFLINE_MESSAGE, 0, cause)
        fun waking(status: Int = 0, cause: Throwable? = null) = ApiException(SERVER_WAKING, WAKING_MESSAGE, status, cause)
        fun down() = ApiException(SERVER_DOWN, DOWN_MESSAGE, 0)
        fun unexpected(status: Int, cause: Throwable? = null) = ApiException(UNEXPECTED, UNEXPECTED_MESSAGE, status, cause)

        /** Friendlier texts for a few known codes; otherwise the server message is used. */
        fun friendly(code: String, serverMessage: String): String = when (code) {
            "TOO_SOON" -> "Please wait a few seconds and try again."
            "INVALID_CREDENTIALS" -> "That email and password don't match."
            "EMAIL_TAKEN" -> "An account with this email already exists. Try signing in."
            else -> serverMessage.ifBlank { UNEXPECTED_MESSAGE }
        }
    }
}

/** Ok/Err wrapper for callers that prefer values to exceptions. */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Err(val error: ApiException) : ApiResult<Nothing>
}

/** Runs [block] and turns an [ApiException] into [ApiResult.Err]. Cancellation is rethrown. */
suspend fun <T> apiResult(block: suspend () -> T): ApiResult<T> = try {
    ApiResult.Ok(block())
} catch (e: ApiException) {
    ApiResult.Err(e)
}

fun <T> ApiResult<T>.getOrNull(): T? = (this as? ApiResult.Ok)?.value
