package com.tunemate.app.ui.screens.recordings

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.RecordingOut
import com.tunemate.app.core.net.TuneJson
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.InputSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Tab
import com.tunemate.app.record.CleanReport
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.EqualizerBars
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.OutlineButton
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.screens.record.CleanSummary
import com.tunemate.app.ui.screens.record.RecordingCover
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Recorded Songs (web RecordedSongs.jsx): every saved recording as a private playlist. Play all,
 * shuffle, tap a row to play it; "More": play, rename, play the other version, details, delete.
 * Recordings never go into history, likes, playlists or Downloads (they are private and their
 * audio links are signed for 12 hours).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordedSongsScreen() {
    val container = LocalAppContainer.current
    val session by container.session.state.collectAsState()
    val userId = (session as? SessionState.SignedIn)?.session?.userId ?: return
    val vm: RecordedSongsViewModel = viewModel(
        key = "recorded-songs-$userId",
        factory = viewModelFactory { initializer { RecordedSongsViewModel(container) } },
    )
    val state by vm.state.collectAsState()
    val player = LocalPlayer.current
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val chrome = LocalChromePadding.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(vm) { vm.messages.collect { toast.show(it.text, if (it.ok) ToastKind.Ok else ToastKind.Warn) } }
    // Coming back to the screen picks up recordings saved meanwhile (served from the API cache when fresh).
    LaunchedEffect(vm) { if (!state.loading) vm.load(pull = false) }

    fun play(rec: RecordingOut?, shuffle: Boolean = false) {
        scope.launch {
            val list = vm.freshItems().filter { it.playable != null }
            if (list.isEmpty()) return@launch
            val index = when {
                rec != null -> list.indexOfFirst { it.id == rec.id }.coerceAtLeast(0)
                shuffle -> list.indices.random()
                else -> 0
            }
            player.playRecordings(list, index)
            player.setShuffle(shuffle)
        }
    }

    fun openMenu(rec: RecordingOut) {
        navigator.openOverlay(
            Overlay.Sheet(tag = "recording-more") { dismiss ->
                RecordingMenu(
                    rec = rec,
                    onPlay = { dismiss(); play(rec) },
                    onRename = {
                        dismiss()
                        navigator.showDialog(
                            DialogSpec(
                                title = "Rename recording",
                                input = InputSpec("Recording name", initial = rec.title, maxLength = 120),
                                confirmLabel = "Save",
                                onConfirm = { name -> vm.rename(rec, name) },
                            ),
                        )
                    },
                    onSwitch = { dismiss(); vm.switchVersion(rec) },
                    onDetails = {
                        dismiss()
                        navigator.openOverlay(Overlay.Sheet(tag = "recording-details") { close -> RecordingDetails(rec, close) })
                    },
                    onDelete = {
                        dismiss()
                        navigator.showDialog(
                            DialogSpec(
                                title = "Delete “${rec.title}”?",
                                message = "The recording and every saved version of it will be removed from your account. This can't be undone.",
                                confirmLabel = "Delete",
                                destructive = true,
                                onConfirm = { vm.delete(rec) },
                            ),
                        )
                    },
                )
            },
        )
    }

    Column(Modifier.fillMaxSize().background(Backdrop.page)) {
        ScreenHeader("Recorded Songs")
        TunePullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.load(pull = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + Spacing.x6),
            ) {
                item(key = "hero") { Hero(state) }
                when {
                    state.loading -> {
                        item(key = "skeleton-bar") {
                            Row(Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x3)) {
                                SkeletonBox(Modifier.size(56.dp), TuneShapes.circle)
                                Spacer(Modifier.width(Spacing.x3))
                                SkeletonBox(Modifier.width(120.dp).height(52.dp), TuneShapes.pill)
                            }
                        }
                        items(6, contentType = { "skeleton" }) { SkeletonTrackRow() }
                    }
                    state.error != null && state.items.isEmpty() -> item(key = "error") {
                        ErrorState(message = state.error.orEmpty(), onRetry = { vm.load() }, offline = state.offline)
                    }
                    state.items.isEmpty() -> item(key = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.Mic,
                            title = "No recordings yet",
                            message = "Record songs playing near you. The ones you save show up here.",
                            actionLabel = "Record a song",
                            onAction = { navigator.selectTab(Tab.Record) },
                        )
                    }
                    else -> {
                        item(key = "actions") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlayFab(onClick = { play(null) }, contentDescription = "Play all recordings")
                                Spacer(Modifier.width(Spacing.x3))
                                SecondaryButton("Shuffle", { play(null, shuffle = true) }, icon = Icons.Rounded.Shuffle)
                                Spacer(Modifier.weight(1f))
                                OutlineButton("Record", { navigator.selectTab(Tab.Record) }, icon = Icons.Rounded.Mic)
                            }
                        }
                        if (state.error != null) {
                            item(key = "stale") {
                                Text(
                                    state.error.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TuneColors.Warning,
                                    modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x1),
                                )
                            }
                        }
                        items(state.items, key = { it.id }) { rec ->
                            val current = playerState.item
                            val isCurrent = current != null && current.isRecording && current.recordingId == rec.id
                            RecordingRow(
                                rec = rec,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && playerState.isPlaying,
                                onClick = { if (isCurrent) player.toggle() else play(rec) },
                                onMore = { openMenu(rec) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item(key = "fine") {
                            Text(
                                "Recordings are private to your account. They can't be added to playlists, because playlists can be shared.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TuneColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x5),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- pieces

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

private val WHEN_SAME_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.getDefault())
private val WHEN_OTHER_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault())

/** "6 Dec, 4:45 pm" in local time (server time is UTC). */
internal fun whenText(serverTime: String): String {
    val at = Format.parseServerTime(serverTime) ?: return ""
    val local = ZonedDateTime.ofInstant(at, ZoneId.systemDefault())
    val fmt = if (local.year == ZonedDateTime.now().year) WHEN_SAME_YEAR else WHEN_OTHER_YEAR
    return fmt.format(local)
}

private fun versionLabel(v: String) = if (v == "cleaned") "Cleaned" else "Original"

@Composable
private fun Hero(state: RecordedSongsState) {
    val total = state.items.sumOf { it.durationMs }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x3)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(112.dp).clip(TuneShapes.md)
                    .background(Brush.linearGradient(listOf(TuneColors.Ocean, TuneColors.Fill))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.GraphicEq, null, tint = TuneColors.OnNavy, modifier = Modifier.size(56.dp))
            }
            Spacer(Modifier.width(Spacing.x4))
            Column(Modifier.weight(1f)) {
                Text("PLAYLIST", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
                Text("Your recordings", style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy)
                Spacer(Modifier.height(Spacing.x1))
                if (state.loading) {
                    SkeletonBox(Modifier.fillMaxWidth(0.7f).height(12.dp), TuneShapes.xs)
                } else {
                    val n = state.items.size
                    Text(
                        "$n ${if (n == 1) "recording" else "recordings"}" + if (total > 0) " · ${Format.totalMinutes(total)}" else "",
                        style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                    )
                }
            }
        }
        if (state.quotaBytes > 0) {
            Spacer(Modifier.height(Spacing.x4))
            val fraction by animateFloatAsState(
                (state.usedBytes.toFloat() / state.quotaBytes).coerceIn(0f, 1f), tween(Motion.LONG), label = "quota",
            )
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(TuneShapes.pill),
                color = if (fraction > 0.9f) TuneColors.Danger else TuneColors.Ocean,
                trackColor = TuneColors.Cream,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "${formatBytes(state.usedBytes)} of ${formatBytes(state.quotaBytes)} used",
                style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun RecordingRow(
    rec: RecordingOut,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playable = rec.playable != null
    Row(
        modifier
            .fillMaxWidth()
            .height(Spacing.trackRowHeight + 8.dp)
            .background(if (isCurrent) TuneColors.Sage.copy(alpha = 0.4f) else TuneColors.Paper)
            .clickable(enabled = playable, onClick = onClick)
            .padding(start = Spacing.gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Spacing.thumb), contentAlignment = Alignment.Center) {
            RecordingCover(id = rec.id, peaks = rec.peaks, size = Spacing.thumb)
            if (isCurrent) {
                Box(
                    Modifier.size(Spacing.thumb).clip(TuneShapes.sm).background(TuneColors.Fill.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { EqualizerBars(isPlaying, Modifier.size(20.dp)) }
            }
        }
        Spacer(Modifier.width(Spacing.x3))
        Column(Modifier.weight(1f)) {
            Text(rec.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    versionLabel(rec.preferred),
                    style = MaterialTheme.typography.labelSmall,
                    color = TuneColors.Navy,
                    modifier = Modifier.clip(TuneShapes.pill)
                        .background(if (rec.preferred == "cleaned") TuneColors.Sage else TuneColors.Cream)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "${whenText(rec.recordedAt)} · ${Format.duration(rec.durationMs)}",
                    style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TuneIconButton(Icons.Rounded.MoreVert, "More options for ${rec.title}", onClick = onMore)
    }
}

@Composable
private fun RecordingMenu(
    rec: RecordingOut,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onSwitch: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val other = if (rec.preferred == "cleaned") "original" else "cleaned"
    Column(Modifier.fillMaxWidth().padding(bottom = Spacing.x4)) {
        Row(Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.x3), verticalAlignment = Alignment.CenterVertically) {
            RecordingCover(id = rec.id, peaks = rec.peaks, size = 52.dp)
            Spacer(Modifier.width(Spacing.x3))
            Column(Modifier.weight(1f)) {
                Text(rec.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(whenText(rec.recordedAt), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
            }
        }
        HorizontalDivider(color = TuneColors.Divider)
        SheetRow("Play", onPlay, leading = { Icon(Icons.Rounded.PlayArrow, null, tint = TuneColors.Navy) })
        SheetRow("Rename", onRename, leading = { Icon(Icons.Rounded.Edit, null, tint = TuneColors.Navy) })
        if (rec.versions.containsKey(other)) {
            SheetRow("Play the $other version", onSwitch, leading = { Icon(Icons.Rounded.Repeat, null, tint = TuneColors.Navy) })
        }
        SheetRow("Details", onDetails, leading = { Icon(Icons.Rounded.Info, null, tint = TuneColors.Navy) })
        SheetRow("Delete", onDelete, destructive = true, leading = { Icon(Icons.Rounded.Delete, null, tint = TuneColors.Danger) })
    }
}

@Composable
private fun RecordingDetails(rec: RecordingOut, close: () -> Unit) {
    val report = remember(rec.processing) {
        runCatching { TuneJson.decodeFromJsonElement(CleanReport.serializer(), rec.processing) }.getOrNull()
            ?.takeIf { rec.processing.containsKey("version") }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x3)) {
        Text(rec.title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(Spacing.x3))
        DetailLine("Recorded", whenText(rec.recordedAt))
        DetailLine("Length", Format.duration(rec.durationMs))
        DetailLine("Plays", "${versionLabel(rec.preferred)} version")
        rec.versions.forEach { (v, f) ->
            DetailLine("${versionLabel(v)} file", "${formatBytes(f.size)} · ${f.mime.removePrefix("audio/").uppercase()}")
        }
        if (report != null) {
            Spacer(Modifier.height(Spacing.x4))
            CleanSummary(report)
        }
        Spacer(Modifier.height(Spacing.x5))
        PrimaryButton("Done", close, Modifier.fillMaxWidth())
        Spacer(Modifier.height(Spacing.x3))
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
        Spacer(Modifier.width(Spacing.x3))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = TuneColors.Navy)
    }
}
