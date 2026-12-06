package com.tunemate.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinksTest {

    private fun route(uri: String) = DeepLinks.parse(uri)?.route

    @Test fun hobbyLink() {
        val link = DeepLinks.parse("tunemate://hobby/12")!!
        assertEquals(Route.HobbyPlaylist(12), link.route)
        assertNull(link.autoplayPlaylistId)
    }

    @Test fun hobbyPlayNowAutoplays() {
        val link = DeepLinks.parse("tunemate://hobby/12?play=1")!!
        assertEquals(Route.HobbyPlaylist(12), link.route)
        assertEquals(12L, link.autoplayPlaylistId)
        assertEquals(12L, DeepLinks.parse("tunemate://hobby/12?play=true")!!.autoplayPlaylistId)
        assertNull(DeepLinks.parse("tunemate://hobby/12?play=0")!!.autoplayPlaylistId)
    }

    @Test fun badHobbyIdGoesHome() {
        assertEquals(Route.Home, route("tunemate://hobby/abc"))
        assertEquals(Route.Home, route("tunemate://hobby/"))
        assertEquals(Route.Home, route("tunemate://hobby/-3"))
    }

    @Test fun mixLinks() {
        assertEquals(Route.Mix("reco:daily_mix"), route("tunemate://mix/reco:daily_mix"))
        assertEquals(Route.Mix("daily:morning"), route("tunemate://mix/daily%3Amorning"))
        assertEquals(Route.Home, route("tunemate://mix/"))
    }

    @Test fun playlistLinks() {
        assertEquals(Route.UserPlaylist(5), route("tunemate://playlist/5"))
        assertEquals(Route.UserPlaylist(5, openAddSongs = true), route("tunemate://playlist/5/add"))
        assertEquals(Route.Home, route("tunemate://playlist/x"))
    }

    @Test fun sharedAndNotifications() {
        assertEquals(Route.Shared("AbC_d-123"), route("tunemate://shared/AbC_d-123"))
        assertEquals(Route.Notifications, route("tunemate://notifications"))
    }

    @Test fun playerLinkOpensPlayerWithoutARoute() {
        // No route: the media notification must not change the back stack.
        val link = DeepLinks.parse("tunemate://player")!!
        assertNull(link.route)
        assertTrue(link.openPlayer)
        assertNull(link.autoplayPlaylistId)
    }

    @Test fun withoutAutoplayKeepsTheDestination() {
        val link = DeepLinks.parse("tunemate://hobby/12?play=1")!!.withoutAutoplay()
        assertEquals(Route.HobbyPlaylist(12), link.route)
        assertNull(link.autoplayPlaylistId)
    }

    @Test fun serverLinkWrapper() {
        assertEquals(Route.Mix("reco:x"), route(DeepLinks.forServerLink("#/mix/reco:x")))
        assertEquals(Route.Recap("2026-11"), route(DeepLinks.forServerLink("#/insights/2026-11")))
        assertEquals(Route.Home, route(DeepLinks.forServerLink("#/")))
    }

    @Test fun webShareAndPlaylistLinks() {
        assertEquals(Route.Shared("tok12345"), route("https://tunemate-web.pages.dev/#/shared/tok12345"))
        assertEquals(Route.HobbyPlaylist(44), route("https://tunemate-web.pages.dev/?playlist=44"))
        assertEquals(Route.Liked, route("https://tunemate-web.pages.dev/#/liked"))
        assertEquals(Route.Home, route("https://tunemate-web.pages.dev/"))
    }

    @Test fun unknownAndMalformed() {
        assertNull(DeepLinks.parse(null))
        assertNull(DeepLinks.parse("   "))
        assertNull(DeepLinks.parse("https://example.com/#/shared/x"))
        assertNull(DeepLinks.parse("mailto:a@b.c"))
        assertEquals(Route.Home, route("tunemate://whatever/1"))
        assertEquals(Route.Home, route("tunemate://hobby/1 2 3"))
    }

    @Test fun initialStacks() {
        assertEquals(listOf(Route.Home), DeepLinks.initialStack(null))
        assertEquals(listOf(Route.Home), DeepLinks.initialStack(DeepLinks.parse("tunemate://player")))
        assertEquals(listOf(Route.Home, Route.HobbyPlaylist(3)), DeepLinks.initialStack(DeepLinks.parse("tunemate://hobby/3?play=1")))
    }

    @Test fun forRouteRoundTrips() {
        val routes = listOf(
            Route.HobbyPlaylist(3), Route.Mix("daily:evening"), Route.UserPlaylist(9), Route.UserPlaylist(9, true),
            Route.Shared("abcdefgh"), Route.Notifications, Route.Liked, Route.Recap("2025-02"),
            Route.Regional("IN-KA", "kn"), Route.Regional("", "hi"), Route.Regional("IN-TN"), Route.Search("lo-fi beats"),
            Route.Genre("hip hop"), Route.Mood("calm", "Calm"), Route.Artist("A. R. Rahman"), Route.ForYou, Route.Profile,
        )
        routes.forEach { assertEquals(it, route(DeepLinks.forRoute(it))) }
        assertEquals(3L, DeepLinks.parse(DeepLinks.forRoute(Route.HobbyPlaylist(3), autoplay = true))!!.autoplayPlaylistId)
    }

    // ---------------------------------------------------------------- server hash links

    @Test fun hashLinkTable() {
        val cases = mapOf(
            "#/" to Route.Home,
            "" to Route.Home,
            "#/mix/reco:hidden_gems" to Route.Mix("reco:hidden_gems"),
            "#/mix/daily:morning" to Route.Mix("daily:morning"),
            "#/hobby/12" to Route.HobbyPlaylist(12),
            "#/hobby/x" to Route.Home,
            "#/ai" to Route.ForYou,
            "#/insights" to Route.Insights,
            "#/insights/2026-10" to Route.Recap("2026-10"),
            "#/insights/2026-13" to Route.Insights,
            "#/profile" to Route.Profile,
            "#/playlist/5" to Route.UserPlaylist(5),
            "#/playlist/5/add" to Route.UserPlaylist(5, openAddSongs = true),
            "#/regional" to Route.Regional(),
            "#/regional/IN-KA" to Route.Regional(state = "IN-KA"),
            "#/regional//hi" to Route.Regional(state = "", language = "hi"),
            "#/regional/IN-KA/kn" to Route.Regional("IN-KA", "kn"),
            "#/search" to Route.Search(""),
            "#/search/rain%20songs" to Route.Search("rain songs"),
            "#/browse" to Route.Search(""),
            "#/genre/rock" to Route.Genre("rock"),
            "#/mood/calm/Calm%20down" to Route.Mood("calm", "Calm down"),
            "#/mood/focus" to Route.Mood("focus", "focus"),
            "#/library" to Route.Library,
            "#/liked" to Route.Liked,
            "#/downloads" to Route.Downloads,
            "#/notifications" to Route.Notifications,
            "#/record" to Route.Record,
            "#/recordings" to Route.RecordedSongs,
            "#/input" to Route.HobbyInput,
            "#/shared/tok" to Route.Shared("tok"),
            "#/nonsense/1/2" to Route.Home,
            "/liked" to Route.Liked,
        )
        cases.forEach { (link, expected) -> assertEquals(link, expected, HashLinks.toRoute(link)) }
    }

    @Test fun reviewNeedsSavedAnalysis() {
        assertEquals(Route.HobbyInput, HashLinks.toRoute("#/review"))
        assertEquals(Route.HobbyReview, HashLinks.toRoute("#/review", hasSavedReview = true))
    }

    @Test fun hashLinksNeverThrow() {
        listOf("#", "#//", "#/%", "#/mix/%E0%A4", "#/hobby/99999999999999999999").forEach {
            HashLinks.toRoute(it)
        }
        assertFalse(HashLinks.toRoute("#/hobby/99999999999999999999") is Route.HobbyPlaylist)
    }
}
