package com.tunemate.app.navigation

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Where a link leads: the destination, whether to autoplay ("Play now"), or open the player.
 * [route] is null for links that do not change the back stack (tunemate://player only opens the
 * full player over whatever screen is showing).
 */
data class DeepLink(
    val route: Route?,
    /** Hobby playlist to start playing once loaded (tunemate://hobby/{id}?play=1). */
    val autoplayPlaylistId: Long? = null,
    /** tunemate://player: open the full player overlay. */
    val openPlayer: Boolean = false,
) {
    /** The same link without "Play now" (used when the launch is not trusted, see LaunchLinks). */
    fun withoutAutoplay(): DeepLink = if (autoplayPlaylistId == null) this else copy(autoplayPlaylistId = null)
}

/**
 * Pure parser for every link the app accepts (unit tested, no Android types):
 *  - tunemate://hobby/{playlistId}[?play=1], tunemate://mix/{key}, tunemate://playlist/{id},
 *    tunemate://shared/{token}, tunemate://notifications, tunemate://player,
 *    tunemate://link?to=<server hash link>
 *  - https://tunemate-web.pages.dev/#/shared/{token}, https://tunemate-web.pages.dev/?playlist={id}
 *    and any other web hash route.
 * Unknown or malformed links of our schemes lead Home; anything else (or blank) is null.
 */
object DeepLinks {
    const val SCHEME = "tunemate"
    const val WEB_HOST = "tunemate-web.pages.dev"

    fun parse(uri: String?): DeepLink? {
        val raw = uri?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val parsed = try {
            URI(raw)
        } catch (_: URISyntaxException) {
            return if (raw.startsWith("$SCHEME:", ignoreCase = true) || raw.contains(WEB_HOST)) DeepLink(Route.Home) else null
        }
        val scheme = parsed.scheme?.lowercase() ?: return null
        return when {
            scheme == SCHEME -> parseApp(parsed)
            (scheme == "https" || scheme == "http") && parsed.host.equals(WEB_HOST, ignoreCase = true) -> parseWeb(parsed)
            else -> null
        }
    }

    /** The back stack for a genuine launch with this link (or [Home] without one, or for a player link). */
    fun initialStack(link: DeepLink?): List<Route> = Navigator.initialStack(link?.route)

    private fun parseApp(uri: URI): DeepLink {
        val host = uri.host?.lowercase() ?: uri.authority?.lowercase().orEmpty()
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }.map(::decode)
        val first = segments.firstOrNull()
        val query = queryMap(uri.rawQuery)
        return when (host) {
            "hobby" -> {
                val id = first?.toLongOrNull()
                if (id == null || id <= 0) DeepLink(Route.Home)
                else {
                    val play = query["play"]?.let { it == "1" || it.equals("true", ignoreCase = true) } == true
                    DeepLink(Route.HobbyPlaylist(id), autoplayPlaylistId = if (play) id else null)
                }
            }
            "mix" -> if (first.isNullOrBlank()) DeepLink(Route.Home) else DeepLink(Route.Mix(segments.joinToString("/")))
            "playlist" -> first?.toLongOrNull()?.takeIf { it > 0 }
                ?.let { DeepLink(Route.UserPlaylist(it, openAddSongs = segments.getOrNull(1) == "add")) }
                ?: DeepLink(Route.Home)
            "shared" -> if (first.isNullOrBlank()) DeepLink(Route.Home) else DeepLink(Route.Shared(first))
            "notifications" -> DeepLink(Route.Notifications)
            "player" -> DeepLink(route = null, openPlayer = true)
            "link" -> DeepLink(HashLinks.toRoute(query["to"].orEmpty()))
            else -> DeepLink(Route.Home)
        }
    }

    private fun parseWeb(uri: URI): DeepLink {
        val query = queryMap(uri.rawQuery)
        query["playlist"]?.toLongOrNull()?.takeIf { it > 0 }?.let { return DeepLink(Route.HobbyPlaylist(it)) }
        val fragment = uri.rawFragment
        if (!fragment.isNullOrBlank()) return DeepLink(HashLinks.toRoute(fragment))
        return DeepLink(Route.Home)
    }

    /** tunemate:// link for a route that notifications open. */
    fun forRoute(route: Route, autoplay: Boolean = false): String = when (route) {
        is Route.HobbyPlaylist -> "$SCHEME://hobby/${route.playlistId}" + if (autoplay) "?play=1" else ""
        is Route.Mix -> "$SCHEME://mix/${encode(route.key)}"
        is Route.UserPlaylist -> "$SCHEME://playlist/${route.id}" + if (route.openAddSongs) "/add" else ""
        is Route.Shared -> "$SCHEME://shared/${encode(route.token)}"
        Route.Notifications -> "$SCHEME://notifications"
        else -> forServerLink(HashLinks.toHash(route))
    }

    /** Wraps a server "#/..." link so the same parser handles it. */
    fun forServerLink(link: String): String = "$SCHEME://link?to=${encode(link)}"

    private fun queryMap(rawQuery: String?): Map<String, String> =
        rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate { pair ->
            val k = pair.substringBefore('=')
            val v = if (pair.contains('=')) pair.substringAfter('=') else ""
            decode(k) to decode(v)
        }

    internal fun decode(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        s
    }

    internal fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

/**
 * Maps the server's in-app links ("#/mix/reco:x", "#/hobby/12", ...) and web hash routes to
 * routes (ARCHITECTURE.md §5.5). Unknown → Home; never throws.
 */
object HashLinks {
    private val MONTH = Regex("^\\d{4}-(0[1-9]|1[0-2])$")
    private val REGION = Regex("^[A-Z]{2}-[A-Z0-9]{2,3}$")

    fun toRoute(link: String, hasSavedReview: Boolean = false): Route {
        val path = link.trim().removePrefix("#").substringBefore('?').trimStart('/')
        if (path.isEmpty()) return Route.Home
        val parts = path.split('/').map { DeepLinks.decode(it) }
        val head = parts[0].lowercase()
        val a = parts.getOrNull(1)
        val b = parts.getOrNull(2)
        return when (head) {
            "home" -> Route.Home
            "mix" -> if (a.isNullOrBlank()) Route.Home else Route.Mix(parts.drop(1).joinToString("/"))
            "hobby" -> a?.toLongOrNull()?.takeIf { it > 0 }?.let { Route.HobbyPlaylist(it) } ?: Route.Home
            "ai", "foryou", "for-you" -> Route.ForYou
            "input" -> Route.HobbyInput
            "review" -> if (hasSavedReview) Route.HobbyReview else Route.HobbyInput
            "insights" -> if (a != null && MONTH.matches(a)) Route.Recap(a) else Route.Insights
            "recap" -> if (a != null && MONTH.matches(a)) Route.Recap(a) else Route.Insights
            "profile" -> Route.Profile
            "settings" -> Route.Settings
            "playlist" -> a?.toLongOrNull()?.takeIf { it > 0 }?.let { Route.UserPlaylist(it, openAddSongs = b == "add") } ?: Route.Library
            "regional" -> when {
                a == null -> Route.Regional()
                b != null -> Route.Regional(state = a, language = b)
                REGION.matches(a) -> Route.Regional(state = a)
                else -> Route.Regional(language = a)
            }
            "search" -> Route.Search(a.orEmpty())
            "browse" -> Route.Search("")
            "genre" -> if (a.isNullOrBlank()) Route.Search("") else Route.Genre(a)
            "mood" -> if (a.isNullOrBlank()) Route.Search("") else Route.Mood(a, b?.takeIf { it.isNotBlank() } ?: a)
            "artist" -> if (a.isNullOrBlank()) Route.Search("") else Route.Artist(a)
            "library" -> Route.Library
            "liked" -> Route.Liked
            "downloads" -> Route.Downloads
            "notifications" -> Route.Notifications
            "record" -> Route.Record
            "recordings" -> Route.RecordedSongs
            "recent" -> Route.Recent
            "shared" -> if (a.isNullOrBlank()) Route.Home else Route.Shared(a)
            else -> Route.Home
        }
    }

    /** Inverse of [toRoute] for the routes that have a hash form. */
    fun toHash(route: Route): String {
        fun e(s: String) = DeepLinks.encode(s)
        return when (route) {
            Route.Home, Route.Auth, Route.Onboarding -> "#/"
            is Route.Search -> if (route.query.isBlank()) "#/search" else "#/search/${e(route.query)}"
            Route.Record -> "#/record"
            Route.ForYou -> "#/ai"
            Route.Library -> "#/library"
            is Route.Genre -> "#/genre/${e(route.name)}"
            is Route.Mood -> "#/mood/${e(route.mood)}/${e(route.label)}"
            is Route.Artist -> "#/artist/${e(route.name)}"
            is Route.Regional -> when {
                route.language.isNotBlank() -> "#/regional/${e(route.state)}/${e(route.language)}"
                route.state.isNotBlank() -> "#/regional/${e(route.state)}"
                else -> "#/regional"
            }
            is Route.HobbyPlaylist -> "#/hobby/${route.playlistId}"
            Route.HobbyInput -> "#/input"
            Route.HobbyReview -> "#/review"
            is Route.Mix -> "#/mix/${route.key}"
            Route.Liked -> "#/liked"
            Route.Downloads -> "#/downloads"
            is Route.UserPlaylist -> "#/playlist/${route.id}" + if (route.openAddSongs) "/add" else ""
            is Route.Shared -> "#/shared/${e(route.token)}"
            Route.Recent -> "#/recent"
            Route.Insights -> "#/insights"
            is Route.Recap -> "#/insights/${route.month}"
            Route.Notifications -> "#/notifications"
            Route.RecordReview -> "#/record"
            Route.RecordedSongs -> "#/recordings"
            Route.Profile -> "#/profile"
            Route.Settings -> "#/settings"
        }
    }
}
