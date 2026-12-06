package com.tunemate.app.ui.screens.liked

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Tab
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.CollectionPlayFab
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.screens.library.DownloadAllButton
import com.tunemate.app.ui.screens.library.IconHeroHeader
import com.tunemate.app.ui.screens.library.rememberRemote
import com.tunemate.app.ui.screens.library.showError
import com.tunemate.app.ui.screens.library.songs
import com.tunemate.app.ui.screens.library.totalLength
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import kotlinx.coroutines.launch

/**
 * Liked Songs: navy header band with a big heart, "N songs · 42 min", Play / Shuffle / Download
 * all, then every liked song newest first ("liked 2 days ago"). The heart on a row unlikes it at
 * once with an Undo toast; unliking anywhere else in the app removes the row here too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikedScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val listState = rememberLazyListState()

    val remote = rememberRemote("liked") { container.likes.refresh() }
    val likedSet by container.likes.liked.collectAsState()
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val downloads by container.downloads.items.collectAsState()
    val downloadedIds = remember(downloads) { downloads.map { it.track.id }.toSet() }

    val all = remote.data
    // Rows follow the shared liked set: unliked anywhere = gone here (Undo brings it back).
    val visible = remember(all, likedSet) { all?.filter { it.id in likedSet } }

    // Liked somewhere else while this list is loaded: fetch the new list.
    LaunchedEffect(likedSet, all) {
        val known = all?.map { it.id }?.toSet() ?: return@LaunchedEffect
        if (likedSet.any { it !in known }) remote.reload()
    }

    fun unlike(track: TrackOut) {
        scope.launch {
            try {
                container.likes.setLiked(track.id, false)
                toast.showAction("Removed from Liked Songs", "Undo") {
                    container.appScope.launch {
                        try {
                            container.likes.setLiked(track.id, true)
                        } catch (e: ApiException) {
                            toast.showError(e)
                        }
                    }
                }
            } catch (e: ApiException) {
                toast.showError(e) { unlike(track) }
            }
        }
    }

    val context = "liked"
    TunePullToRefreshBox(
        isRefreshing = remote.refreshing,
        onRefresh = { remote.reload(pull = true) },
        modifier = Modifier.fillMaxSize().background(Backdrop.page),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + 16.dp),
        ) {
            item(key = "header") {
                val tracks = visible.orEmpty()
                val subtitle = when {
                    visible == null -> "Loading your likes"
                    else -> listOfNotNull(songs(tracks.size), totalLength(tracks)).joinToString(" · ")
                }
                IconHeroHeader(Icons.Rounded.Favorite, "Playlist", "Liked Songs", subtitle)
            }

            val tracks = visible
            when {
                tracks == null && remote.error != null -> item(key = "error") {
                    ErrorState(remote.error!!.message, onRetry = { remote.reload() }, offline = remote.error!!.isOffline)
                }
                tracks == null -> items(8, contentType = { "skeleton" }) { SkeletonTrackRow() }
                tracks.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        Icons.Rounded.Favorite, "Songs you like will live here",
                        "Tap the heart on any song, anywhere in TuneMate.",
                        "Browse music", { navigator.selectTab(Tab.Search) },
                    )
                }
                else -> {
                    item(key = "actions") {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CollectionPlayFab(playContext = context, onPlay = { player.playTracks(tracks, 0, context) })
                            SecondaryButton("Shuffle", { player.playTracks(tracks, 0, context, shuffle = true) }, icon = Icons.Rounded.Shuffle)
                            DownloadAllButton(tracks)
                        }
                    }
                    itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, t ->
                        val current = playerState.item?.trackId == t.id && playerState.item?.context == context
                        val liked = Format.relative(t.likedAt)
                        TrackRow(
                            track = t,
                            onClick = { player.playTracks(tracks, i, context) },
                            modifier = Modifier.animateItem(),
                            isCurrent = current,
                            isPlaying = current && playerState.isPlaying,
                            downloaded = t.id in downloadedIds,
                            meta = if (liked.isNotEmpty() && (t.canPlay || t.id in downloadedIds)) "${t.artist} · liked ${liked.lowercase()}" else null,
                            onMore = { navigator.openOverlay(Overlay.TrackActions(t, context)) },
                            trailing = {
                                TuneIconButton(Icons.Rounded.Favorite, "Unlike", onClick = { unlike(t) }, tint = TuneColors.Danger)
                            },
                        )
                    }
                    item(key = "foot") { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }
}
