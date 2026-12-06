package com.tunemate.app.core.config

import com.tunemate.app.BuildConfig

/** App-wide constants. The backend address comes from BuildConfig (Gradle property tunemate.apiBase). */
object AppConfig {
    /** e.g. https://tunemate-oeko.onrender.com (no trailing slash). */
    val apiBase: String = BuildConfig.API_BASE.trimEnd('/')

    /** Every API route lives under this prefix; /health does not. */
    const val API_PREFIX = "/api/v1"

    /** The web app, used for share links. */
    val webBase: String = BuildConfig.WEB_BASE.trimEnd('/')

    val userAgent: String = "TuneMate-Android/${BuildConfig.VERSION_NAME}"

    // Timeouts (seconds).
    const val CONNECT_TIMEOUT_S = 15L
    const val READ_TIMEOUT_S = 30L
    const val HEALTH_TIMEOUT_S = 70L
    const val UPLOAD_WRITE_TIMEOUT_S = 120L

    // Server wake (Render free tier sleeps). Same numbers as the web app (F-109).
    const val WAKE_SWITCH_MS = 1_500L
    const val WAKE_POLL_GAP_MS = 2_500L
    const val WAKE_GIVE_UP_MS = 150_000L

    /** Second Back on Home within this window sends the task to the background. */
    const val EXIT_WINDOW_MS = 2_000L

    /** In-memory GET cache lifetime. */
    const val READ_CACHE_MS = 60_000L

    // Listening events.
    const val LISTEN_BATCH = 100
    const val LISTEN_QUEUE_CAP = 500
    const val LISTEN_FLUSH_MS = 60_000L

    // Record.
    const val RECORD_MAX_MINUTES = 10

    // Notifications.
    const val NOTIFIED_IDS_CAP = 200
    const val UPDATES_PERIOD_MIN = 15L
    const val UPDATES_ACTIVE_DAYS = 14L

    /** Shareable link for a playlist share token (opens in any browser). */
    fun shareLink(token: String): String = "$webBase/#/shared/$token"
}
