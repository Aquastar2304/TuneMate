package com.tunemate.app.ui

import androidx.compose.runtime.Composable
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.player.QueueSheet
import com.tunemate.app.ui.player.SleepTimerSheet
import com.tunemate.app.ui.screens.artist.ArtistScreen
import com.tunemate.app.ui.screens.auth.AuthScreen
import com.tunemate.app.ui.screens.downloads.DownloadsScreen
import com.tunemate.app.ui.screens.foryou.ForYouScreen
import com.tunemate.app.ui.screens.genre.GenreScreen
import com.tunemate.app.ui.screens.hobby.HobbyInputScreen
import com.tunemate.app.ui.screens.hobby.HobbyPlaylistScreen
import com.tunemate.app.ui.screens.hobby.HobbyReviewScreen
import com.tunemate.app.ui.screens.home.HomeScreen
import com.tunemate.app.ui.screens.insights.InsightsScreen
import com.tunemate.app.ui.screens.insights.RecapScreen
import com.tunemate.app.ui.screens.library.LibraryScreen
import com.tunemate.app.ui.screens.liked.LikedScreen
import com.tunemate.app.ui.screens.mix.MixScreen
import com.tunemate.app.ui.screens.mood.MoodScreen
import com.tunemate.app.ui.screens.notifications.NotificationsScreen
import com.tunemate.app.ui.screens.onboarding.OnboardingScreen
import com.tunemate.app.ui.screens.playlist.UserPlaylistScreen
import com.tunemate.app.ui.screens.profile.ProfileScreen
import com.tunemate.app.ui.screens.recent.RecentScreen
import com.tunemate.app.ui.screens.record.RecordReviewScreen
import com.tunemate.app.ui.screens.record.RecordScreen
import com.tunemate.app.ui.screens.recordings.RecordedSongsScreen
import com.tunemate.app.ui.screens.regional.RegionalScreen
import com.tunemate.app.ui.screens.search.SearchScreen
import com.tunemate.app.ui.screens.settings.SettingsScreen
import com.tunemate.app.ui.screens.shared.SharedPlaylistScreen
import com.tunemate.app.ui.sheets.AddToPlaylistSheet
import com.tunemate.app.ui.sheets.TrackActionsSheet
import com.tunemate.app.ui.sheets.WhySongSheet

/** One `when` from route to screen. Feature agents edit only their own screen files. */
@Composable
fun ScreenContent(route: Route) {
    when (route) {
        Route.Auth -> AuthScreen()
        Route.Onboarding -> OnboardingScreen()
        Route.Home -> HomeScreen()
        is Route.Search -> SearchScreen(route)
        Route.Record -> RecordScreen()
        Route.ForYou -> ForYouScreen()
        Route.Library -> LibraryScreen()
        is Route.Genre -> GenreScreen(route)
        is Route.Mood -> MoodScreen(route)
        is Route.Artist -> ArtistScreen(route)
        is Route.Regional -> RegionalScreen(route)
        is Route.HobbyPlaylist -> HobbyPlaylistScreen(route)
        Route.HobbyInput -> HobbyInputScreen()
        Route.HobbyReview -> HobbyReviewScreen()
        is Route.Mix -> MixScreen(route)
        Route.Liked -> LikedScreen()
        Route.Downloads -> DownloadsScreen()
        is Route.UserPlaylist -> UserPlaylistScreen(route)
        is Route.Shared -> SharedPlaylistScreen(route)
        Route.Recent -> RecentScreen()
        Route.Insights -> InsightsScreen()
        is Route.Recap -> RecapScreen(route)
        Route.Notifications -> NotificationsScreen()
        Route.RecordReview -> RecordReviewScreen()
        Route.RecordedSongs -> RecordedSongsScreen()
        Route.Profile -> ProfileScreen()
        Route.Settings -> SettingsScreen()
    }
}

/** Content of each sheet overlay (dialogs are drawn by OverlayHost; the full player by AppScaffold). */
@Composable
fun OverlayContent(overlay: Overlay, dismiss: () -> Unit) {
    when (overlay) {
        Overlay.Queue -> QueueSheet(dismiss)
        Overlay.SleepTimer -> SleepTimerSheet(dismiss)
        is Overlay.AddToPlaylist -> AddToPlaylistSheet(overlay.trackIds, dismiss)
        is Overlay.WhySong -> WhySongSheet(overlay.track, overlay.mixKey, dismiss)
        is Overlay.TrackActions -> TrackActionsSheet(overlay.track, overlay.context, dismiss)
        is Overlay.Sheet -> overlay.content(dismiss)
        Overlay.FullPlayer, is Overlay.Dialog -> Unit
    }
}
