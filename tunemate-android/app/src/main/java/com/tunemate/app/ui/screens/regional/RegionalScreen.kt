package com.tunemate.app.ui.screens.regional

import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.RegionCount
import com.tunemate.app.core.net.RegionalOverview
import com.tunemate.app.core.net.RegionalSection
import com.tunemate.app.core.net.TagCount
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.offline.DownloadResult
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.HorizontalRail
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SectionHeader
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.SquareCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.search.BandHeader
import com.tunemate.app.ui.screens.search.BrowseLines
import com.tunemate.app.ui.screens.search.BrowseTrackRow
import com.tunemate.app.ui.screens.search.InlineError
import com.tunemate.app.ui.screens.search.ListError
import com.tunemate.app.ui.screens.search.Loadable
import com.tunemate.app.ui.screens.search.LoadMoreEffect
import com.tunemate.app.ui.screens.search.PagedFooter
import com.tunemate.app.ui.screens.search.PagedTracks
import com.tunemate.app.ui.screens.search.PlayShuffleBar
import com.tunemate.app.ui.screens.search.entryViewModel
import com.tunemate.app.ui.screens.search.playContext
import com.tunemate.app.ui.screens.search.playList
import com.tunemate.app.ui.screens.search.rememberDownloadedIds
import com.tunemate.app.ui.screens.search.rememberPlayingInfo
import com.tunemate.app.ui.screens.search.toApiException
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Music of India (F-051, F-052, F-053).
 *   Route.Regional()                 overview: search (songs, artists and state names), language
 *                                    and style chips, "Picked for you" sections, states grid, songs
 *   Route.Regional(state)            one state: facet chips counted within that state, songs
 *   Route.Regional(state, language)  a language filter; choosing a language is a history step
 * Style and the search box are entry state. Browsing uses the 4.5-hour display order per page;
 * search keeps the server order. A state with no songs goes back to the India page. No credits
 * section and no source links (the licence credit stays with the song in the player).
 */

private const val REGIONAL_PAGE = 40
private const val REGIONAL_DEBOUNCE_MS = 250L

internal class RegionalViewModel(private val c: AppContainer) : ViewModel() {
    val overview = Loadable<RegionalOverview>(viewModelScope)
    val facets = Loadable<RegionalOverview>(viewModelScope)
    val forYou = Loadable<List<RegionalSection>>(viewModelScope)
    val stateMatches = Loadable<List<RegionCount>>(viewModelScope)
    val list = PagedTracks(viewModelScope) { c.likes.seed(it) }

    var style by mutableStateOf<String?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var natives by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var regionLabels by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var downloadingAll by mutableStateOf(false)
        private set
    var downloadDone by mutableIntStateOf(0)
        private set
    var downloadCount by mutableIntStateOf(0)
        private set

    private var region = ""
    private var language = ""
    private var opened: String? = null
    private var lastKey: String? = null
    private var referenceLoaded = false

    fun open(state: String, lang: String) {
        val key = "$state|$lang"
        if (key == opened) return
        val regionChanged = opened == null || state != region
        opened = key
        region = state
        language = lang
        if (overview.value == null && !overview.loading) overview.load { c.api.regionalOverview() }
        if (regionChanged) {
            if (state.isNotBlank()) facets.load { c.api.regionalOverview(region = state) } else facets.clear()
        }
        if (state.isBlank() && forYou.value == null && !forYou.loading) forYou.load { c.api.regionalForYou() }
        loadReference()
        run()
        searchStates()
    }

    private fun loadReference() {
        if (referenceLoaded) return
        referenceLoaded = true
        viewModelScope.launch {
            try {
                val ref = c.reference.get()
                natives = ref.languages.mapNotNull { o ->
                    val code = o.code ?: o.key
                    val n = o.native
                    if (code != null && !n.isNullOrBlank()) code to n else null
                }.toMap()
                regionLabels = ref.regions["IN"].orEmpty().mapNotNull { o ->
                    val code = o.code ?: o.key
                    if (code != null && o.label.isNotBlank()) code to o.label else null
                }.toMap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                referenceLoaded = false // labels fall back to the overview's own; try again next time
            }
        }
    }

    fun changeStyle(value: String?) {
        style = value
        run()
    }

    fun changeQuery(value: String) {
        if (value == query) return
        query = value
        run()
        searchStates()
    }

    /** States whose name matches the search (India page only), from /regional/IN/search. */
    private fun searchStates() {
        val q = query
        if (region.isNotBlank() || q.isBlank()) {
            stateMatches.clear()
            return
        }
        stateMatches.load {
            try {
                c.api.regionalSearch(q).regions.filter { it.tracks > 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Fall back to matching the overview's state names on the phone.
                val all = overview.value?.regions ?: throw e.toApiException()
                all.filter { it.tracks > 0 && it.label.contains(q, ignoreCase = true) }
            }
        }
    }

    private fun run() {
        val r = region
        val l = language
        val s = style
        val q = query
        val key = "$r|$l|$s|$q"
        if (key == lastKey) return
        lastKey = key
        list.start(
            fetch = { offset ->
                c.api.regionalTracks(region = r, language = l, style = s, q = q, limit = REGIONAL_PAGE, offset = offset)
            },
            arrange = { tracks, offset ->
                if (q.isNotBlank()) tracks
                else DisplayOrder.order(tracks, "regional:${r.ifBlank { "IN" }}:$l:${s.orEmpty()}:$offset")
            },
        )
    }

    fun refresh() {
        overview.refresh()
        if (region.isNotBlank()) facets.refresh()
        if (region.isBlank()) { if (forYou.value != null) forYou.refresh() else forYou.retry() }
        list.refresh()
    }

    fun retryAll() {
        overview.retry()
        if (list.tracks.isEmpty()) list.retry()
    }

    /** Saves the songs loaded so far (that allow it) on the phone. */
    fun downloadAll(tracks: List<TrackOut>, onDone: (saved: Int, notAllowed: Int, failed: Int) -> Unit) {
        if (downloadingAll) return
        val todo = tracks.filter { it.canDownload && !c.downloads.isDownloaded(it.id) }
        val notAllowed = tracks.count { !it.canDownload && !c.downloads.isDownloaded(it.id) }
        if (todo.isEmpty()) {
            onDone(0, notAllowed, 0)
            return
        }
        downloadingAll = true
        downloadDone = 0
        downloadCount = todo.size
        viewModelScope.launch {
            var saved = 0
            var failed = 0
            try {
                for (t in todo) {
                    when (c.downloads.download(t)) {
                        is DownloadResult.Saved -> saved++
                        else -> failed++
                    }
                    downloadDone++
                }
            } finally {
                downloadingAll = false
            }
            onDone(saved, notAllowed, failed)
        }
    }
}

private fun sortLanguages(items: List<TagCount>): List<TagCount> =
    items.filter { it.tracks > 0 }.sortedBy { if (it.key == "zxx") 1 else 0 }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegionalScreen(route: Route.Regional) {
    val vm = entryViewModel("regional") { RegionalViewModel(it) }
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current
    val focusManager = LocalFocusManager.current
    val playing by rememberPlayingInfo()
    val downloaded = rememberDownloadedIds()
    val state = rememberLazyListState()

    var term by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(route.state, route.language) { vm.open(route.state, route.language) }
    LaunchedEffect(term) {
        delay(REGIONAL_DEBOUNCE_MS)
        vm.changeQuery(term.trim())
    }
    LaunchedEffect(state.isScrollInProgress) { if (state.isScrollInProgress) focusManager.clearFocus() }

    val overview = vm.overview.value
    val isState = route.state.isNotBlank()
    val region = if (isState) overview?.regions?.firstOrNull { it.code == route.state } else null

    // A state with no songs is never linked; a stale link goes back to India (outside composition).
    LaunchedEffect(overview, route.state) {
        if (isState && overview != null && (region == null || region.tracks <= 0)) {
            navigator.replaceTop(Route.Regional())
        }
    }

    val list = vm.list
    val tracks = list.tracks
    val context = playContext("regional", route.state.ifBlank { null })
    val filtersOn = route.language.isNotBlank() || vm.style != null || vm.query.isNotBlank()
    val regionName = region?.label ?: vm.regionLabels[route.state] ?: route.state
    val title = if (isState) regionName else "Music of India"

    LoadMoreEffect(state, enabled = list.hasMore && !list.loading && list.error == null) { list.loadMore() }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader(title)

        val overviewError = vm.overview.error
        if (overview == null && overviewError != null) {
            ListError(overviewError, onRetry = { vm.retryAll() }, modifier = Modifier.padding(top = Spacing.x10))
            return@Column
        }

        val refreshing = list.refreshing || vm.overview.refreshing
        TunePullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Spacing.x1, bottom = chrome.calculateBottomPadding() + Spacing.x6),
            ) {
                // ---- hero
                item(key = "hero") {
                    if (isState) {
                        Column {
                            BandHeader(
                                eyebrow = if (region?.type == "union_territory") "Union territory" else "State",
                                title = regionName,
                                subtitle = if (list.loaded && !filtersOn) (if (list.total == 1) "1 song" else "${list.total} songs") else null,
                                icon = Icons.Rounded.Place,
                                seed = route.state.hashCode().toLong(),
                            )
                            TuneTextButton(
                                "← All of India",
                                onClick = { navigator.navigate(Route.Regional()) },
                                modifier = Modifier.padding(start = Spacing.x3, top = Spacing.x1),
                            )
                        }
                    } else {
                        BandHeader(
                            eyebrow = "Regional",
                            title = "Music of India",
                            subtitle = BrowseLines.line("regionalPage"),
                            colors = TuneColors.Fill to TuneColors.OnNavy,
                            icon = Icons.Rounded.Language,
                            seed = "IN".hashCode().toLong(),
                        )
                    }
                }

                // ---- search
                item(key = "search") {
                    RegionalSearchField(
                        value = term,
                        onValueChange = { term = it.take(80) },
                        onClear = { term = "" },
                        placeholder = if (isState) "Search songs or artists" else "Search songs, artists or states",
                        onSearch = { focusManager.clearFocus() },
                        modifier = Modifier.padding(top = Spacing.x4),
                    )
                }

                // ---- facet chips (counted within the state on a state page)
                item(key = "chips") {
                    val source = (if (isState) vm.facets.value else null) ?: overview
                    Column(Modifier.animateContentSize()) {
                        if (source == null) {
                            Spacer(Modifier.height(Spacing.x4))
                            HorizontalRail { items(5) { SkeletonBox(Modifier.size(width = 88.dp, height = 36.dp), TuneShapes.pill) } }
                        } else {
                            val langs = sortLanguages(source.languages)
                                .let { l -> if (route.language.isNotBlank() && l.none { it.key == route.language }) listOf(TagCount(route.language, route.language)) + l else l }
                            val styles = source.styles.filter { it.tracks > 0 }
                            if (langs.isNotEmpty()) {
                                ChipRowLabel("Language")
                                HorizontalRail {
                                    items(langs, key = { "l:" + it.key }) { l ->
                                        val selected = l.key == route.language
                                        val native = vm.natives[l.key]
                                        val label = l.label.ifBlank { l.key }
                                        TuneChip(
                                            text = if (!native.isNullOrBlank() && native != label) "$label · $native" else label,
                                            selected = selected,
                                            onClick = { navigator.navigate(Route.Regional(route.state, if (selected) "" else l.key)) },
                                        )
                                    }
                                }
                            }
                            if (styles.isNotEmpty()) {
                                ChipRowLabel("Style")
                                HorizontalRail {
                                    items(styles, key = { "s:" + it.key }) { s ->
                                        val selected = s.key == vm.style
                                        TuneChip(s.label.ifBlank { s.key }, selected, onClick = { vm.changeStyle(if (selected) null else s.key) })
                                    }
                                }
                            }
                        }
                    }
                }

                // ---- states matching the search (India page)
                val matches = vm.stateMatches.value
                if (!isState && vm.query.isNotBlank() && !matches.isNullOrEmpty()) {
                    item(key = "matches") {
                        Column(Modifier.animateItem()) {
                            SectionHeader("States", Modifier.padding(top = Spacing.x6, bottom = Spacing.headerToContent))
                            HorizontalRail {
                                items(matches, key = { "m:" + it.code }) { r ->
                                    StateTile(r, onClick = { navigator.navigate(Route.Regional(r.code)) }, modifier = Modifier.width(168.dp))
                                }
                            }
                        }
                    }
                }

                // ---- picked for you (from your answers; empty when personalisation is off)
                val sections = vm.forYou.value
                if (!isState && !filtersOn && !sections.isNullOrEmpty()) {
                    item(key = "foryou") {
                        Column(Modifier.animateItem()) {
                            SectionHeader("Picked for you", Modifier.padding(top = Spacing.x6, bottom = Spacing.headerToContent), subtitle = "From the languages, state and styles you chose")
                            HorizontalRail {
                                items(sections, key = { "f:" + it.key }) { s ->
                                    val lead = s.tracks.firstOrNull()
                                    SquareCard(
                                        title = s.title.ifBlank { s.key },
                                        coverUrl = lead?.coverUrl,
                                        seedId = lead?.id ?: s.key.hashCode().toLong(),
                                        subtitle = s.reason.ifBlank { if (s.tracks.size == 1) "1 song" else "${s.tracks.size} songs" },
                                        onClick = {
                                            val code = s.key.removePrefix("region:")
                                            if (s.key.startsWith("region:") && code.isNotBlank()) navigator.navigate(Route.Regional(code))
                                            else player.playList(s.tracks, playContext("regional", s.key), shuffle = false, downloaded = downloaded, toast = toast)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // ---- states and union territories (India page, no filters); only those with songs, no counts
                if (!isState && !filtersOn) {
                    val states = overview?.regions?.filter { it.tracks > 0 }
                        ?.sortedWith(compareByDescending<RegionCount> { it.tracks }.thenBy { it.label })
                    item(key = "states-h") {
                        SectionHeader("States and union territories", Modifier.padding(top = Spacing.x6, bottom = Spacing.headerToContent))
                    }
                    if (states == null) {
                        items(3, key = { "ss:$it" }) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.gridGap / 2), horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                                SkeletonBox(Modifier.weight(1f).height(64.dp), TuneShapes.md)
                                SkeletonBox(Modifier.weight(1f).height(64.dp), TuneShapes.md)
                            }
                        }
                    } else {
                        items(states.chunked(2), key = { "st:" + it.first().code }) { pair ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.gridGap / 2).animateItem(),
                                horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap),
                            ) {
                                pair.forEach { r -> StateTile(r, onClick = { navigator.navigate(Route.Regional(r.code)) }, modifier = Modifier.weight(1f)) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                // ---- songs
                item(key = "songs-h") {
                    SectionHeader(
                        when {
                            filtersOn -> "Matching songs"
                            isState -> "Songs"
                            else -> "All regional songs"
                        },
                        Modifier.padding(top = Spacing.x6, bottom = Spacing.x3),
                        subtitle = if (list.loaded) (if (list.total == 1) "1 song" else "${list.total} songs") else null,
                    )
                }
                item(key = "songs-actions") {
                    androidx.compose.animation.AnimatedVisibility(tracks.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                        PlayShuffleBar(
                            enabled = tracks.isNotEmpty(),
                            onPlay = { player.playList(tracks, context, shuffle = false, downloaded = downloaded, toast = toast) },
                            onShuffle = { player.playList(tracks, context, shuffle = true, downloaded = downloaded, toast = toast) },
                            modifier = Modifier.padding(bottom = Spacing.x3),
                            extra = {
                                val canSave = tracks.any { it.canDownload && it.id !in downloaded }
                                OutlineButton(
                                    text = when {
                                        vm.downloadingAll -> "Saving ${vm.downloadDone} of ${vm.downloadCount}…"
                                        !canSave && tracks.any { it.id in downloaded } -> "Loaded songs saved"
                                        else -> "Download all (${tracks.size} loaded)"
                                    },
                                    onClick = {
                                        vm.downloadAll(tracks) { saved, notAllowed, failed ->
                                            val msg = buildString {
                                                append(if (saved == 1) "1 song saved" else "$saved songs saved")
                                                if (notAllowed > 0) append(" · $notAllowed not allowed")
                                                if (failed > 0) append(" · $failed failed")
                                            }
                                            toast.show(msg, if (failed > 0) ToastKind.Warn else ToastKind.Ok)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = canSave && !vm.downloadingAll,
                                    icon = Icons.Rounded.Download,
                                )
                            },
                        )
                    }
                }

                val error = list.error
                when {
                    tracks.isEmpty() && error != null -> item(key = "err") { ListError(error, onRetry = { list.retry() }) }
                    tracks.isEmpty() && (list.loading || !list.loaded) -> items(6, key = { "sk:$it" }, contentType = { "skeleton" }) { SkeletonTrackRow() }
                    tracks.isEmpty() -> item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.Place,
                            title = "Nothing matches",
                            message = "Try another language or style, or clear the search.",
                            actionLabel = if (filtersOn) "Clear filters" else null,
                            onAction = if (filtersOn) ({
                                term = ""
                                vm.changeStyle(null)
                                if (route.language.isNotBlank()) navigator.navigate(Route.Regional(route.state, ""))
                            }) else null,
                        )
                    }
                    else -> {
                        itemsIndexed(tracks, key = { _, t -> "t:${t.id}" }) { i, t ->
                            BrowseTrackRow(t, i, tracks, context, playing, downloaded, Modifier.animateItem())
                        }
                        item(key = "footer") { PagedFooter(list) }
                    }
                }

                // Picked-for-you failures do not block the page.
                val forYouError = vm.forYou.error
                if (!isState && !filtersOn && sections == null && forYouError != null && !forYouError.isOffline) {
                    item(key = "foryou-err") { InlineError(forYouError, onRetry = { vm.forYou.retry() }, modifier = Modifier.padding(top = Spacing.x4)) }
                }
            }
        }
    }
}

@Composable
private fun ChipRowLabel(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary,
        modifier = Modifier.padding(start = Spacing.gutter, top = Spacing.x4, bottom = Spacing.x2),
    )
}

@Composable
private fun StateTile(region: RegionCount, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .height(64.dp)
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .background(TuneColors.Surface)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
            .padding(horizontal = Spacing.x3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Place, null, tint = TuneColors.Navy, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(Spacing.x2))
        Text(
            region.label.ifBlank { region.code }, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (region.type == "union_territory") {
            Text(
                "UT", style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavy,
                modifier = Modifier.clip(TuneShapes.xs).background(TuneColors.Ocean).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun RegionalSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TuneColors.Navy),
        cursorBrush = SolidColor(TuneColors.Navy),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.gutter),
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
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = TuneColors.TextPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
