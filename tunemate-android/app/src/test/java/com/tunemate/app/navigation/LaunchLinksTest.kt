package com.tunemate.app.navigation

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchLinksTest {

    private val view = Intent.ACTION_VIEW
    private val history = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
    private val playNow = "tunemate://hobby/12?play=1"

    @Test fun plainLaunchHasNoLink() {
        assertNull(LaunchLinks.resolve(Intent.ACTION_MAIN, null, 0, trusted = false))
        assertNull(LaunchLinks.resolve(null, playNow, 0, trusted = true))
    }

    @Test fun trustedPlayNowAutoplays() {
        val link = LaunchLinks.resolve(view, playNow, 0, trusted = true)!!
        assertEquals(Route.HobbyPlaylist(12), link.route)
        assertEquals(12L, link.autoplayPlaylistId)
    }

    @Test fun untrustedPlayNowOpensThePlaylistWithoutPlaying() {
        val link = LaunchLinks.resolve(view, playNow, 0, trusted = false)!!
        assertEquals(Route.HobbyPlaylist(12), link.route)
        assertNull(link.autoplayPlaylistId)
    }

    @Test fun relaunchFromRecentsIsAPlainLaunch() {
        // After a force-stop the task's original intent comes back with this flag.
        assertNull(LaunchLinks.resolve(view, playNow, history, trusted = true))
        assertNull(LaunchLinks.resolve(view, "tunemate://notifications", history or Intent.FLAG_ACTIVITY_NEW_TASK, trusted = true))
        assertEquals(listOf(Route.Home), DeepLinks.initialStack(LaunchLinks.resolve(view, playNow, history, trusted = true)))
    }

    @Test fun reminderFeedbackOnlyForTrustedFreshOpens() {
        assertTrue(LaunchLinks.reportsReminder(0, trusted = true, hobbyId = 3))
        assertFalse(LaunchLinks.reportsReminder(0, trusted = false, hobbyId = 3))
        assertFalse(LaunchLinks.reportsReminder(history, trusted = true, hobbyId = 3))
        assertFalse(LaunchLinks.reportsReminder(0, trusted = true, hobbyId = 0))
    }

    @Test fun unknownLinksStillParse() {
        assertEquals(Route.Home, LaunchLinks.resolve(view, "tunemate://whatever", 0, trusted = false)!!.route)
        assertNull(LaunchLinks.resolve(view, "https://example.com/x", 0, trusted = true))
    }
}
