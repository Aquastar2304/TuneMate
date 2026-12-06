package com.tunemate.app.ui.screens.search

import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunemate.app.AppContainer
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.TrackPage
import com.tunemate.app.navigation.LocalEntryId
import com.tunemate.app.navigation.LocalEntryViewModelStoreOwner
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.playback.PlayerConnection
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.ToastController
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.theme.BrowseTileColors
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.floor

/*
 * Shared pieces of the browse area (Search, Genre, Mood, Artist, Regional). Everything here is
 * screen-local to the browse feature; nothing is a new singleton.
 */

// ============================================================================ moods & activities

/** The seven mood profiles the recommender scores against (web Browse.jsx MOODS). */
internal data class MoodTile(val id: String, val label: String)

internal val BrowseMoods = listOf(
    MoodTile("energetic", "Energetic"),
    MoodTile("uplifting", "Happy"),
    MoodTile("calm", "Calm"),
    MoodTile("focus", "Focus"),
    MoodTile("calm-creative", "Creative"),
    MoodTile("melancholic", "Melancholy"),
    MoodTile("neutral", "Anything"),
)

/** Activity -> mood mapping, stated in the open (web Browse.jsx ACTIVITIES). */
internal data class ActivityTile(val id: String, val label: String, val mood: String)

internal val BrowseActivities = listOf(
    ActivityTile("studying", "Studying", "focus"),
    ActivityTile("coding", "Coding", "focus"),
    ActivityTile("working", "Working", "focus"),
    ActivityTile("gym", "Gym", "energetic"),
    ActivityTile("running", "Running", "energetic"),
    ActivityTile("walking", "Walking", "uplifting"),
    ActivityTile("meditation", "Meditation", "calm"),
    ActivityTile("sleeping", "Sleeping", "calm"),
    ActivityTile("creating", "Creating", "calm-creative"),
)

/**
 * Whether a Mood route was opened as a mood (not an activity). Mood tiles pass id "energetic"
 * with label "Energetic", so comparing id and label said "Activity" for every mood (QA screens D12).
 */
internal fun isMoodRoute(mood: String, label: String): Boolean =
    BrowseActivities.none { it.mood == mood && it.label.equals(label, ignoreCase = true) } ||
        BrowseMoods.any { it.id == mood && it.label.equals(label, ignoreCase = true) }

/** Catalogue sort whitelist used by search and genre (server: recent / title / artist / genre). */
internal val BrowseSorts = listOf("recent" to "Recently added", "title" to "Song name", "artist" to "Artist")

// ============================================================================ play contexts

private val CONTEXT_ID_BAD = Regex("[^A-Za-z0-9_-]")

/**
 * A listening-event context key: `prefix` or `prefix:id`, matching
 * `^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$` (anything else in the id becomes "_").
 */
internal fun playContext(prefix: String, id: String? = null): String {
    if (id.isNullOrBlank()) return prefix
    val clean = id.trim().replace(CONTEXT_ID_BAD, "_").take(40)
    return if (clean.isEmpty()) prefix else "$prefix:$clean"
}

/** Rotating section lines (port of frontend/src/messages.js, the sections used here). */
internal object BrowseLines {
    private val pools: Map<String, Map<String, List<String>>> = mapOf(
        "regionalPage" to mapOf(
            "any" to listOf(
                "Discover the music, culture and sounds of India.",
                "Folk, classical and devotional music from across the country.",
                "Songs and stories from India's states.",
            ),
        ),
        "browseRegional" to mapOf(
            "any" to listOf("Indian music, by language", "Find songs in your language", "Music from every language"),
        ),
    )

    private fun partOfDay(hour: Int): String = when (hour) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..20 -> "evening"
        else -> "night"
    }

    fun line(section: String, now: LocalDateTime = LocalDateTime.now(), nowMs: Long = System.currentTimeMillis()): String {
        val lists = pools[section] ?: return ""
        val part = partOfDay(now.hour)
        val pool = (lists[part].orEmpty()) + lists["any"].orEmpty()
        if (pool.isEmpty()) return ""
        val h = DisplayOrder.hashString("${DisplayOrder.windowIndex(nowMs)}:$part:$section")
        return pool[(h % pool.size).toInt()]
    }
}

// ============================================================================ loading state holders

internal fun Throwable.toApiException(): ApiException =
    this as? ApiException ?: ApiException.unexpected(0, this)

/**
 * A paged track list with a request counter, so a stale answer never overwrites a newer one
 * (web Regional.jsx "request" ref). Lives in a screen ViewModel.
 */
@Stable
internal class PagedTracks(private val scope: CoroutineScope, private val onLoaded: (List<TrackOut>) -> Unit = {}) {
    var tracks by mutableStateOf<List<TrackOut>>(emptyList())
        private set
    var total by mutableIntStateOf(0)
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiException?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set

    private var nextOffset = 0
    private var exhausted = false
    private var job: Job? = null
    private var request = 0
    private var fetcher: (suspend (offset: Int) -> TrackPage)? = null
    private var arranger: (List<TrackOut>, Int) -> List<TrackOut> = { list, _ -> list }

    val hasMore: Boolean get() = loaded && !exhausted && nextOffset < total

    /** Starts a fresh list from [fetch] (each filter change). */
    fun start(fetch: suspend (offset: Int) -> TrackPage, arrange: (List<TrackOut>, Int) -> List<TrackOut> = { list, _ -> list }) {
        fetcher = fetch
        arranger = arrange
        load(0, refresh = false)
    }

    /** Pull to refresh: keeps the rows on screen while it reloads. */
    fun refresh() = load(0, refresh = true)

    fun retry() = if (loaded && tracks.isNotEmpty()) load(nextOffset, refresh = false) else load(0, refresh = false)

    fun loadMore() {
        if (loading || !hasMore || error != null) return
        load(nextOffset, refresh = false)
    }

    /** Clears everything (e.g. the query was emptied). */
    fun clear() {
        job?.cancel()
        request++
        fetcher = null
        tracks = emptyList(); total = 0; loading = false; refreshing = false; error = null; loaded = false
        nextOffset = 0; exhausted = false
    }

    private fun load(offset: Int, refresh: Boolean) {
        val fetch = fetcher ?: return
        job?.cancel()
        val mine = ++request
        loading = true
        refreshing = refresh
        error = null
        if (offset == 0 && !refresh) {
            tracks = emptyList(); total = 0; loaded = false; nextOffset = 0; exhausted = false
        }
        job = scope.launch {
            try {
                val page = fetch(offset)
                if (mine != request) return@launch
                val arranged = arranger(page.tracks, offset)
                tracks = if (offset == 0) arranged.distinctBy { it.id } else (tracks + arranged).distinctBy { it.id }
                total = page.total
                nextOffset = offset + page.tracks.size
                exhausted = page.tracks.isEmpty()
                loaded = true
                onLoaded(page.tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == request) error = e.toApiException()
            } finally {
                if (mine == request) {
                    loading = false
                    refreshing = false
                }
            }
        }
    }
}

/** One value loaded from the API, with refresh and a stale-answer guard. */
@Stable
internal class Loadable<T>(private val scope: CoroutineScope) {
    var value by mutableStateOf<T?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiException?>(null)
        private set

    private var job: Job? = null
    private var request = 0
    private var block: (suspend () -> T)? = null

    fun load(fetch: suspend () -> T) {
        block = fetch
        run(refresh = false, keep = false)
    }

    /** Reload keeping the current value visible. */
    fun refresh() = run(refresh = true, keep = true)

    fun retry() = run(refresh = false, keep = true)

    fun clear() {
        job?.cancel(); request++; block = null
        value = null; loading = false; refreshing = false; error = null
    }

    private fun run(refresh: Boolean, keep: Boolean) {
        val fetch = block ?: return
        job?.cancel()
        val mine = ++request
        loading = true
        refreshing = refresh
        error = null
        if (!keep) value = null
        job = scope.launch {
            try {
                val result = fetch()
                if (mine == request) value = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == request) error = e.toApiException()
            } finally {
                if (mine == request) {
                    loading = false
                    refreshing = false
                }
            }
        }
    }
}

/** A ViewModel per back-stack entry (two Genre screens on the stack keep separate state). */
@Composable
internal inline fun <reified VM : ViewModel> entryViewModel(tag: String, noinline create: (AppContainer) -> VM): VM {
    val container = LocalAppContainer.current
    val entryId = LocalEntryId.current
    val owner = LocalEntryViewModelStoreOwner.current
    return if (owner != null) {
        viewModel<VM>(viewModelStoreOwner = owner, key = tag, initializer = { create(container) })
    } else {
        viewModel<VM>(key = "$tag:$entryId", initializer = { create(container) })
    }
}

// ============================================================================ playback helpers

/** The playing track id and whether it plays, without recomposing on every position tick. */
internal data class PlayingInfo(val trackId: Long?, val isPlaying: Boolean)

@Composable
internal fun rememberPlayingInfo(): State<PlayingInfo> {
    val player = LocalPlayer.current
    val state = player.state.collectAsState()
    return remember {
        derivedStateOf {
            val s = state.value
            val item = s.item?.takeIf { !it.isRecording }
            PlayingInfo(item?.trackId, s.isPlaying)
        }
    }
}

/** Ids of songs saved on this phone. */
@Composable
internal fun rememberDownloadedIds(): Set<Long> {
    val downloads = LocalAppContainer.current.downloads
    val items by downloads.items.collectAsState()
    return remember(items) { items.map { it.track.id }.toSet() }
}

/** Play [tracks] from the top or shuffled from a random playable song. */
internal fun PlayerConnection.playList(
    tracks: List<TrackOut>,
    context: String,
    shuffle: Boolean,
    downloaded: Set<Long>,
    toast: ToastController,
) {
    val playable = tracks.indices.filter { tracks[it].canPlay || tracks[it].id in downloaded }
    if (playable.isEmpty()) {
        toast.show("None of these songs can be played yet.", ToastKind.Warn)
        return
    }
    val start = if (shuffle) playable.random() else playable.first()
    // Play keeps the current shuffle state (F-078); only Shuffle turns it on.
    playTracks(tracks, start, context, shuffle = if (shuffle) true else null)
}

/** A track row wired to the player, likes, downloads and the row actions sheet. */
@Composable
internal fun BrowseTrackRow(
    track: TrackOut,
    index: Int,
    tracks: List<TrackOut>,
    context: String,
    playing: PlayingInfo,
    downloaded: Set<Long>,
    modifier: Modifier = Modifier,
    meta: String? = null,
) {
    val player = LocalPlayer.current
    val navigator = LocalNavigator.current
    val current = playing.trackId == track.id
    TrackRow(
        track = track,
        onClick = { player.playTracks(tracks, index, context) },
        modifier = modifier,
        isCurrent = current,
        isPlaying = current && playing.isPlaying,
        showLike = true,
        downloaded = track.id in downloaded,
        meta = meta,
        onMore = { navigator.openOverlay(Overlay.TrackActions(track, context)) },
    )
}

// ============================================================================ shared UI

/** Picks the browse-tile colour pair for a name (same rule as BrowseTile). */
internal fun tileColors(name: String): Pair<Color, Color> = BrowseTileColors[abs(name.hashCode()) % BrowseTileColors.size]

/**
 * Coloured header band: eyebrow, big title, subtitle and a tilted cover breaking out of the
 * corner (Genre, Mood, Regional state).
 */
@Composable
internal fun BandHeader(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    colors: Pair<Color, Color> = tileColors(title),
    icon: ImageVector? = null,
    seed: Long = title.hashCode().toLong(),
    coverUrl: String? = null,
) {
    val (fill, text) = colors
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.gutter)
            .clip(TuneShapes.lg)
            .background(fill),
    ) {
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 18.dp, y = 18.dp)
                .size(120.dp)
                .rotate(16f),
        ) {
            Artwork(coverUrl, seed, Modifier.size(120.dp), shape = TuneShapes.md)
            if (icon != null) {
                Box(
                    Modifier.size(120.dp).clip(TuneShapes.md).background(fill.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.Icon(icon, null, tint = text, modifier = Modifier.size(44.dp)) }
            }
        }
        Column(Modifier.fillMaxWidth(0.72f).padding(start = Spacing.x5, top = Spacing.x6, bottom = Spacing.x6, end = Spacing.x2)) {
            Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelSmall, color = text.copy(alpha = 0.8f))
            Spacer(Modifier.height(Spacing.x1))
            Text(
                title,
                style = if (title.length <= 14) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                color = text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(Spacing.x1))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = text.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Play + Shuffle (and optional extra) buttons under a header. */
@Composable
internal fun PlayShuffleBar(
    enabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    extra: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.gutter)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.x3)) {
            PrimaryButton("Play", onPlay, Modifier.weight(1f), enabled = enabled, icon = Icons.Rounded.PlayArrow)
            SecondaryButton("Shuffle", onShuffle, Modifier.weight(1f), enabled = enabled, icon = Icons.Rounded.Shuffle)
        }
        if (extra != null) {
            Spacer(Modifier.height(Spacing.x2))
            extra()
        }
    }
}

/** Sort chips plus the "Playable only" toggle (F-043). */
@Composable
internal fun SortFilterRow(sort: String, playableOnly: Boolean, onSort: (String) -> Unit, onPlayable: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter),
        horizontalArrangement = Arrangement.spacedBy(Spacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrowseSorts.forEach { (key, label) -> TuneChip(label, sort == key, onClick = { onSort(key) }) }
        Spacer(Modifier.width(Spacing.x1))
        TuneChip(if (playableOnly) "Playable only" else "Including no-audio records", playableOnly, onClick = { onPlayable(!playableOnly) })
    }
}

/** Footer of a paged list: spinner while loading more, an error with retry, or "Load more". */
@Composable
internal fun PagedFooter(list: PagedTracks, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = Spacing.x4), contentAlignment = Alignment.Center) {
        when {
            list.loading && list.tracks.isNotEmpty() && !list.refreshing ->
                CircularProgressIndicator(Modifier.size(24.dp), color = TuneColors.Navy, strokeWidth = 2.5.dp)
            list.error != null && list.tracks.isNotEmpty() ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(list.error?.message.orEmpty(), style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary)
                    Spacer(Modifier.height(Spacing.x2))
                    OutlineButton("Try again", onClick = { list.retry() })
                }
            list.hasMore -> OutlineButton("Load more", onClick = { list.loadMore() })
        }
    }
}

/** Calls [onLoadMore] when the list is scrolled near its end. */
@Composable
internal fun LoadMoreEffect(state: LazyListState, enabled: Boolean, onLoadMore: () -> Unit) {
    val latest by rememberUpdatedState(onLoadMore)
    val nearEnd by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, enabled) { if (nearEnd && enabled) latest() }
}

/** Full-width error for a list that failed before showing anything. */
@Composable
internal fun ListError(error: ApiException, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    ErrorState(error.message, onRetry, modifier, offline = error.isOffline)
}

/** Compact error inside one section of a longer page (the rest of the page still works). */
@Composable
internal fun InlineError(error: ApiException, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.gutter)
            .clip(TuneShapes.md)
            .background(TuneColors.Surface)
            .padding(start = Spacing.x4, end = Spacing.x2, top = Spacing.x2, bottom = Spacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            error.message, style = MaterialTheme.typography.bodySmall, color = TuneColors.TextSecondary,
            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        com.tunemate.app.ui.components.TuneTextButton("Try again", onRetry)
    }
}

/** Fades content in once it is ready (skeleton -> content). */
@Composable
internal fun FadeIn(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) { content() }
}
