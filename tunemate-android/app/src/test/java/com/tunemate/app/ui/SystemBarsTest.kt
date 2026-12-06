package com.tunemate.app.ui

import com.tunemate.app.navigation.Route
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBarsTest {
    @Test fun paperScreensGetTheStatusBarScrim() {
        listOf(Route.Home, Route.Search(), Route.Record, Route.ForYou, Route.Library, Route.UserPlaylist(3), Route.Settings)
            .forEach { assertTrue(it.toString(), SystemBars.paperTop(it)) }
    }

    @Test fun darkHeadersAndGatesDoNot() {
        listOf(Route.Mix("daily_mix"), Route.Recap("2026-12"), Route.Auth, Route.Onboarding, Route.Shared("t"), Route.HobbyPlaylist(1))
            .forEach { assertFalse(it.toString(), SystemBars.paperTop(it)) }
    }
}
