package com.tunemate.app.ui.screens.mood

import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.screens.search.BandHeader
import com.tunemate.app.ui.screens.search.BrowseTrackRow
import com.tunemate.app.ui.screens.search.ListError
import com.tunemate.app.ui.screens.search.Loadable
import com.tunemate.app.ui.screens.search.PlayShuffleBar
import com.tunemate.app.ui.screens.search.entryViewModel
import com.tunemate.app.ui.screens.search.playContext
import com.tunemate.app.ui.screens.search.playList
import com.tunemate.app.ui.screens.search.rememberDownloadedIds
import com.tunemate.app.ui.screens.search.rememberPlayingInfo
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors

/*
 * One mood or activity (F-046). Songs come from /catalogue/mood/{mood}: a nearest-neighbour query
 * against that mood's target in the audio-feature space (the hobby-playlist engine), not a tag
 * lookup. Shown in the 4.5-hour display order (F-039). The eyebrow reads "Mood" when the label is
 * the mood itself, otherwise "Activity".
 */

internal class MoodViewModel(private val c: AppContainer) : ViewModel() {
    val tracks = Loadable<List<TrackOut>>(viewModelScope)
    private var current: String? = null

    fun open(mood: String) {
        if (mood == current && (tracks.value != null || tracks.loading)) return
        current = mood
        tracks.load {
            val list = c.api.moodTracks(mood, 50)
            c.likes.seed(list)
            DisplayOrder.order(list, "mood:$mood")
        }
    }
}

private fun moodIcon(mood: String): ImageVector = when (mood) {
    "energetic" -> Icons.Rounded.Bolt
    "uplifting" -> Icons.Rounded.SentimentSatisfied
    "calm" -> Icons.Rounded.Spa
    "focus" -> Icons.Rounded.Visibility
    "calm-creative" -> Icons.Rounded.Brush
    "melancholic" -> Icons.Rounded.Cloud
    "neutral" -> Icons.Rounded.MusicNote
    else -> Icons.Rounded.SelfImprovement
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoodScreen(route: Route.Mood) {
    val vm = entryViewModel("mood") { MoodViewModel(it) }
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current
    val playing by rememberPlayingInfo()
    val downloaded = rememberDownloadedIds()
    LaunchedEffect(route.mood) { vm.open(route.mood) }

    val label = route.label.ifBlank { route.mood }
    val isMood = com.tunemate.app.ui.screens.search.isMoodRoute(route.mood, label)
    val tracks = vm.tracks.value
    val error = vm.tracks.error
    val context = playContext("mood", route.mood)
    val list = tracks.orEmpty()
    val state = com.tunemate.app.ui.components.rememberRestoringLazyListState(
        ready = tracks != null, itemCount = list.size + 2, canLoadMore = false,
    )

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader(label)
        TunePullToRefreshBox(isRefreshing = vm.tracks.refreshing, onRefresh = { vm.tracks.refresh() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Spacing.x1, bottom = chrome.calculateBottomPadding() + Spacing.x6),
            ) {
                item(key = "band") {
                    BandHeader(
                        eyebrow = if (isMood) "Mood" else "Activity",
                        title = label,
                        subtitle = "Scored for the ${route.mood} profile" + (tracks?.let { " · ${it.size} songs" } ?: ""),
                        icon = moodIcon(route.mood),
                        seed = route.mood.hashCode().toLong(),
                    )
                }
                item(key = "actions") {
                    Column {
                        Spacer(Modifier.height(Spacing.x4))
                        PlayShuffleBar(
                            enabled = list.isNotEmpty(),
                            onPlay = { player.playList(list, context, shuffle = false, downloaded = downloaded, toast = toast) },
                            onShuffle = { player.playList(list, context, shuffle = true, downloaded = downloaded, toast = toast) },
                        )
                        Spacer(Modifier.height(Spacing.x3))
                    }
                }
                when {
                    tracks == null && error != null -> item(key = "err") {
                        ListError(error, onRetry = { vm.tracks.retry() })
                    }
                    tracks == null -> {
                        item(key = "scoring") {
                            Text(
                                "Scoring the catalogue…", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x2),
                            )
                        }
                        items(8, contentType = { "skeleton" }) { SkeletonTrackRow() }
                    }
                    tracks.isEmpty() -> item(key = "empty") {
                        EmptyState(
                            icon = moodIcon(route.mood),
                            title = "Nothing scored for this mood yet",
                            message = "Pull down to try again in a while.",
                        )
                    }
                    else -> itemsIndexed(tracks, key = { _, t -> "t:${t.id}" }) { i, t ->
                        BrowseTrackRow(t, i, tracks, context, playing, downloaded, Modifier.animateItem())
                    }
                }
            }
        }
    }
}
