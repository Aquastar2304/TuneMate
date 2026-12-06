package com.tunemate.app.ui.screens.artist

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonTrackRow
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
import com.tunemate.app.ui.theme.TuneShapes

/*
 * Artist (new screen). The backend has NO artist endpoint or artist table: /catalogue/search/all
 * returns artist names pulled off matching songs. So this page asks /catalogue/tracks?q=<name>
 * (which matches title or artist), walks the pages, and keeps only songs whose artist is exactly
 * this name (ignoring case). Real catalogue data only.
 */

private const val ARTIST_PAGE = 100
/** Upper bound on pages walked for one artist (a 'q' that also matches many titles). */
private const val ARTIST_MAX_PAGES = 6

internal class ArtistViewModel(private val c: AppContainer) : ViewModel() {
    val tracks = Loadable<List<TrackOut>>(viewModelScope)
    private var current: String? = null

    fun open(name: String) {
        if (name == current && (tracks.value != null || tracks.loading)) return
        current = name
        tracks.load { fetch(name) }
    }

    private suspend fun fetch(name: String): List<TrackOut> {
        val needle = name.trim()
        val out = LinkedHashMap<Long, TrackOut>()
        var offset = 0
        var pages = 0
        while (pages < ARTIST_MAX_PAGES) {
            val page = c.api.catalogueTracks(q = needle, sort = "title", playableOnly = false, limit = ARTIST_PAGE, offset = offset)
            page.tracks.filter { it.artist.trim().equals(needle, ignoreCase = true) }.forEach { out[it.id] = it }
            pages++
            offset += page.tracks.size
            if (page.tracks.isEmpty() || offset >= page.total) break
        }
        val list = out.values.sortedWith(compareByDescending<TrackOut> { it.canPlay }.thenBy { it.title.lowercase() })
        c.likes.seed(list)
        return list
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistScreen(route: Route.Artist) {
    val vm = entryViewModel("artist") { ArtistViewModel(it) }
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current
    val playing by rememberPlayingInfo()
    val downloaded = rememberDownloadedIds()
    LaunchedEffect(route.name) { vm.open(route.name) }

    val tracks = vm.tracks.value
    val error = vm.tracks.error
    val list = tracks.orEmpty()
    val state = com.tunemate.app.ui.components.rememberRestoringLazyListState(
        ready = tracks != null, itemCount = list.size + 2, canLoadMore = false,
    )
    val context = playContext("artist")
    val cover = list.firstOrNull { !it.coverUrl.isNullOrBlank() && !it.coverUrl.startsWith("data:") }?.coverUrl

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader(route.name)
        TunePullToRefreshBox(isRefreshing = vm.tracks.refreshing, onRefresh = { vm.tracks.refresh() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Spacing.x2, bottom = chrome.calculateBottomPadding() + Spacing.x6),
            ) {
                item(key = "hero") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
                        Artwork(cover, route.name.hashCode().toLong(), Modifier.size(176.dp), shape = TuneShapes.circle)
                        Spacer(Modifier.height(Spacing.x4))
                        Text(
                            route.name, style = MaterialTheme.typography.displaySmall, color = TuneColors.Navy,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(Spacing.x1))
                        if (tracks != null) {
                            Text(
                                if (tracks.size == 1) "1 song" else "${tracks.size} songs",
                                style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                            )
                        } else {
                            SkeletonBox(Modifier.size(width = 72.dp, height = 14.dp), TuneShapes.xs)
                        }
                        Spacer(Modifier.height(Spacing.x5))
                    }
                }
                item(key = "actions") {
                    Column {
                        PlayShuffleBar(
                            enabled = list.isNotEmpty(),
                            onPlay = { player.playList(list, context, shuffle = false, downloaded = downloaded, toast = toast) },
                            onShuffle = { player.playList(list, context, shuffle = true, downloaded = downloaded, toast = toast) },
                        )
                        Spacer(Modifier.height(Spacing.x3))
                    }
                }
                when {
                    tracks == null && error != null -> item(key = "err") { ListError(error, onRetry = { vm.tracks.retry() }) }
                    tracks == null -> items(8, contentType = { "skeleton" }) { SkeletonTrackRow() }
                    tracks.isEmpty() -> item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.PersonSearch,
                            title = "We couldn't find songs by this artist",
                            message = "Search for the name to see songs that mention it.",
                            actionLabel = "Search “${route.name}”",
                            onAction = { navigator.navigate(Route.Search(route.name.take(80))) },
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
