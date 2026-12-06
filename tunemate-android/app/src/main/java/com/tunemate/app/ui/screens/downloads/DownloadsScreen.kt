package com.tunemate.app.ui.screens.downloads

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Tab
import com.tunemate.app.offline.DownloadResult
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Banner
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.CollectionPlayFab
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.library.IconHeroHeader
import com.tunemate.app.ui.screens.library.formatBytes
import com.tunemate.app.ui.screens.library.freeBytes
import com.tunemate.app.ui.screens.library.songs
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/**
 * Songs saved on this phone (DownloadStore, per account). Works with no network: everything
 * here is local and plays from the saved files (context "downloads"). Count, size and free
 * space; "Downloading N songs…" while saves run; remove one (with Undo while online) or all
 * (confirm). Offline: a banner, and row actions that need the server are hidden.
 */
@Composable
fun DownloadsScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val online by container.network.online.collectAsState()

    val entries by container.downloads.items.collectAsState()
    val progress by container.downloads.progress.collectAsState()
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val tracks = remember(entries) { entries.map { it.track } }
    val totalBytes = remember(entries) { entries.sumOf { it.bytes } }
    val free = remember(entries) { freeBytes(context) }
    val playContext = "downloads"

    fun removeOne(trackId: Long) {
        val entry = entries.firstOrNull { it.track.id == trackId } ?: return
        scope.launch {
            container.downloads.remove(trackId)
            if (online && entry.track.canDownload) {
                toast.showAction("Removed from this phone", "Undo") {
                    container.appScope.launch {
                        when (val r = container.downloads.download(entry.track)) {
                            is DownloadResult.Saved -> toast.show("Saved again", ToastKind.Ok)
                            is DownloadResult.NotAllowed -> toast.show(r.reason, ToastKind.Warn)
                            is DownloadResult.Failed -> toast.show(r.message, ToastKind.Warn)
                            DownloadResult.NoAccount -> Unit
                            DownloadResult.Cancelled -> Unit
                        }
                    }
                }
            } else {
                toast.show("Removed from this phone", ToastKind.Ok)
            }
        }
    }

    fun removeAll() {
        val count = entries.size
        navigator.showDialog(
            DialogSpec(
                title = "Remove all downloads?",
                message = "${songs(count)} (${formatBytes(totalBytes)}) will be deleted from this phone. " +
                    "You can download them again while online.",
                confirmLabel = "Remove all",
                destructive = true,
                onConfirm = {
                    scope.launch {
                        container.downloads.removeAll()
                        toast.show("Removed ${songs(count)} from this phone", ToastKind.Ok)
                    }
                },
            )
        )
    }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + 16.dp),
        ) {
            item(key = "header") {
                val parts = buildList {
                    add(songs(entries.size))
                    add(formatBytes(totalBytes))
                    if (free != null) add("about ${formatBytes(free)} free")
                }
                IconHeroHeader(
                    Icons.Rounded.Download,
                    if (online) "Library" else "Offline",
                    "Downloads",
                    parts.joinToString(" · "),
                    band = TuneColors.Ocean,
                )
            }

            item(key = "offline") {
                AnimatedVisibility(!online, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Banner(
                        "You're offline. Your downloaded songs still play.",
                        actionLabel = "Try again",
                        onAction = { scope.launch { container.serverWake.retry() } },
                    )
                }
            }

            item(key = "saving") {
                AnimatedVisibility(progress.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    val n = progress.size
                    val avg by animateFloatAsState(
                        if (n == 0) 0f else progress.values.sum() / n, tween(150), label = "dlAvg",
                    )
                    SurfaceCard(Modifier.padding(horizontal = Spacing.gutter, vertical = 12.dp).fillMaxWidth(), outlined = true) {
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Downloading ${if (n == 1) "1 song" else "$n songs"}…",
                                    style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy,
                                    modifier = Modifier.weight(1f),
                                )
                                // F-084: stop what is downloading (a "Download all" batch stops too).
                                TuneTextButton("Stop", onClick = { progress.keys.toList().forEach(container.downloads::cancel) })
                            }
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { avg },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(TuneShapes.pill),
                                color = TuneColors.Ocean,
                                trackColor = TuneColors.SurfaceDim,
                            )
                        }
                    }
                }
            }

            if (entries.isEmpty()) {
                item(key = "empty") {
                    if (online) {
                        EmptyState(
                            Icons.Rounded.Download, "No downloads yet",
                            "Tap Download on a song or a playlist to listen without internet.",
                            "Browse music", { navigator.selectTab(Tab.Search) },
                        )
                    } else {
                        EmptyState(
                            Icons.Rounded.CloudOff, "No songs saved on this phone yet",
                            "Connect to the internet to listen, and download songs to play them anywhere.",
                        )
                    }
                }
            } else {
                item(key = "actions") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CollectionPlayFab(playContext = playContext, onPlay = { player.playTracks(tracks, 0, playContext) })
                        SecondaryButton("Shuffle", { player.playTracks(tracks, 0, playContext, shuffle = true) }, icon = Icons.Rounded.Shuffle)
                    }
                }
                itemsIndexed(entries, key = { _, e -> e.track.id }, contentType = { _, _ -> "track" }) { i, e ->
                    val t = e.track
                    val current = playerState.item?.trackId == t.id
                    TrackRow(
                        track = t,
                        onClick = { player.playTracks(tracks, i, playContext) },
                        modifier = Modifier.animateItem(),
                        isCurrent = current,
                        isPlaying = current && playerState.isPlaying,
                        downloaded = true,
                        meta = "${t.artist} · ${formatBytes(e.bytes)}",
                        onMore = if (online) ({ navigator.openOverlay(Overlay.TrackActions(t, playContext)) }) else null,
                        trailing = {
                            TuneIconButton(Icons.Rounded.RemoveCircleOutline, "Remove download", onClick = { removeOne(t.id) }, tint = TuneColors.TextSecondary)
                        },
                    )
                }
                item(key = "foot") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = 20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.SdStorage, null, tint = TuneColors.TextSecondary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${formatBytes(totalBytes)} used by downloads" + (free?.let { " · about ${formatBytes(it)} free" } ?: ""),
                                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = TuneColors.Danger, modifier = Modifier.size(18.dp))
                            TuneTextButton("Remove all downloads", { removeAll() }, color = TuneColors.Danger)
                        }
                    }
                }
            }
        }
    }
}
