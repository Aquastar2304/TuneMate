package com.tunemate.app.ui.screens.search

import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.GenreOut
import com.tunemate.app.core.net.SearchResults
import com.tunemate.app.core.net.TagCount
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.ArtistCard
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.BrowseTile
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.HorizontalRail
import com.tunemate.app.ui.components.SectionHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonCard
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.SquareCard
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Search tab (F-042, F-043, F-044, F-048).
 *   empty query  -> Browse: Regional by language, Music of India, Moods, Activities, Genres
 *   query        -> grouped results: artists, genres, your playlists, then the paged catalogue
 *                   (sort + playable filter, load more on scroll)
 * Typing is debounced 260 ms and written with navigator.replaceTop(Route.Search(q)), so it adds no
 * back-stack entries and Back leaves Search in one step.
 */

private const val SEARCH_PAGE = 50
private const val MAX_QUERY = 80
private const val DEBOUNCE_MS = 260L

internal class SearchViewModel(private val c: AppContainer) : ViewModel() {
    var query by mutableStateOf("")
        private set
    var sort by mutableStateOf("recent")
        private set
    var playableOnly by mutableStateOf(true)
        private set

    val results = PagedTracks(viewModelScope) { c.likes.seed(it) }
    val also = Loadable<SearchResults>(viewModelScope)

    val genres = Loadable<List<GenreOut>>(viewModelScope)
    val languages = Loadable<List<TagCount>>(viewModelScope)
    val languageSongs = Loadable<List<TrackOut>>(viewModelScope)
    var pickedLanguage by mutableStateOf<String?>(null)
        private set
    var natives by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    private var browseStarted = false
    private var lastKey: String? = null
    private var lastAlsoQuery: String? = null

    fun submitQuery(raw: String) {
        query = raw.trim()
        if (query.isEmpty()) {
            results.clear()
            also.clear()
            lastKey = null
            lastAlsoQuery = null
            ensureBrowse()
        } else {
            runSearch()
        }
    }

    fun changeSort(value: String) {
        if (value == sort) return
        sort = value
        runSearch()
    }

    fun changePlayable(on: Boolean) {
        playableOnly = on
        runSearch()
    }

    private fun runSearch() {
        val q = query
        if (q.isEmpty()) return
        val s = sort
        val p = playableOnly
        val key = "$q|$s|$p"
        if (key == lastKey) return
        lastKey = key
        results.start({ offset -> c.api.catalogueTracks(q = q, sort = s, playableOnly = p, limit = SEARCH_PAGE, offset = offset) })
        if (lastAlsoQuery != q) {
            lastAlsoQuery = q
            // Artists, genres and your playlists for 2+ characters (searchAll needs 1-80).
            if (q.length >= 2) also.load { c.api.searchAll(q, 20) } else also.clear()
        }
    }

    fun refreshSearch() {
        results.refresh()
        if (query.length >= 2) also.refresh()
    }

    fun ensureBrowse() {
        if (browseStarted) return
        browseStarted = true
        genres.load { c.api.genres(playableOnly = true, minimum = 5) }
        loadLanguages()
    }

    private fun loadLanguages() {
        languages.load {
            val overview = c.api.regionalOverview()
            // Real languages first; "Instrumental (no lyrics)" (zxx) last.
            val langs = overview.languages.filter { it.tracks > 0 }.sortedBy { if (it.key == "zxx") 1 else 0 }
            if (natives.isEmpty()) {
                natives = runCatching { c.reference.get() }.getOrNull()?.languages.orEmpty()
                    .mapNotNull { o -> val code = o.code ?: o.key; val n = o.native; if (code != null && !n.isNullOrBlank()) code to n else null }
                    .toMap()
            }
            val keep = pickedLanguage
            if (keep == null || langs.none { it.key == keep }) langs.firstOrNull()?.key?.let { pickLanguage(it) }
            else if (languageSongs.value == null && !languageSongs.loading) pickLanguage(keep, force = true)
            langs
        }
    }

    fun pickLanguage(key: String, force: Boolean = false) {
        if (key == pickedLanguage && !force && (languageSongs.value != null || languageSongs.loading)) return
        pickedLanguage = key
        languageSongs.load {
            val page = c.api.regionalTracks(language = key, limit = 20)
            c.likes.seed(page.tracks)
            DisplayOrder.order(page.tracks.filter { it.canPlay }, "browse:$key")
        }
    }

    fun refreshBrowse() {
        browseStarted = true
        if (genres.value != null) genres.refresh() else genres.load { c.api.genres(playableOnly = true, minimum = 5) }
        if (languages.value != null) languages.refresh() else loadLanguages()
        if (languageSongs.value != null) languageSongs.refresh()
    }
}

@Composable
fun SearchScreen(route: Route.Search) {
    val vm = entryViewModel("search") { SearchViewModel(it) }
    val navigator = LocalNavigator.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var text by rememberSaveable { mutableStateOf(route.query) }
    var typed by remember { mutableStateOf(false) }

    // The route is the truth: Back to this entry or a link shows its words again.
    LaunchedEffect(route.query) {
        if (!typed && text.trim() != route.query) text = route.query
        vm.submitQuery(route.query)
    }
    // Debounced write of what is typed into the route (no new history entries).
    LaunchedEffect(text) {
        if (!typed) return@LaunchedEffect
        delay(DEBOUNCE_MS)
        typed = false
        navigator.replaceTop(Route.Search(text.trim()))
    }

    val browseState = rememberLazyListState()
    val resultsState = rememberLazyListState()
    val showingResults = route.query.isNotBlank()

    val showingResultsNow by rememberUpdatedState(showingResults)
    LaunchedEffect(Unit) {
        navigator.reselect.collect { tab ->
            if (tab == Tab.Search) {
                val state = if (showingResultsNow) resultsState else browseState
                if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) focusRequester.requestFocus()
                else scope.launch { state.animateScrollToItem(0) }
            }
        }
    }
    // Scrolling the page puts the keyboard away so results are not covered.
    val activeState = if (showingResults) resultsState else browseState
    LaunchedEffect(activeState.isScrollInProgress) {
        if (activeState.isScrollInProgress) focusManager.clearFocus()
    }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = Spacing.gutter)) {
            Spacer(Modifier.height(Spacing.x3))
            Text("Search", style = MaterialTheme.typography.displaySmall, color = TuneColors.Navy)
            Spacer(Modifier.height(Spacing.x3))
            SearchField(
                value = text,
                onValueChange = { typed = true; text = it.take(MAX_QUERY) },
                onSearch = {
                    keyboard?.hide()
                    typed = false
                    navigator.replaceTop(Route.Search(text.trim()))
                },
                onClear = {
                    typed = false
                    text = ""
                    navigator.replaceTop(Route.Search(""))
                    focusRequester.requestFocus()
                },
                focusRequester = focusRequester,
            )
            Spacer(Modifier.height(Spacing.x3))
        }
        AnimatedContent(
            targetState = showingResults,
            transitionSpec = { fadeIn(tween(Motion.SHORT)) togetherWith fadeOut(tween(Motion.MICRO)) },
            label = "search-mode",
            modifier = Modifier.fillMaxSize(),
        ) { results ->
            if (results) SearchResultsList(vm, resultsState) else BrowseList(vm, browseState)
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TuneColors.Navy),
        cursorBrush = SolidColor(TuneColors.Navy),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(TuneShapes.md)
                    .background(TuneColors.SurfaceDim)
                    .padding(start = Spacing.x4, end = Spacing.x1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.x3))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text("Songs, artists or genres", style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextPlaceholder, maxLines = 1)
                    }
                    inner()
                }
                AnimatedVisibility(value.isNotEmpty(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                    TuneIconButton(Icons.Rounded.Close, "Clear search", onClick = onClear, size = 44.dp, iconSize = 20.dp)
                }
            }
        },
    )
}

// ================================================================================== browse

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseList(vm: SearchViewModel, state: LazyListState) {
    val navigator = LocalNavigator.current
    val chrome = LocalChromePadding.current
    val refreshing = vm.genres.refreshing || vm.languages.refreshing
    LaunchedEffect(Unit) { vm.ensureBrowse() }

    TunePullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refreshBrowse() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Spacing.x2, bottom = chrome.calculateBottomPadding() + Spacing.x6),
        ) {
            // ---- Regional by language
            item(key = "regional") { RegionalByLanguage(vm) }

            // ---- Music of India banner
            item(key = "india") {
                IndiaBanner(onClick = { navigator.navigate(Route.Regional()) }, modifier = Modifier.padding(top = Spacing.x6))
            }

            // ---- Moods
            item(key = "moods-h") { GridHeader("Moods") }
            items(BrowseMoods.chunked(2), key = { "m:" + it.first().id }) { pair ->
                TileRow(pair.map { m -> m.label to { navigator.navigate(Route.Mood(m.id, m.label)) } })
            }

            // ---- Activities
            item(key = "acts-h") { GridHeader("Activities", "Each one plays a mood") }
            items(BrowseActivities.chunked(2), key = { "a:" + it.first().id }) { pair ->
                TileRow(pair.map { a -> a.label to { navigator.navigate(Route.Mood(a.mood, a.label)) } })
            }

            // ---- Genres (from the catalogue itself)
            item(key = "genres-h") { GridHeader("Genres") }
            val genres = vm.genres.value
            val genresError = vm.genres.error
            when {
                genres == null && genresError != null -> item(key = "genres-err") {
                    InlineError(genresError, onRetry = { vm.genres.retry() })
                }
                genres == null -> items(3, key = { "gs:$it" }) { TileSkeletonRow() }
                genres.isEmpty() -> item(key = "genres-empty") {
                    Text(
                        "No genres yet.", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = Spacing.gutter),
                    )
                }
                else -> items(genres.chunked(2), key = { "g:" + it.first().genre }) { pair ->
                    TileRow(pair.map { g -> com.tunemate.app.core.data.Format.genreLabel(g.genre) to { navigator.navigate(Route.Genre(g.genre)) } }, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun GridHeader(title: String, subtitle: String? = null) {
    SectionHeader(title, Modifier.padding(top = Spacing.section, bottom = Spacing.headerToContent), subtitle = subtitle)
}

@Composable
private fun TileRow(tiles: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.gridGap / 2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap),
    ) {
        tiles.forEach { (title, onClick) -> BrowseTile(title, onClick, Modifier.weight(1f)) }
        if (tiles.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun TileSkeletonRow() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.gridGap / 2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap),
    ) {
        SkeletonBox(Modifier.weight(1f).height(96.dp), TuneShapes.md)
        SkeletonBox(Modifier.weight(1f).height(96.dp), TuneShapes.md)
    }
}

@Composable
private fun IndiaBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.gutter)
            .pressScale(interaction)
            .clip(TuneShapes.lg)
            .background(TuneColors.Fill)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
            .padding(Spacing.x5),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Music of India", style = MaterialTheme.typography.titleLarge, color = TuneColors.OnNavy)
            Text(BrowseLines.line("regionalPage"), style = MaterialTheme.typography.bodySmall, color = TuneColors.OnNavyMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Spacing.x3))
        Box(Modifier.size(44.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Language, null, tint = TuneColors.Navy)
        }
    }
}

/** Languages that have songs, and the picked language's songs; both rows scroll sideways. */
@Composable
private fun RegionalByLanguage(vm: SearchViewModel) {
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val languages = vm.languages.value
    val error = vm.languages.error

    // Hidden when the catalogue has no regional languages (web behaviour).
    if (languages != null && languages.isEmpty()) return

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        val picked = vm.pickedLanguage
        SectionHeader(
            "Regional",
            Modifier.padding(top = Spacing.x2, bottom = Spacing.headerToContent),
            subtitle = BrowseLines.line("browseRegional"),
            onSeeAll = if (picked != null) ({ navigator.navigate(Route.Regional("", picked)) }) else null,
        )
        when {
            languages == null && error != null -> InlineError(error, onRetry = { vm.languages.retry() })
            languages == null -> HorizontalRail { items(5) { SkeletonBox(Modifier.size(132.dp, 56.dp), TuneShapes.md) } }
            else -> HorizontalRail {
                items(languages, key = { it.key }) { lang ->
                    LanguageTile(
                        label = lang.label.ifBlank { lang.key },
                        native = vm.natives[lang.key],
                        selected = lang.key == picked,
                        onClick = { vm.pickLanguage(lang.key) },
                    )
                }
            }
        }
        if (languages != null) {
            Spacer(Modifier.height(Spacing.x4))
            val songs = vm.languageSongs.value
            val songsError = vm.languageSongs.error
            val name = languages.firstOrNull { it.key == picked }?.label.orEmpty()
            when {
                songs == null && songsError != null -> InlineError(songsError, onRetry = { vm.languageSongs.retry() })
                songs == null -> HorizontalRail { items(4) { SkeletonCard(132.dp) } }
                songs.isEmpty() -> Text(
                    "No playable songs in $name yet.", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Spacing.gutter),
                )
                else -> HorizontalRail {
                    itemsIndexed(songs, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, t ->
                        SongCard(t, onClick = { player.playTracks(songs, i, playContext("regional", "lang-$picked")) }, modifier = Modifier.animateItem())
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageTile(label: String, native: String?, selected: Boolean, onClick: () -> Unit) {
    val (fill, text) = tileColors(label)
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .height(56.dp)
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .background(fill)
            // The ring contrasts with the tile: a navy ring vanished on navy tiles (QA screens D10).
            .then(
                if (selected) Modifier.border(BorderStroke(3.dp, if (fill.luminance() < 0.3f) TuneColors.Cream else TuneColors.Navy), TuneShapes.md)
                else Modifier,
            )
            .clickable(interaction, androidx.compose.material3.ripple(), role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = Spacing.x4),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Icon(Icons.Rounded.Check, null, tint = text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label, style = MaterialTheme.typography.titleMedium, color = text, maxLines = 1)
        }
        if (!native.isNullOrBlank() && native != label) {
            Text(native, style = MaterialTheme.typography.labelMedium, color = text.copy(alpha = 0.85f), maxLines = 1)
        }
    }
}

@Composable
private fun SongCard(track: TrackOut, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.width(132.dp).pressScale(interaction).clickable(interaction, null, onClick = onClick)) {
        Box {
            Artwork(track.coverUrl, track.id, Modifier.size(132.dp), style = track.styles.firstOrNull(), shape = TuneShapes.md)
            Box(
                Modifier.align(Alignment.BottomEnd).padding(Spacing.x2).size(32.dp).clip(TuneShapes.circle).background(TuneColors.Cream),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, "Play ${track.title}", tint = TuneColors.Navy, modifier = Modifier.size(18.dp)) }
        }
        Spacer(Modifier.height(Spacing.x2))
        Text(track.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(track.artist, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ================================================================================== results

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchResultsList(vm: SearchViewModel, state: LazyListState) {
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current
    val playing by rememberPlayingInfo()
    val downloaded = rememberDownloadedIds()
    val list = vm.results
    val tracks = list.tracks
    val context = playContext("search")
    val also = vm.also.value

    LoadMoreEffect(state, enabled = list.hasMore && !list.loading && list.error == null) { list.loadMore() }

    TunePullToRefreshBox(isRefreshing = list.refreshing, onRefresh = { vm.refreshSearch() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = Spacing.x1, bottom = chrome.calculateBottomPadding() + Spacing.x6),
        ) {
            item(key = "title") {
                Text(
                    "Results for “${vm.query}”",
                    style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Spacing.gutter).padding(bottom = Spacing.x2),
                )
            }

            // ---- Artists (distinct names off the matching songs; no artist table exists)
            if (also != null && also.artists.isNotEmpty()) {
                item(key = "artists") {
                    Column(Modifier.animateItem()) {
                        SectionHeader("Artists", Modifier.padding(top = Spacing.x3, bottom = Spacing.headerToContent))
                        HorizontalRail {
                            items(also.artists, key = { it }) { name ->
                                ArtistCard(name, onClick = { navigator.navigate(Route.Artist(name)) }, size = 96.dp)
                            }
                        }
                    }
                }
            }
            // ---- Genres
            if (also != null && also.genres.isNotEmpty()) {
                item(key = "genres") {
                    Column(Modifier.animateItem()) {
                        SectionHeader("Genres", Modifier.padding(top = Spacing.x5, bottom = Spacing.headerToContent))
                        HorizontalRail {
                            items(also.genres, key = { it }) { g ->
                                TuneChip(g, selected = false, onClick = { navigator.navigate(Route.Genre(g)) })
                            }
                        }
                    }
                }
            }
            // ---- Your playlists
            if (also != null && also.playlists.isNotEmpty()) {
                item(key = "playlists") {
                    Column(Modifier.animateItem()) {
                        SectionHeader("Your playlists", Modifier.padding(top = Spacing.x5, bottom = Spacing.headerToContent))
                        HorizontalRail {
                            items(also.playlists, key = { it.id }) { p ->
                                SquareCard(
                                    title = p.name, coverUrl = p.coverUrl, seedId = p.id,
                                    onClick = { navigator.navigate(Route.UserPlaylist(p.id)) },
                                    subtitle = if (p.trackCount == 1) "1 song" else "${p.trackCount} songs",
                                    size = 120.dp,
                                )
                            }
                        }
                    }
                }
            }

            // ---- Songs
            item(key = "songs-h") {
                SectionHeader(
                    "Songs",
                    Modifier.padding(top = Spacing.x5, bottom = Spacing.x2),
                    subtitle = if (list.loaded) (if (list.total == 1) "1 song" else "${list.total} songs") else null,
                )
            }
            item(key = "songs-tools") {
                Column {
                    SortFilterRow(vm.sort, vm.playableOnly, onSort = vm::changeSort, onPlayable = vm::changePlayable)
                    AnimatedVisibility(tracks.isNotEmpty()) {
                        PlayShuffleBar(
                            enabled = tracks.isNotEmpty(),
                            onPlay = { player.playList(tracks, context, shuffle = false, downloaded = downloaded, toast = toast) },
                            onShuffle = { player.playList(tracks, context, shuffle = true, downloaded = downloaded, toast = toast) },
                            modifier = Modifier.padding(top = Spacing.x3),
                        )
                    }
                    Spacer(Modifier.height(Spacing.x2))
                }
            }

            val error = list.error
            when {
                tracks.isEmpty() && error != null -> item(key = "err") { ListError(error, onRetry = { list.retry() }) }
                tracks.isEmpty() && (list.loading || !list.loaded) -> items(8, key = { "sk:$it" }, contentType = { "skeleton" }) { SkeletonTrackRow() }
                tracks.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = "No matches for “${vm.query}”",
                        message = if (vm.playableOnly) "Try other words, or include records without audio." else "Try other words, or clear the search to browse.",
                        actionLabel = if (vm.playableOnly) "Include no-audio records" else "Clear search",
                        onAction = {
                            if (vm.playableOnly) vm.changePlayable(false) else navigator.replaceTop(Route.Search(""))
                        },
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
