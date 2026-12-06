package com.tunemate.app.navigation

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {

    private fun Navigator.routes() = current.entries.map { it.route }

    // ---------------------------------------------------------------- back rules

    @Test fun overlayBackClosesOnlyTheTopOverlay() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.openOverlay(Overlay.FullPlayer)
        nav.openOverlay(Overlay.Queue)
        assertEquals(BackOutcome.Handled, nav.back(0))
        assertEquals(listOf<Overlay>(Overlay.FullPlayer), nav.current.overlays.map { it.overlay })
        assertEquals(3, nav.current.entries.size)
        assertEquals(BackOutcome.Handled, nav.back(1))
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(3, nav.current.entries.size)
    }

    @Test fun innerScreenPopsOneAtATime() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.back(0)
        assertEquals(listOf(Route.Home, Route.Library), nav.routes())
        nav.back(0)
        assertEquals(listOf(Route.Home), nav.routes())
        assertEquals(NavDirection.Back, nav.current.direction)
    }

    @Test fun homeShowsHintThenExitsWithinTwoSeconds() {
        val nav = Navigator()
        assertEquals(BackOutcome.ExitHint, nav.back(1_000))
        assertEquals(BackOutcome.Exit, nav.back(2_500))
        assertEquals(listOf(Route.Home), nav.routes())
    }

    @Test fun homeHintsAgainAfterTwoSeconds() {
        val nav = Navigator()
        assertEquals(BackOutcome.ExitHint, nav.back(1_000))
        assertEquals(BackOutcome.ExitHint, nav.back(3_000))
        assertEquals(BackOutcome.Exit, nav.back(3_100))
    }

    @Test fun afterExitTheNextPressHintsAgain() {
        val nav = Navigator()
        nav.back(0)
        assertEquals(BackOutcome.Exit, nav.back(100))
        assertEquals(BackOutcome.ExitHint, nav.back(200))
    }

    @Test fun navigatingClearsArmedExit() {
        val nav = Navigator()
        nav.back(0)
        nav.navigate(Route.Liked)
        nav.back(10)
        assertEquals(BackOutcome.ExitHint, nav.back(20))
    }

    @Test fun exactlyOneActionPerBack() {
        val nav = Navigator(listOf(Route.Home, Route.Library))
        nav.openOverlay(Overlay.SleepTimer)
        nav.back(0)
        assertEquals(listOf(Route.Home, Route.Library), nav.routes())
    }

    @Test fun guardRunsOnlyForTopEntryAndBeforePop() {
        val nav = Navigator(listOf(Route.Home, Route.Record))
        var ran = 0
        nav.registerGuard("rec", nav.current.top.id) { ran++ }
        assertEquals(BackOutcome.Handled, nav.back(0))
        assertEquals(1, ran)
        assertEquals(listOf(Route.Home, Route.Record), nav.routes())
        nav.unregisterGuard("rec")
        nav.back(0)
        assertEquals(listOf(Route.Home), nav.routes())
    }

    @Test fun guardOfANonTopEntryIsIgnored() {
        val nav = Navigator(listOf(Route.Home, Route.Record))
        val recordId = nav.current.top.id
        nav.navigate(Route.RecordedSongs)
        var ran = false
        nav.registerGuard("rec", recordId) { ran = true }
        nav.back(0)
        assertFalse(ran)
        assertEquals(listOf(Route.Home, Route.Record), nav.routes())
    }

    @Test fun overlayClosesBeforeGuard() {
        val nav = Navigator(listOf(Route.Home, Route.Record))
        var ran = false
        nav.registerGuard("rec", nav.current.top.id) { ran = true }
        nav.openOverlay(Overlay.SleepTimer)
        nav.back(0)
        assertFalse(ran)
        assertTrue(nav.current.overlays.isEmpty())
    }

    // ---------------------------------------------------------------- tabs

    @Test fun homeTabResetsToHome() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.Liked))
        val homeId = nav.current.entries.first().id
        nav.selectTab(Tab.Home)
        assertEquals(listOf(Route.Home), nav.routes())
        assertEquals(homeId, nav.current.top.id)
    }

    @Test fun otherTabGivesHomePlusTab() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.Liked))
        nav.selectTab(Tab.Search)
        assertEquals(listOf(Route.Home, Route.Search()), nav.routes())
        assertEquals(Tab.Search, nav.current.currentTab)
        assertEquals(NavDirection.Tab, nav.current.direction)
    }

    @Test fun reselectingTabWhenDeeperPopsToTabRoot() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.Liked))
        nav.selectTab(Tab.Library)
        assertEquals(listOf(Route.Home, Route.Library), nav.routes())
    }

    @Test fun reselectingTabAtRootEmitsReselect() = runTest(UnconfinedTestDispatcher()) {
        val nav = Navigator(listOf(Route.Home, Route.Library))
        var got: Tab? = null
        val job = launch { got = nav.reselect.first() }
        nav.selectTab(Tab.Library)
        assertEquals(Tab.Library, got)
        assertEquals(listOf(Route.Home, Route.Library), nav.routes())
        job.cancel()
    }

    @Test fun tabsCloseOverlays() {
        val nav = Navigator()
        nav.openOverlay(Overlay.FullPlayer)
        nav.selectTab(Tab.ForYou)
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(listOf(Route.Home, Route.ForYou), nav.routes())
    }

    @Test fun innerScreenFromHomeKeepsHomeTab() {
        val nav = Navigator()
        nav.navigate(Route.Notifications)
        assertEquals(Tab.Home, nav.current.currentTab)
    }

    @Test fun searchWithQueryStillHighlightsSearch() {
        val nav = Navigator(listOf(Route.Home, Route.Search("rain")))
        assertEquals(Tab.Search, nav.current.currentTab)
        nav.selectTab(Tab.Search)
        assertEquals(listOf(Route.Home, Route.Search("rain")), nav.routes())
    }

    @Test fun gatesHaveNoTabAndIgnoreTabTaps() {
        val nav = Navigator(listOf(Route.Auth))
        assertNull(nav.current.currentTab)
        nav.selectTab(Tab.Library)
        assertEquals(listOf(Route.Auth), nav.routes())
    }

    // ---------------------------------------------------------------- push / duplicates

    @Test fun noDuplicatePush() {
        val nav = Navigator()
        nav.navigate(Route.Genre("rock"))
        nav.navigate(Route.Genre("rock"))
        assertEquals(listOf(Route.Home, Route.Genre("rock")), nav.routes())
        nav.navigate(Route.Genre("pop"))
        assertEquals(3, nav.current.entries.size)
    }

    @Test fun pushingHomeOnHomeDoesNothing() {
        val nav = Navigator()
        nav.navigate(Route.Home)
        assertEquals(1, nav.current.entries.size)
    }

    @Test fun replaceTopKeepsEntryId() {
        val nav = Navigator(listOf(Route.Home, Route.Search()))
        val id = nav.current.top.id
        nav.replaceTop(Route.Search("ra"))
        nav.replaceTop(Route.Search("rain"))
        assertEquals(listOf(Route.Home, Route.Search("rain")), nav.routes())
        assertEquals(id, nav.current.top.id)
    }

    @Test fun popNeverRemovesRoot() {
        val nav = Navigator()
        assertFalse(nav.pop())
        assertEquals(1, nav.current.entries.size)
    }

    @Test fun entryIdsAreUnique() {
        val nav = Navigator()
        nav.navigate(Route.Library)
        nav.navigate(Route.Liked)
        nav.pop()
        nav.navigate(Route.Liked)
        val ids = nav.current.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    // ---------------------------------------------------------------- deep links / new intents

    @Test fun singleTopReplacesStackWithHomePlusDestination() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.Liked))
        nav.openOverlay(Overlay.FullPlayer)
        nav.navigateSingleTop(Route.HobbyPlaylist(7))
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(7)), nav.routes())
        assertTrue(nav.current.overlays.isEmpty())
    }

    @Test fun onNewIntentDedupe() {
        val nav = Navigator()
        nav.navigateSingleTop(Route.HobbyPlaylist(7))
        val id = nav.current.top.id
        nav.navigateSingleTop(Route.HobbyPlaylist(7))
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(7)), nav.routes())
        assertEquals(id, nav.current.top.id)
    }

    @Test fun singleTopHomeResetsToHome() {
        val nav = Navigator(listOf(Route.Home, Route.Library))
        nav.navigateSingleTop(Route.Home)
        assertEquals(listOf(Route.Home), nav.routes())
    }

    @Test fun coldStartInitialStacks() {
        assertEquals(listOf(Route.Home), Navigator.initialStack(null))
        assertEquals(listOf(Route.Home), Navigator.initialStack(Route.Home))
        assertEquals(listOf(Route.Home, Route.Mix("daily:morning")), Navigator.initialStack(Route.Mix("daily:morning")))
        assertEquals(listOf(Route.Home, Route.Notifications), Navigator(Navigator.initialStack(Route.Notifications)).routes())
    }

    @Test fun autoplayIsConsumedOnceForTheMatchingPlaylist() {
        val nav = Navigator()
        nav.requestAutoplay(9)
        assertFalse(nav.consumeAutoplay(8))
        assertTrue(nav.consumeAutoplay(9))
        assertFalse(nav.consumeAutoplay(9))
    }

    // ---------------------------------------------------------------- overlays

    @Test fun sameOverlayIsNotStackedTwice() {
        val nav = Navigator()
        nav.openOverlay(Overlay.FullPlayer)
        nav.openOverlay(Overlay.FullPlayer)
        assertEquals(1, nav.current.overlays.size)
        assertTrue(nav.current.fullPlayerOpen)
    }

    @Test fun closeOverlayById() {
        val nav = Navigator()
        val a = nav.openOverlay(Overlay.FullPlayer)
        nav.openOverlay(Overlay.Queue)
        nav.closeOverlay(a)
        assertEquals(listOf<Overlay>(Overlay.Queue), nav.current.overlays.map { it.overlay })
    }

    @Test fun pushClosesOverlays() {
        val nav = Navigator()
        nav.openOverlay(Overlay.FullPlayer)
        nav.navigate(Route.Artist("Kishore Kumar"))
        assertTrue(nav.current.overlays.isEmpty())
    }

    // ---------------------------------------------------------------- gates

    @Test fun signedOutGateKeepsDeepLinkForAfterSignIn() {
        val nav = Navigator(Navigator.initialStack(Route.HobbyPlaylist(3)))
        nav.applyGate(Gate.SignedOut)
        assertEquals(listOf(Route.Auth), nav.routes())
        nav.applyGate(Gate.Ready)
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(3)), nav.routes())
    }

    @Test fun signedOutGateShowsSharedAboveAuth() {
        val nav = Navigator(Navigator.initialStack(Route.Shared("abcdefgh")))
        nav.applyGate(Gate.SignedOut)
        assertEquals(listOf(Route.Auth, Route.Shared("abcdefgh")), nav.routes())
        nav.back(0)
        assertEquals(listOf(Route.Auth), nav.routes())
    }

    @Test fun onboardingGateThenReady() {
        val nav = Navigator(listOf(Route.Auth))
        nav.navigateSingleTop(Route.Notifications)
        nav.applyGate(Gate.Onboarding)
        assertEquals(listOf(Route.Onboarding), nav.routes())
        nav.applyGate(Gate.Ready)
        assertEquals(listOf(Route.Home, Route.Notifications), nav.routes())
    }

    @Test fun readyOnNormalStackChangesNothing() {
        val nav = Navigator(listOf(Route.Home, Route.Library))
        nav.applyGate(Gate.Ready)
        assertEquals(listOf(Route.Home, Route.Library), nav.routes())
    }

    @Test fun authRootUsesExitRules() {
        val nav = Navigator(listOf(Route.Auth))
        assertEquals(BackOutcome.ExitHint, nav.back(0))
        assertEquals(BackOutcome.Exit, nav.back(500))
    }

    // ---------------------------------------------------------------- saved state

    @Test fun saveRestoreRoundTrip() {
        val nav = Navigator(listOf(Route.Home, Route.Regional("IN-KA", "kn"), Route.UserPlaylist(4, openAddSongs = true)))
        nav.openOverlay(Overlay.Queue)
        val json = nav.save()
        val restored = Navigator()
        assertTrue(restored.restore(json))
        assertEquals(nav.current.entries, restored.current.entries)
        assertTrue(restored.current.overlays.isEmpty())
        restored.navigate(Route.Liked)
        val ids = restored.current.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertNotEquals(nav.current.top.id, restored.current.top.id)
    }

    @Test fun restoreRejectsGarbage() {
        val nav = Navigator()
        assertFalse(nav.restore("{not json"))
        assertFalse(nav.restore(null))
        assertFalse(nav.restore("""{"entries":[]}"""))
        assertEquals(listOf(Route.Home), nav.routes())
    }
}
