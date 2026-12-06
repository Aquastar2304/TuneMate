package com.tunemate.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.navigation.LocalEntryId
import com.tunemate.app.navigation.Route

/**
 * System bar rules (QA nav D3, screens D4/D5/D6):
 * - Screens whose top is drawn on paper get a paper scrim under the status bar, so scrolled
 *   content (rows, a playlist's back/share icons) never sits under the clock.
 * - Screens with a navy band at the top (Mix, Liked, Downloads, Recap...) draw no scrim; while
 *   the band is on screen they call [LightStatusBarIcons] so the icons turn light.
 * - The bottom chrome (mini player, pill bar, system navigation bar) always has a paper fade
 *   behind it, so rows never show beside the pill or under 3-button navigation icons.
 */
object SystemBars {
    /** Scrim colour: the top of the page gradient, so the strip under the clock blends in. */
    @Suppress("UNUSED_PARAMETER")
    fun scrimColor(route: Route): Color = com.tunemate.app.ui.theme.Backdrop.Top

    /** Entry ids that currently show a dark band under the status bar. */
    internal val lightIconEntries = mutableStateListOf<Long>()

    /** Whether [route]'s top is plain paper (gets the status bar scrim). */
    fun paperTop(route: Route): Boolean = when (route) {
        Route.Home, is Route.Search, Route.Record, Route.ForYou, Route.Library,
        is Route.Genre, is Route.Mood, is Route.Artist, is Route.Regional,
        Route.HobbyInput, Route.HobbyReview, is Route.UserPlaylist,
        Route.Recent, Route.Insights, Route.Notifications,
        Route.RecordReview, Route.RecordedSongs, Route.Profile, Route.Settings,
        // Navy band at the top, paper below: the scrim shows once the band scrolled away
        // (AppScaffold skips it while the band asks for light icons).
        Route.Liked, Route.Downloads,
        -> true
        else -> false
    }
}

/** Light status bar icons while this composable is in the composition and [enabled]. */
@Composable
fun LightStatusBarIcons(enabled: Boolean = true) {
    val id = LocalEntryId.current
    DisposableEffect(id, enabled) {
        if (enabled) SystemBars.lightIconEntries.add(id)
        onDispose { if (enabled) SystemBars.lightIconEntries.remove(id) }
    }
}
