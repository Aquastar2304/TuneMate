package com.tunemate.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Links, cold-start stacks, overlay back details and gate ownership (review fixes). */
class NavigatorLinksTest {

    private fun Navigator.routes() = current.entries.map { it.route }
    private fun Navigator.overlays() = current.overlays.map { it.overlay }

    // ---------------------------------------------------------------- player link

    @Test fun warmPlayerLinkKeepsTheBackStack() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.openLink(DeepLinks.parse("tunemate://player")!!)
        assertEquals(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)), nav.routes())
        assertEquals(listOf<Overlay>(Overlay.FullPlayer), nav.overlays())
        // Back closes the player and lands on the screen the user was on.
        nav.back(0)
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(Route.UserPlaylist(5), nav.current.top.route)
    }

    @Test fun playerLinkNeverStacksASecondPlayer() {
        val nav = Navigator(listOf(Route.Home, Route.Library))
        nav.openOverlay(Overlay.FullPlayer)
        nav.openOverlay(Overlay.Queue)
        nav.openLink(DeepLinks.parse("tunemate://player")!!)
        assertEquals(listOf<Overlay>(Overlay.FullPlayer), nav.overlays())
        nav.openLink(DeepLinks.parse("tunemate://player")!!)
        assertEquals(listOf<Overlay>(Overlay.FullPlayer), nav.overlays())
    }

    @Test fun coldStartPlayerLinkIsHomeWithThePlayer() {
        val link = DeepLinks.parse("tunemate://player")!!
        val nav = Navigator()
        nav.resetTo(DeepLinks.initialStack(link))
        nav.applyLinkExtras(link)
        assertEquals(listOf(Route.Home), nav.routes())
        assertEquals(listOf<Overlay>(Overlay.FullPlayer), nav.overlays())
    }

    @Test fun coldStartPlayNowStacksAndRequestsAutoplay() {
        val link = DeepLinks.parse("tunemate://hobby/7?play=1")!!
        val nav = Navigator()
        nav.resetTo(DeepLinks.initialStack(link))
        nav.applyLinkExtras(link)
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(7)), nav.routes())
        assertEquals(7L, nav.pendingAutoplay.value)
        assertTrue(nav.consumeAutoplay(7))
        assertNull(nav.pendingAutoplay.value)
    }

    // RM-05: a warm "Play now" keeps the user's place instead of resetting to [Home, playlist].
    @Test fun warmPlayNowPushesThePlaylistOnTopOfTheCurrentStack() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.openOverlay(Overlay.Queue)
        nav.openLink(DeepLinks.parse("tunemate://hobby/7?play=1")!!)
        assertEquals(listOf(Route.Home, Route.Library, Route.UserPlaylist(5), Route.HobbyPlaylist(7)), nav.routes())
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(7L, nav.pendingAutoplay.value)
        // Back returns to where the user was.
        nav.back(0)
        assertEquals(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)), nav.routes())
    }

    @Test fun warmPlayNowPopsBackToThePlaylistWhenItIsDeeper() {
        val nav = Navigator(listOf(Route.Home, Route.HobbyPlaylist(7), Route.Artist("x"), Route.Genre("rock")))
        val playlistEntry = nav.current.entries[1]
        nav.openLink(DeepLinks.parse("tunemate://hobby/7?play=1")!!)
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(7)), nav.routes())
        // The same entry (its scroll state and view model), not a new one.
        assertEquals(playlistEntry, nav.current.top)
        assertEquals(NavDirection.Back, nav.current.direction)
    }

    @Test fun warmPlayNowOnTopClosesOverlaysOnly() {
        val nav = Navigator(listOf(Route.Home, Route.ForYou, Route.HobbyPlaylist(7)))
        val before = nav.current.entries
        nav.openOverlay(Overlay.FullPlayer)
        nav.openLink(DeepLinks.parse("tunemate://hobby/7?play=1")!!)
        assertEquals(before, nav.current.entries)
        assertTrue(nav.current.overlays.isEmpty())
    }

    @Test fun untrustedPlayLinkStillOpensSingleTop() {
        // ?play=1 from a web page loses its autoplay (LaunchLinks), so it is a plain link.
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.openLink(DeepLinks.parse("tunemate://hobby/7?play=1")!!.withoutAutoplay())
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(7)), nav.routes())
        assertNull(nav.pendingAutoplay.value)
    }

    @Test fun gatedPlayNowWaitsForTheGate() {
        val nav = Navigator(listOf(Route.Auth))
        nav.openLink(DeepLinks.parse("tunemate://hobby/7?play=1")!!)
        assertEquals(listOf(Route.Auth), nav.routes())
        nav.applyGate(Gate.Ready, userId = 1)
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(7)), nav.routes())
        assertEquals(7L, nav.pendingAutoplay.value)
    }

    @Test fun warmPlayNowOnTheOpenPlaylistOnlyRequestsAutoplay() {
        val nav = Navigator(listOf(Route.Home, Route.HobbyPlaylist(7)))
        val before = nav.current.entries
        nav.openLink(DeepLinks.parse("tunemate://hobby/7?play=1")!!)
        assertEquals(before, nav.current.entries)
        assertEquals(7L, nav.pendingAutoplay.value)
    }

    // ---------------------------------------------------------------- links behind a gate

    @Test fun gatedPlayerLinkOpensNothingOverAuth() {
        val nav = Navigator(listOf(Route.Auth))
        nav.openLink(DeepLinks.parse("tunemate://player")!!)
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(listOf(Route.Auth), nav.routes())
    }

    @Test fun gatedHomeLinkKeepsTheWaitingDestination() {
        val nav = Navigator(listOf(Route.Auth))
        nav.openLink(DeepLinks.parse("tunemate://notifications")!!)
        nav.openLink(DeepLinks.parse("tunemate://link?to=%23%2Fhome")!!)
        nav.openLink(DeepLinks.parse("tunemate://player")!!)
        nav.applyGate(Gate.Ready, userId = 1)
        assertEquals(listOf(Route.Home, Route.Notifications), nav.routes())
    }

    // ---------------------------------------------------------------- dialogs and overlay guards

    @Test fun backOnADialogRunsItsOnDismiss() {
        var dismissed = 0
        var confirmed = 0
        val nav = Navigator(listOf(Route.Home, Route.HobbyReview))
        nav.showDialog(DialogSpec("Discard changes?", onConfirm = { confirmed++ }, onDismiss = { dismissed++ }))
        assertEquals(BackOutcome.Handled, nav.back(0))
        assertEquals(1, dismissed)
        assertEquals(0, confirmed)
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(2, nav.current.entries.size)
    }

    @Test fun overlayGuardRunsInsteadOfClosingAndOnlyWhileOnTop() {
        var guarded = 0
        val nav = Navigator(listOf(Route.Home, Route.Library))
        val sheet = nav.openOverlay(Overlay.SleepTimer)
        nav.registerOverlayGuard("g", sheet) { guarded++ }
        nav.back(0)
        assertEquals(1, guarded)
        assertEquals(1, nav.current.overlays.size)
        // Another overlay on top: that one closes normally.
        nav.openOverlay(Overlay.Queue)
        nav.back(0)
        assertEquals(1, guarded)
        assertEquals(listOf<Overlay>(Overlay.SleepTimer), nav.overlays())
        nav.unregisterGuard("g")
        nav.back(0)
        assertTrue(nav.current.overlays.isEmpty())
    }

    @Test fun overlayGuardIsNotAScreenGuard() {
        var guarded = 0
        val nav = Navigator(listOf(Route.Home, Route.Library))
        nav.registerOverlayGuard("g", overlayId = 999) { guarded++ }
        nav.back(0)
        assertEquals(0, guarded)
        assertEquals(listOf(Route.Home), nav.routes())
    }

    // ---------------------------------------------------------------- sign-out and accounts

    @Test fun deliberateSignOutDropsTheScreen() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.applyGate(Gate.SignedOut, userId = 1, keepDestination = false)
        assertEquals(listOf(Route.Auth), nav.routes())
        nav.applyGate(Gate.Ready, userId = 1)
        assertEquals(listOf(Route.Home), nav.routes())
    }

    @Test fun expiredSessionReturnsTheSameUserToTheScreen() {
        val nav = Navigator(listOf(Route.Home, Route.Library, Route.UserPlaylist(5)))
        nav.applyGate(Gate.SignedOut, userId = 1)
        nav.applyGate(Gate.Ready, userId = 1)
        assertEquals(listOf(Route.Home, Route.UserPlaylist(5)), nav.routes())
    }

    @Test fun anotherAccountDoesNotInheritThePreviousScreen() {
        val nav = Navigator(listOf(Route.Home, Route.UserPlaylist(5)))
        nav.applyGate(Gate.SignedOut, userId = 1)
        nav.applyGate(Gate.Ready, userId = 2)
        assertEquals(listOf(Route.Home), nav.routes())
    }

    @Test fun anotherAccountThroughOnboardingDropsItToo() {
        val nav = Navigator(listOf(Route.Home, Route.UserPlaylist(5)))
        nav.applyGate(Gate.SignedOut, userId = 1)
        nav.applyGate(Gate.Onboarding, userId = 2)
        nav.applyGate(Gate.Ready, userId = 2)
        assertEquals(listOf(Route.Home), nav.routes())
    }

    @Test fun deepLinkWaitingBehindAuthIsForWhoeverSignsIn() {
        val nav = Navigator(Navigator.initialStack(Route.HobbyPlaylist(3)))
        nav.applyGate(Gate.SignedOut)
        nav.applyGate(Gate.Ready, userId = 42)
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(3)), nav.routes())
    }

    @Test fun pendingOwnerSurvivesSaveAndRestore() {
        val nav = Navigator(listOf(Route.Home, Route.UserPlaylist(5)))
        nav.applyGate(Gate.SignedOut, userId = 1)
        val restored = Navigator()
        assertTrue(restored.restore(nav.save()))
        restored.applyGate(Gate.Ready, userId = 2)
        assertEquals(listOf(Route.Home), restored.routes())
    }

    @Test fun signInFromASharedLinkReturnsToIt() {
        val nav = Navigator(listOf(Route.Auth, Route.Shared("tok")))
        nav.returnAfterSignIn(Route.Shared("tok"))
        nav.pop()
        assertEquals(listOf(Route.Auth), nav.routes())
        nav.applyGate(Gate.Ready, userId = 7)
        assertEquals(listOf(Route.Home, Route.Shared("tok")), nav.routes())
    }

    @Test fun returnAfterSignInDoesNothingWhenSignedIn() {
        val nav = Navigator(listOf(Route.Home, Route.Shared("tok")))
        nav.returnAfterSignIn(Route.Shared("tok"))
        nav.applyGate(Gate.Ready, userId = 7)
        assertEquals(listOf(Route.Home, Route.Shared("tok")), nav.routes())
    }

    // ---------------------------------------------------------------- N2: Back after a cold-start link

    /**
     * Retest N2 ("the first 1-2 Backs after a cold start from a link are ignored"). On the emulator
     * the Navigator popped on the first delivered Back every time ([Home, X] -> [Home] within a few
     * ms, no overlays, no guards); these pin that down for every way the cold-start stack is built:
     * plain, through the session gate's Loading -> SignedIn, behind Auth / Onboarding, and after a
     * process-death restore. One Back must reach Home; the next must only arm the exit hint.
     */
    private fun assertOneBackToHome(nav: Navigator, target: Route) {
        assertEquals(listOf(Route.Home, target), nav.routes())
        assertTrue(nav.current.overlays.isEmpty())
        assertEquals(BackAction.Pop, nav.peekBack(1_000))
        assertEquals(BackOutcome.Handled, nav.back(1_000))
        assertEquals(listOf(Route.Home), nav.routes())
        assertEquals(BackAction.ArmExit, nav.peekBack(2_000))
        assertEquals(BackOutcome.ExitHint, nav.back(2_000))
    }

    private val coldLinks = listOf(
        "tunemate://notifications" to Route.Notifications,
        "tunemate://hobby/7" to Route.HobbyPlaylist(7),
        "https://tunemate-web.pages.dev/#/genre/rock" to Route.Genre("rock"),
    )

    private fun coldStart(uri: String): Navigator {
        val link = DeepLinks.parse(uri)!!
        // MainViewModel: a fresh Navigator (its own [Home] entry), then the link's stack.
        val nav = Navigator()
        nav.resetTo(DeepLinks.initialStack(link))
        nav.applyLinkExtras(link)
        return nav
    }

    @Test fun coldLinkTakesOneBackToHome() {
        coldLinks.forEach { (uri, route) -> assertOneBackToHome(coldStart(uri), route) }
    }

    @Test fun coldLinkThenSignedInGateTakesOneBackToHome() {
        coldLinks.forEach { (uri, route) ->
            val nav = coldStart(uri)
            // The session gate fires once the stored session is read, sometimes twice (auth.me()).
            nav.applyGate(Gate.Ready, userId = 1)
            nav.applyGate(Gate.Ready, userId = 1)
            assertOneBackToHome(nav, route)
        }
    }

    @Test fun coldLinkBehindAuthTakesOneBackToHomeAfterSignIn() {
        coldLinks.forEach { (uri, route) ->
            val nav = coldStart(uri)
            nav.applyGate(Gate.SignedOut)
            assertEquals(listOf(Route.Auth), nav.routes())
            nav.applyGate(Gate.Ready, userId = 1)
            assertOneBackToHome(nav, route)
        }
    }

    @Test fun coldLinkThroughOnboardingTakesOneBackToHome() {
        coldLinks.forEach { (uri, route) ->
            val nav = coldStart(uri)
            nav.applyGate(Gate.Onboarding, userId = 1)
            nav.applyGate(Gate.Ready, userId = 1)
            assertOneBackToHome(nav, route)
        }
    }

    @Test fun coldLinkRepeatedWhileStartingDoesNotStackDuplicates() {
        coldLinks.forEach { (uri, route) ->
            val nav = coldStart(uri)
            // The same intent again (onNewIntent) before the first Back.
            nav.openLink(DeepLinks.parse(uri)!!)
            assertOneBackToHome(nav, route)
        }
    }

    @Test fun coldLinkRestoredAfterProcessDeathTakesOneBackToHome() {
        coldLinks.forEach { (uri, route) ->
            val restored = Navigator()
            assertTrue(restored.restore(coldStart(uri).save()))
            restored.applyGate(Gate.Ready, userId = 1)
            assertOneBackToHome(restored, route)
        }
    }

    @Test fun peekBackHasNoSideEffects() {
        val nav = Navigator(listOf(Route.Home))
        repeat(3) { assertEquals(BackAction.ArmExit, nav.peekBack(0)) }
        assertNull(nav.current.exitArmedAt)
        nav.showDialog(DialogSpec("x"))
        assertEquals(BackAction.CloseTopOverlay, nav.peekBack(0))
        assertEquals(1, nav.current.overlays.size)
    }
}
