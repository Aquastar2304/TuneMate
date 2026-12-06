package com.tunemate.app.ui.screens.recent

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunemate.app.AppContainer
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SkeletonList
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.screens.home.TuneRefreshBox
import com.tunemate.app.ui.screens.home.rememberPlayingTrack
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecentUiState(
    val tracks: List<TrackOut>? = null,
    /** False when personalisation is off (history is not recorded): explains an empty list. */
    val historyOn: Boolean = true,
    val refreshing: Boolean = false,
    val error: ApiException? = null,
)

class RecentViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(RecentUiState())
    val state: StateFlow<RecentUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        load(false)
    }

    fun refresh() = load(true)

    /** Every visit shows the newest plays (the list is never cached by the API client). */
    fun onEnter() = load(false)

    private fun load(userAction: Boolean) {
        if (job?.isActive == true) return
        _state.update { it.copy(refreshing = userAction && it.tracks != null, error = null) }
        job = viewModelScope.launch {
            try {
                val tracks = container.api.recent(50)
                container.likes.seed(tracks)
                val historyOn = if (tracks.isEmpty()) {
                    try {
                        container.api.preferences().personalisationEffective
                    } catch (_: ApiException) {
                        true
                    }
                } else true
                _state.update { it.copy(tracks = tracks, historyOn = historyOn, refreshing = false, error = null) }
            } catch (e: ApiException) {
                _state.update { it.copy(refreshing = false, error = if (it.tracks == null) e else null) }
            }
        }
    }
}

/**
 * Recently played (new screen, F-037 note): GET /library/recent?limit=50, newest first, kept in the
 * server's order (never display-shuffled). Each row shows how long ago it played; playing a row
 * continues through the list with context "recent".
 */
@Composable
fun RecentScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val chrome = LocalChromePadding.current
    val session by container.session.state.collectAsState()
    val uid = (session as? SessionState.SignedIn)?.session?.userId ?: 0L
    val vm: RecentViewModel = viewModel(key = "recent:$uid") { RecentViewModel(container) }
    val state by vm.state.collectAsState()
    val playing by rememberPlayingTrack()
    val downloads by container.downloads.items.collectAsState()
    val downloadedIds = downloads.map { it.track.id }.toSet()
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { vm.onEnter() }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Recently played")
        TuneRefreshBox(refreshing = state.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize(), insetIndicator = false) {
            val tracks = state.tracks
            val error = state.error
            when {
                error != null && tracks == null -> ErrorState(error.message, onRetry = vm::refresh, offline = error.isOffline)
                tracks == null -> SkeletonList(rows = 8, modifier = Modifier.padding(top = Spacing.x2))
                tracks.isEmpty() -> LazyColumn(Modifier.fillMaxSize()) {
                    // A scrollable empty state, so pull to refresh still works.
                    item {
                        if (state.historyOn) {
                            EmptyState(
                                icon = Icons.Rounded.History,
                                title = "Nothing played yet",
                                message = "Songs you play show up here, newest first.",
                                actionLabel = "Find something to play",
                                onAction = { navigator.navigate(Route.Search()) },
                            )
                        } else {
                            EmptyState(
                                icon = Icons.Rounded.History,
                                title = "Listening history is off",
                                message = "Personalisation is off, so TuneMate doesn't keep what you play. You can turn it on in Settings.",
                                actionLabel = "Open settings",
                                onAction = { navigator.navigate(Route.Settings) },
                            )
                        }
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x4),
                ) {
                    item(key = "actions") {
                        val playable = tracks.filter { it.canPlay || it.id in downloadedIds }
                        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x2)) {
                            Text(
                                "${tracks.size} ${if (tracks.size == 1) "song" else "songs"} · newest first",
                                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                            )
                            Spacer(Modifier.height(Spacing.x3))
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.x2)) {
                                PrimaryButton(
                                    "Play", icon = Icons.Rounded.PlayArrow, enabled = playable.isNotEmpty(),
                                    onClick = { player.playTracks(playable, 0, "recent") },
                                )
                                SecondaryButton(
                                    "Shuffle", icon = Icons.Rounded.Shuffle, enabled = playable.isNotEmpty(),
                                    onClick = { player.playTracks(playable, playable.indices.random(), "recent", shuffle = true) },
                                )
                            }
                        }
                    }
                    itemsIndexed(tracks, key = { i, t -> "${t.id}:$i" }) { i, track ->
                        val ago = Format.relative(track.playedAt)
                        TrackRow(
                            track = track,
                            onClick = { player.playTracks(tracks, i, "recent") },
                            isCurrent = playing.first == track.id,
                            isPlaying = playing.second,
                            showLike = true,
                            downloaded = track.id in downloadedIds,
                            meta = if (track.canPlay || track.id in downloadedIds) listOf(track.artist, ago).filter { it.isNotBlank() }.joinToString(" · ") else null,
                            onMore = { navigator.openOverlay(Overlay.TrackActions(track, "recent")) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}
