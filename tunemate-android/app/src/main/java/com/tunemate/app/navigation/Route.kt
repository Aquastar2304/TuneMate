package com.tunemate.app.navigation

import kotlinx.serialization.Serializable

/**
 * Every screen of the app. Routes are values: two equal routes are the same screen (used for the
 * "no duplicate push" rule). The back stack is a list of [Entry] saved with kotlinx.serialization.
 * The full player, queue, sheets and dialogs are [Overlay]s, not routes.
 */
@Serializable
sealed interface Route {
    // --- gates (stack roots when not signed in / not onboarded)
    @Serializable data object Auth : Route
    @Serializable data object Onboarding : Route

    // --- tabs
    @Serializable data object Home : Route
    @Serializable data class Search(val query: String = "") : Route
    @Serializable data object Record : Route
    @Serializable data object ForYou : Route
    @Serializable data object Library : Route

    // --- browse
    @Serializable data class Genre(val name: String) : Route
    @Serializable data class Mood(val mood: String, val label: String = mood) : Route
    @Serializable data class Artist(val name: String) : Route
    /** Music of India. Empty state/language = the overview. */
    @Serializable data class Regional(val state: String = "", val language: String = "") : Route

    // --- hobbies
    /** A hobby playlist. "Play now" autoplay is delivered separately (Navigator.pendingAutoplay). */
    @Serializable data class HobbyPlaylist(val playlistId: Long) : Route
    @Serializable data object HobbyInput : Route
    @Serializable data object HobbyReview : Route

    // --- mixes and library
    /** "reco:<key>" or "daily:<kind>". */
    @Serializable data class Mix(val key: String) : Route
    @Serializable data object Liked : Route
    @Serializable data object Downloads : Route
    @Serializable data class UserPlaylist(val id: Long, val openAddSongs: Boolean = false) : Route
    @Serializable data class Shared(val token: String) : Route
    @Serializable data object Recent : Route

    // --- insights and notifications
    @Serializable data object Insights : Route
    /** Monthly recap, month = "YYYY-MM". */
    @Serializable data class Recap(val month: String) : Route
    @Serializable data object Notifications : Route

    // --- record
    @Serializable data object RecordReview : Route
    @Serializable data object RecordedSongs : Route

    // --- account
    @Serializable data object Profile : Route
    @Serializable data object Settings : Route
}

/** One back-stack entry. [id] keys the entry's saved UI state (scroll positions...). */
@Serializable
data class Entry(val id: Long, val route: Route)

/** The five bottom tabs and their root routes. */
enum class Tab(val label: String) {
    Home("Home"), Search("Search"), Record("Record"), ForYou("For You"), Library("Library");

    val root: Route
        get() = when (this) {
            Home -> Route.Home
            Search -> Route.Search()
            Record -> Route.Record
            ForYou -> Route.ForYou
            Library -> Route.Library
        }

    /** True when [route] is this tab's root screen (any search query counts as the Search root). */
    fun isRoot(route: Route): Boolean = when (this) {
        Home -> route == Route.Home
        Search -> route is Route.Search
        Record -> route == Route.Record
        ForYou -> route == Route.ForYou
        Library -> route == Route.Library
    }

    companion object {
        fun ofRoot(route: Route): Tab? = entries.firstOrNull { it.isRoot(route) }
    }
}

/** Roots that are gates rather than the app (no tab bar, no tabs). */
val Route.isGate: Boolean get() = this == Route.Auth || this == Route.Onboarding
