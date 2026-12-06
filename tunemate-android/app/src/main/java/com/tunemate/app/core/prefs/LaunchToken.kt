package com.tunemate.app.core.prefs

import android.content.Context
import java.security.SecureRandom

/**
 * A random per-install value put into the app's own notification PendingIntents. MainActivity
 * trusts "Play now" and reminder feedback only when the intent carries it, so a web page or
 * another app sending tunemate://hobby/{id}?play=1 cannot start playback. Not a secret worth
 * protecting beyond that: it is never sent anywhere and is regenerated on reinstall.
 */
object LaunchToken {
    const val EXTRA = "tm.launchToken"
    private const val PREFS = "tm_launch"
    private const val KEY = "token"

    @Volatile
    private var cached: String? = null

    fun get(context: Context): String {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val token = prefs.getString(KEY, null) ?: newToken().also { prefs.edit().putString(KEY, it).apply() }
            cached = token
            return token
        }
    }

    fun matches(context: Context, value: String?): Boolean = !value.isNullOrEmpty() && value == get(context)

    private fun newToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
