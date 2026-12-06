package com.tunemate.app.ui.screens.genre

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.GenreOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.HorizontalRail
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.screens.search.BandHeader
import com.tunemate.app.ui.screens.search.BrowseTrackRow
import com.tunemate.app.ui.screens.search.ListError
import com.tunemate.app.ui.screens.search.Loadable
import com.tunemate.app.ui.screens.search.LoadMoreEffect
import com.tunemate.app.ui.screens.search.PagedFooter
import com.tunemate.app.ui.screens.search.PagedTracks
import com.tunemate.app.ui.screens.search.PlayShuffleBar
import com.tunemate.app.ui.screens.search.SortFilterRow
import com.tunemate.app.ui.screens.search.entryViewModel
import com.tunemate.app.ui.screens.search.playContext
import com.tunemate.app.ui.screens.search.playList
import com.tunemate.app.ui.screens.search.rememberDownloadedIds
import com.tunemate.app.ui.screens.search.rememberPlayingInfo
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import androidx.compose.ui.unit.dp

/*
 * One genre's songs (F-045, F-047): header band in the genre's tile colour, a chips row of real
 * genres (playable only, at least 12 songs) to hop between genres, sort + playable filter,
 * Play / Shuffle, and the catalogue paged 50 at a time (load more on scroll).
 * Hopping genres replaces this entry (navigator.replaceTop), so Back still leaves in one step.
 */

private const val GENRE_PAGE = 50

internal class GenreViewModel(private val c: AppContainer) : ViewModel() {
    var genre by mutableStateOf("")
        private set
    var sort by mutableStateOf("recent")
        private set
    var playableOnly by mutableStateOf(true)
        private set

    val list = PagedTracks(viewModelScope) { c.likes.seed(it) }
    val genres = Loadable<List<GenreOut>>(viewModelScope)
    private var lastKey: String? = null

    fun open(name: String) {
        genre = name
        if (genres.value == null && !genres.loading) genres.load { c.api.genres(playableOnly = true, minimum = 12) }
        run()
    }

    fun changeSort(value: String) { sort = value; run() }

    fun changePlayable(on: Boolean) { playableOnly = on; run() }

    fun refresh() {
        list.refresh()
        if (genres.value != null) genres.refresh() else genres.retry()
    }

    private fun run() {
        val g = genre
        val s = sort
        val p = playableOnly
        val key = "$g|$s|$p"
        if (key == lastKey) return
        lastKey = key
        list.start({ offset -> c.api.catalogueTracks(genre = g, sort = s, playableOnly = p, limit = GENRE_PAGE, offset = offset) })
    }
}

private fun pretty(name: String): String = com.tunemate.app.core.data.Format.genreLabel(name)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenreScreen(route: Route.Genre) {
    val vm = entryViewModel("genre") { GenreViewModel(it) }
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current
    val playing by rememberPlayingInfo()
    val downloaded = rememberDownloadedIds()
    LaunchedEffect(route.name) { vm.open(route.name) }

    val list = vm.list
    val tracks = list.tracks
    // Keeps the scroll position across process death (QA nav D2).
    val state = com.tunemate.app.ui.components.rememberRestoringLazyListState(
        ready = list.loaded && tracks.isNotEmpty(), itemCount = tracks.size, canLoadMore = list.hasMore && list.error == null,
    )
    val context = playContext("genre", route.name)
    val title = pretty(route.name)

    LoadMoreEffect(state, enabled = list.hasMore && !list.loading && list.error == null) { list.loadMore() }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader(title)
        TunePullToRefreshBox(isRefreshing = list.refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Spacing.x1, bottom = chrome.calculateBottomPadding() + Spacing.x6),
            ) {
                item(key = "band") {
                    BandHeader(
                        eyebrow = "Genre",
                        title = title,
                        subtitle = when {
                            !list.loaded -> null
                            list.total == 1 -> "1 song"
                            else -> "${list.total} songs"
                        },
                    )
                }
                item(key = "chips") {
                    val genres = vm.genres.value
                    Column {
                        Spacer(Modifier.height(Spacing.x4))
                        when {
                            genres == null && vm.genres.loading -> HorizontalRail {
                                items(5) { SkeletonBox(Modifier.size(width = 88.dp, height = 36.dp), TuneShapes.pill) }
                            }
                            !genres.isNullOrEmpty() -> HorizontalRail {
                                // The current genre is always offered, even under the 12-song bar.
                                val names = (listOf(route.name) + genres.map { it.genre }).distinct()
                                items(names, key = { it }) { g ->
                                    TuneChip(
                                        pretty(g), selected = g == route.name,
                                        onClick = { if (g != route.name) navigator.replaceTop(Route.Genre(g)) },
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "tools") {
                    Column {
                        Spacer(Modifier.height(Spacing.x3))
                        SortFilterRow(vm.sort, vm.playableOnly, onSort = vm::changeSort, onPlayable = vm::changePlayable)
                        Spacer(Modifier.height(Spacing.x4))
                        PlayShuffleBar(
                            enabled = tracks.isNotEmpty(),
                            onPlay = { player.playList(tracks, context, shuffle = false, downloaded = downloaded, toast = toast) },
                            onShuffle = { player.playList(tracks, context, shuffle = true, downloaded = downloaded, toast = toast) },
                        )
                        Spacer(Modifier.height(Spacing.x3))
                    }
                }

                val error = list.error
                when {
                    tracks.isEmpty() && error != null -> item(key = "err") { ListError(error, onRetry = { list.retry() }) }
                    tracks.isEmpty() && (list.loading || !list.loaded) -> items(8, key = { "sk:$it" }, contentType = { "skeleton" }) { SkeletonTrackRow() }
                    tracks.isEmpty() -> item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.LibraryMusic,
                            title = "No songs in this genre yet",
                            message = if (vm.playableOnly) "Records without audio are hidden." else "Try another genre.",
                            actionLabel = if (vm.playableOnly) "Include no-audio records" else null,
                            onAction = if (vm.playableOnly) ({ vm.changePlayable(false) }) else null,
                        )
                    }
                    else -> {
                        itemsIndexed(tracks, key = { _, t -> "t:${t.id}" }) { i, t ->
                            BrowseTrackRow(t, i, tracks, context, playing, downloaded, Modifier.animateItem())
                        }
                        item(key = "footer") { PagedFooter(list) }
                    }
                }
            }
        }
    }
}
