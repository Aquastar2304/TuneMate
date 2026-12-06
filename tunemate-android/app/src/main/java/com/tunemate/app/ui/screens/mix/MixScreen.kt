package com.tunemate.app.ui.screens.mix

import com.tunemate.app.ui.theme.Backdrop
import com.tunemate.app.core.data.DisplayOrder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.ApiResult
import com.tunemate.app.core.net.DailyOut
import com.tunemate.app.core.net.Mix
import com.tunemate.app.core.net.RecommendationsOut
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.apiResult
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.CollectionPlayFab
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonList
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.sheets.markNotForMe
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Both mix lists, arranged for display (4.5-hour order, one shared lead set like the web app). */
private data class MixState(
    val reco: RecommendationsOut?,
    val daily: DailyOut?,
    val error: ApiException?,
)

/**
 * "reco:deep_focus" → "mix:deep_focus" (listening-event context, contract §4). The server resolves
 * the BARE mix key in Jump back in, so the "reco:"/"daily:" route prefix is dropped (as the web does).
 */
internal fun mixContext(key: String): String =
    "mix:" + key.substringAfter(':').map { if (it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-') it else '_' }.joinToString("").take(40)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixScreen(route: Route.Mix) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current

    var state by remember { mutableStateOf<MixState?>(null) }
    var pulling by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val hidden by container.recoHidden.ids.collectAsState()

    suspend fun load(force: Boolean) {
        if (force) container.api.client.clearCache()
        val (r, d) = coroutineScope {
            val a = async { apiResult { container.api.recommendations() } }
            val b = async { apiResult { container.api.daily() } }
            a.await() to b.await()
        }
        val used = mutableSetOf<Long>()
        val reco = (r as? ApiResult.Ok)?.value?.let { out ->
            out.copy(collections = out.collections.map { it.copy(tracks = DisplayOrder.order(it.tracks, "mix:${it.key}", usedLeads = used)) })
        }
        val daily = (d as? ApiResult.Ok)?.value?.let { out ->
            out.copy(playlists = out.playlists.map { it.copy(tracks = DisplayOrder.order(it.tracks, "daily:${it.key}", usedLeads = used)) })
        }
        val err = if (reco == null && daily == null) ((r as? ApiResult.Err)?.error ?: (d as? ApiResult.Err)?.error) else null
        val before = state
        state = MixState(reco ?: before?.reco, daily ?: before?.daily, if (before?.reco != null || before?.daily != null) null else err)
        if (err != null && before != null) toast.show(err.message, ToastKind.Warn)
        container.likes.seed(reco?.collections.orEmpty().flatMap { it.tracks } + daily?.playlists.orEmpty().flatMap { it.tracks })
    }

    LaunchedEffect(route.key, attempt) { load(force = false) }

    val where = route.key.substringBefore(':')
    val key = route.key.substringAfter(':', "")
    val isDaily = where == "daily"
    val s = state
    val mix: Mix? = s?.let { st ->
        if (isDaily) st.daily?.playlists?.firstOrNull { it.key == key } else st.reco?.collections?.firstOrNull { it.key == key }
    }
    val ctx = mixContext(route.key)
    val tracks: List<TrackOut> = remember(mix, hidden) { mix?.tracks.orEmpty().filter { it.id !in hidden } }

    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val downloadsList by container.downloads.items.collectAsState()
    val downloadedIds = remember(downloadsList) { downloadsList.map { it.track.id }.toSet() }

    fun play(index: Int, shuffle: Boolean? = null) {
        if (tracks.none { it.canPlay || it.id in downloadedIds }) {
            toast.show("None of these songs can play right now.", ToastKind.Warn)
            return
        }
        player.playTracks(tracks, index, ctx, shuffle)
    }

    fun notForMe(track: TrackOut) = markNotForMe(container, toast, track)

    fun openWhy(track: TrackOut) = navigator.openOverlay(Overlay.WhySong(track, route.key))

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 400 } }
    val onHeader = mix != null && !scrolled
    // Light status-bar icons over the navy header (QA screens D5).
    com.tunemate.app.ui.LightStatusBarIcons(enabled = onHeader)

    Box(Modifier.fillMaxSize().background(Backdrop.page)) {
        when {
            s == null -> MixSkeleton()
            mix == null -> Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp))
                val locked = !isDaily && s.reco?.lockedReason != null
                when {
                    s.error != null -> ErrorState(s.error.message, onRetry = { attempt++ }, offline = s.error.isOffline)
                    locked -> EmptyState(
                        icon = Icons.Rounded.Lock,
                        title = "Personal mixes are off",
                        message = if (s.reco?.lockedReason == "minor") "Mixes made from your listening aren't available for listeners under 18."
                        else "Turn on personalisation in Settings to get mixes made for you.",
                        actionLabel = "Open Settings",
                        onAction = { navigator.navigate(Route.Settings) },
                    )
                    else -> EmptyState(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "This mix isn't here today",
                        message = "Mixes are made fresh each day. Today's are on Home.",
                        actionLabel = "Back to Home",
                        onAction = { navigator.selectTab(Tab.Home) },
                    )
                }
            }
            else -> TunePullToRefreshBox(
                isRefreshing = pulling,
                onRefresh = {
                    pulling = true
                    scope.launch {
                        load(force = true)
                        pulling = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x6),
                ) {
                    item(key = "hero") { MixHero(mix, isDaily, tracks.size) }
                    item(key = "actions") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x4),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CollectionPlayFab(playContext = ctx, onPlay = { play(0) }, contentDescription = "Play ${mix.title}")
                            Spacer(Modifier.width(12.dp))
                            SecondaryButton("Shuffle", onClick = { play(0, shuffle = true) }, icon = Icons.Rounded.Shuffle)
                        }
                    }
                    if (tracks.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Nothing left in this mix",
                                message = "You've passed on every song. New mixes arrive tomorrow.",
                                actionLabel = "Back to Home",
                                onAction = { navigator.selectTab(Tab.Home) },
                            )
                        }
                    }
                    itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { index, track ->
                        val item = playerState.item
                        val current = item != null && item.trackId == track.id && item.context == ctx
                        Column(Modifier.animateItem()) {
                            TrackRow(
                                track = track,
                                onClick = { play(index) },
                                isCurrent = current,
                                isPlaying = current && playerState.isPlaying,
                                downloaded = track.id in downloadedIds,
                                onMore = { navigator.openOverlay(Overlay.TrackActions(track, ctx)) },
                                trailing = {
                                    TuneIconButton(
                                        Icons.Rounded.ThumbDownOffAlt, "Not for me",
                                        onClick = { notForMe(track) },
                                        tint = TuneColors.TextSecondary, size = 40.dp, iconSize = 20.dp,
                                    )
                                },
                            )
                            val reason = track.reason?.text?.takeIf { it.isNotBlank() }
                            if (reason != null) ReasonChip(reason) { openWhy(track) }
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        item(key = "foot") {
                            Text(
                                "Tap a reason to see why a song was picked. \"Not for me\" removes it from every mix, for good.",
                                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.x8, vertical = Spacing.x5),
                            )
                        }
                    }
                }
            }
        }

        // Pinned bar: light icons over the navy header, then paper with the title once scrolled.
        val barAlpha by animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "mixBar")
        val tint by animateColorAsState(if (onHeader) TuneColors.OnNavy else TuneColors.Navy, tween(200), label = "mixTint")
        Row(
            Modifier
                .fillMaxWidth()
                .background(TuneColors.Paper.copy(alpha = barAlpha))
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { navigator.pop() }, tint = tint)
            AnimatedVisibility(scrolled && mix != null, modifier = Modifier.weight(1f), enter = fadeIn(), exit = fadeOut()) {
                Text(mix?.title.orEmpty(), style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MixHero(mix: Mix, isDaily: Boolean, count: Int) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
            .background(Brush.verticalGradient(listOf(TuneColors.Fill, TuneColors.Ocean)))
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 56.dp, start = Spacing.gutter, end = Spacing.gutter, bottom = Spacing.x6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MixCollage(mix, Modifier.fillMaxWidth(0.6f).widthIn(max = 280.dp))
        Spacer(Modifier.height(Spacing.x5))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isDaily) "DAILY PLAYLIST" else "MADE JUST FOR YOU",
                style = MaterialTheme.typography.labelSmall, color = TuneColors.OnNavyMuted,
            )
            if (mix.now) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.clip(TuneShapes.pill).background(TuneColors.Sage).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("NOW", style = MaterialTheme.typography.labelSmall, color = TuneColors.Navy)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(mix.title, style = MaterialTheme.typography.headlineSmall, color = TuneColors.OnNavy, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            listOf(mix.subtitle, "$count ${if (count == 1) "song" else "songs"}", "made today").filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = TuneColors.OnNavyMuted, textAlign = TextAlign.Center,
        )
    }
}

/** Four real covers as a mosaic, else the first one full size (frontend MixParts.mixCovers). */
@Composable
private fun MixCollage(mix: Mix, modifier: Modifier = Modifier) {
    val real = mix.tracks.mapNotNull { t -> t.coverUrl?.takeIf { DisplayOrder.isRealArt(it) }?.let { it to t.id } }.distinctBy { it.first }
    Box(modifier.aspectRatio(1f).shadow(16.dp, TuneShapes.md).clip(TuneShapes.md)) {
        if (real.size >= 4) {
            Column(Modifier.fillMaxSize()) {
                for (row in 0 until 2) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        for (col in 0 until 2) {
                            val (url, id) = real[row * 2 + col]
                            Artwork(url, id, Modifier.weight(1f).fillMaxSize(), shape = RectangleShape)
                        }
                    }
                }
            }
        } else {
            val first = real.firstOrNull()
            val fallback = mix.tracks.firstOrNull()
            Artwork(
                url = first?.first ?: fallback?.coverUrl,
                seedId = first?.second ?: fallback?.id ?: mix.key.hashCode().toLong(),
                modifier = Modifier.fillMaxSize(),
                style = fallback?.styles?.firstOrNull(),
                shape = RectangleShape,
            )
        }
    }
}

@Composable
private fun ReasonChip(text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Spacing.gutter + Spacing.thumb + 12.dp, end = Spacing.gutter, bottom = 8.dp)) {
        Row(
            Modifier
                .clip(TuneShapes.pill)
                .background(TuneColors.Cream)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = TuneColors.Ocean, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MixSkeleton() {
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                .background(TuneColors.SurfaceDim)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 56.dp, bottom = Spacing.x6),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SkeletonBox(Modifier.size(200.dp), TuneShapes.md)
                Spacer(Modifier.height(Spacing.x5))
                SkeletonBox(Modifier.width(180.dp).height(24.dp), TuneShapes.xs)
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.width(140.dp).height(14.dp), TuneShapes.xs)
            }
        }
        Spacer(Modifier.height(Spacing.x4))
        Row(Modifier.padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
            SkeletonBox(Modifier.size(56.dp), TuneShapes.circle)
            Spacer(Modifier.width(12.dp))
            SkeletonBox(Modifier.width(120.dp).height(52.dp), TuneShapes.pill)
        }
        Spacer(Modifier.height(Spacing.x4))
        SkeletonList(rows = 6)
    }
}
