package com.tunemate.app.navigation

import android.content.Intent

/**
 * Decides which deep link an Activity intent carries (pure; Intent constants are compile-time
 * values, so this is unit tested on the JVM).
 *
 * - Only ACTION_VIEW intents carry a link; anything else is a plain launch.
 * - A relaunch from Recents (FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) re-delivers the task's original
 *   intent, for example a reminder's "Play now" after a force-stop. That is a plain launch: Home,
 *   no autoplay, no reminder feedback.
 * - "Play now" (?play=1) is honoured only from the app's own notifications ([trusted]: the intent
 *   carries this install's launch token). A web page or another app can open the playlist, but
 *   cannot start playback.
 */
object LaunchLinks {

    fun isFromHistory(flags: Int): Boolean = flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

    fun resolve(action: String?, data: String?, flags: Int, trusted: Boolean): DeepLink? {
        if (action != Intent.ACTION_VIEW || isFromHistory(flags)) return null
        val link = DeepLinks.parse(data) ?: return null
        return if (trusted) link else link.withoutAutoplay()
    }

    /** Whether a reminder open should be reported as "accepted" to the server. */
    fun reportsReminder(flags: Int, trusted: Boolean, hobbyId: Long): Boolean =
        trusted && hobbyId > 0 && !isFromHistory(flags)
}
