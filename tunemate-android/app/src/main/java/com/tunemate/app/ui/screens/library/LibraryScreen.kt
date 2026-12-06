package com.tunemate.app.ui.screens.library

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.PlaylistOut
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.UserPlaylistCreate
import com.tunemate.app.core.net.UserPlaylistOut
import com.tunemate.app.core.net.UserPlaylistPatch
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.InputSpec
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
import com.tunemate.app.ui.components.HorizontalRail
import com.tunemate.app.ui.components.SectionHeader
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonCard
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.SquareCard
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

private const val FILTER_PLAYLISTS = "playlists"
private const val FILTER_HOBBY = "hobby"

/**
 * Library tab: "Library" title with create (+) and Insights, a 2×2 quick grid (Liked Songs,
 * Downloads, Recorded Songs, Recently played), a Recently played rail, then Playlists / Hobby
 * playlists chips over the list. Playlists can be created, renamed and deleted here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen() {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val listState = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(FILTER_PLAYLISTS) }

    val playlists = rememberRemote("library:playlists") { container.api.userPlaylists(fresh) }
    val hobby = rememberRemote("library:hobby") { container.hobbies.playlists() }
    val recent = rememberRemote("library:recent") { container.api.recent(12) }
    val recordings = rememberRemote("library:recordings") { container.api.recordings().items.size }
    val liked by container.likes.liked.collectAsState()
    val downloads by container.downloads.items.collectAsState()

    // The liked count needs the full list once (the shared set is otherwise only seeded).
    LaunchedEffect(Unit) {
        try {
            container.likes.refresh()
        } catch (_: ApiException) {
        }
    }
    LaunchedEffect(Unit) {
        navigator.reselect.collect { if (it == Tab.Library) listState.animateScrollToItem(0) }
    }

    fun refreshAll() {
        playlists.reload(pull = true)
        hobby.reload()
        recent.reload()
        recordings.reload()
        scope.launch {
            try {
                container.likes.refresh()
            } catch (_: ApiException) {
            }
        }
    }

    fun create() {
        navigator.showDialog(
            DialogSpec(
                title = "New playlist",
                input = InputSpec("Name", maxLength = 120),
                confirmLabel = "Create",
                onConfirm = { name ->
                    scope.launch {
                        try {
                            val made = container.api.createPlaylist(UserPlaylistCreate(name = name))
                            playlists.update { list -> listOf(made.toOut()) + list.filterNot { it.id == made.id } }
                            navigator.navigate(Route.UserPlaylist(made.id, openAddSongs = true))
                        } catch (e: ApiException) {
                            toast.showError(e)
                            if (e.isWaking) playlists.reload()
                        }
                    }
                },
            )
        )
    }

    fun rename(p: UserPlaylistOut) {
        navigator.showDialog(
            DialogSpec(
                title = "Rename playlist",
                input = InputSpec("Name", initial = p.name, maxLength = 120),
                confirmLabel = "Save",
                onConfirm = { name ->
                    if (name != p.name) scope.launch {
                        try {
                            val d = container.api.patchPlaylist(p.id, UserPlaylistPatch(name = name))
                            playlists.update { list -> listOf(d.toOut()) + list.filterNot { it.id == d.id } }
                            toast.show("Renamed to ${d.name}", ToastKind.Ok)
                        } catch (e: ApiException) {
                            toast.showError(e) { rename(p) }
                        }
                    }
                },
            )
        )
    }

    fun delete(p: UserPlaylistOut) {
        navigator.showDialog(
            DialogSpec(
                title = "Delete “${p.name}”?",
                message = "This can't be undone. Its share link stops working too.",
                confirmLabel = "Delete",
                destructive = true,
                onConfirm = {
                    val before = playlists.data
                    playlists.update { list -> list.filterNot { it.id == p.id } }
                    scope.launch {
                        try {
                            container.api.deletePlaylist(p.id)
                            LibraryMemory.remove(container.session.userId, "playlist:${p.id}")
                            toast.show("Deleted ${p.name}", ToastKind.Ok)
                        } catch (e: ApiException) {
                            if (before != null && !e.isNotFound) playlists.set(before)
                            toast.showError(e)
                            playlists.reload()
                        }
                    }
                },
            )
        )
    }

    fun more(p: UserPlaylistOut) {
        navigator.openOverlay(Overlay.Sheet(tag = "playlist-more") { dismiss ->
            Column(Modifier.padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(p.coverUrl, p.id, Modifier.size(Spacing.thumb), shape = TuneShapes.sm)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(songs(p.trackCount), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                    }
                }
                SheetRow("Open", { dismiss(); navigator.navigate(Route.UserPlaylist(p.id)) }, leading = { Icon(Icons.Rounded.LibraryMusic, null, tint = TuneColors.Navy) })
                SheetRow("Add songs", { dismiss(); navigator.navigate(Route.UserPlaylist(p.id, openAddSongs = true)) }, leading = { Icon(Icons.Rounded.Add, null, tint = TuneColors.Navy) })
                SheetRow("Rename", { dismiss(); rename(p) }, leading = { Icon(Icons.Rounded.Edit, null, tint = TuneColors.Navy) })
                SheetRow("Delete playlist", { dismiss(); delete(p) }, destructive = true, leading = { Icon(Icons.Rounded.DeleteOutline, null, tint = TuneColors.Danger) })
            }
        })
    }

    val layoutDirection = LocalLayoutDirection.current
    TunePullToRefreshBox(
        isRefreshing = playlists.refreshing,
        onRefresh = { refreshAll() },
        modifier = Modifier.fillMaxSize().background(Backdrop.page),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = chrome.calculateStartPadding(layoutDirection),
                end = chrome.calculateEndPadding(layoutDirection),
                bottom = chrome.calculateBottomPadding() + 16.dp,
            ),
        ) {
            item(key = "header") {
                Row(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = Spacing.gutter, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Library", style = MaterialTheme.typography.displaySmall, color = TuneColors.Navy, modifier = Modifier.weight(1f))
                    TuneIconButton(Icons.Rounded.Insights, "Insights", onClick = { navigator.navigate(Route.Insights) })
                    TuneIconButton(Icons.Rounded.Add, "Create playlist", onClick = { create() }, filled = true)
                }
            }

            item(key = "quick") {
                Column(Modifier.padding(horizontal = Spacing.gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                        QuickTile(Icons.Rounded.Favorite, "Liked Songs", songs(liked.size), Modifier.weight(1f), TuneColors.Primary) { navigator.navigate(Route.Liked) }
                        QuickTile(Icons.Rounded.Download, "Downloads", "${songs(downloads.size)} on this phone", Modifier.weight(1f), TuneColors.Ocean) { navigator.navigate(Route.Downloads) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.gridGap)) {
                        QuickTile(
                            Icons.Rounded.GraphicEq, "Recorded Songs",
                            recordings.data?.let { if (it == 1) "1 recording" else "$it recordings" } ?: "Songs you recorded",
                            Modifier.weight(1f), TuneColors.Teal,
                        ) { navigator.navigate(Route.RecordedSongs) }
                        QuickTile(Icons.Rounded.History, "Recently played", recent.data?.let { if (it.isEmpty()) "Nothing yet" else "Pick up again" } ?: "Your last plays", Modifier.weight(1f), TuneColors.Plum) { navigator.navigate(Route.Recent) }
                    }
                }
            }

            val recentTracks = recent.data.orEmpty()
            if (recent.loading || recentTracks.isNotEmpty()) {
                item(key = "recent") {
                    Column(Modifier.padding(top = Spacing.section - 8.dp)) {
                        SectionHeader("Recently played", onSeeAll = { navigator.navigate(Route.Recent) })
                        Spacer(Modifier.height(Spacing.headerToContent))
                        if (recent.loading) {
                            HorizontalRail { items(4) { SkeletonCard(size = 120.dp) } }
                        } else {
                            RecentRail(recentTracks) { i -> player.playTracks(recentTracks, i, "recent") }
                        }
                    }
                }
            }

            item(key = "chips") {
                Row(
                    Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.section, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val pc = playlists.data?.size
                    val hc = hobby.data?.size
                    TuneChip(if (pc != null) "Playlists $pc" else "Playlists", filter == FILTER_PLAYLISTS, { filter = FILTER_PLAYLISTS })
                    TuneChip(if (hc != null) "Hobby playlists $hc" else "Hobby playlists", filter == FILTER_HOBBY, { filter = FILTER_HOBBY })
                }
            }

            if (filter == FILTER_PLAYLISTS) {
                val list = playlists.data
                when {
                    list == null && playlists.error != null -> item(key = "pl-error") {
                        ErrorState(playlists.error!!.message, onRetry = { playlists.reload() }, offline = playlists.error!!.isOffline)
                    }
                    list == null -> items(4, key = { "pl-skel-$it" }) { SkeletonTrackRow() }
                    list.isEmpty() -> item(key = "pl-empty") {
                        EmptyState(
                            Icons.Rounded.LibraryMusic, "No playlists of your own yet",
                            "Create one and add songs you love.", "Create playlist", { create() },
                        )
                    }
                    else -> {
                        items(list, key = { "pl-${it.id}" }) { p ->
                            CollectionRow(
                                title = p.name,
                                meta = songs(p.trackCount) + (Format.relative(p.updatedAt).takeIf { it.isNotEmpty() }?.let { " · updated ${it.lowercase()}" } ?: ""),
                                coverUrl = p.coverUrl, seed = p.id,
                                modifier = Modifier.animateItem(),
                                onClick = { navigator.navigate(Route.UserPlaylist(p.id)) },
                                onMore = { more(p) },
                            )
                        }
                        item(key = "pl-create") { CreateTile("Create playlist") { create() } }
                    }
                }
            } else {
                val list = hobby.data
                when {
                    list == null && hobby.error != null -> item(key = "hb-error") {
                        ErrorState(hobby.error!!.message, onRetry = { hobby.reload() }, offline = hobby.error!!.isOffline)
                    }
                    list == null -> items(4, key = { "hb-skel-$it" }) { SkeletonTrackRow() }
                    list.isEmpty() -> item(key = "hb-empty") {
                        EmptyState(
                            Icons.Rounded.AutoAwesome, "No hobby playlists yet",
                            "Tell TuneMate about your day and it builds playlists for each activity.",
                            "Describe your routine", { navigator.navigate(Route.HobbyInput) },
                        )
                    }
                    else -> {
                        items(list, key = { "hb-${it.id}" }) { p: PlaylistOut ->
                            CollectionRow(
                                title = p.name,
                                meta = songs(p.trackCount) + (Format.relative(p.generatedAt).takeIf { it.isNotEmpty() }?.let { " · made ${it.lowercase()}" } ?: ""),
                                coverUrl = p.coverUrl, seed = p.id,
                                modifier = Modifier.animateItem(),
                                onClick = { navigator.navigate(Route.HobbyPlaylist(p.id)) },
                                onMore = null,
                            )
                        }
                        item(key = "hb-add") { CreateTile("Add a routine") { navigator.navigate(Route.HobbyInput) } }
                    }
                }
            }
        }
    }
}

private fun com.tunemate.app.core.net.UserPlaylistDetail.toOut() = UserPlaylistOut(
    id = id, name = name, description = description, coverUrl = coverUrl, trackCount = trackCount,
    createdAt = createdAt, updatedAt = updatedAt,
)

@Composable
private fun QuickTile(icon: ImageVector, title: String, subtitle: String, modifier: Modifier, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    SurfaceCard(modifier.height(112.dp), onClick = onClick, padding = 14.dp) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(36.dp).clip(TuneShapes.circle).background(tint), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = TuneColors.OnNavy, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RecentRail(tracks: List<TrackOut>, onPlay: (Int) -> Unit) {
    // Keyed rows keep the old first item in view when a newer play is prepended, which left the
    // rail scrolled past the newest songs (QA screens D7). The newest play always leads.
    val railState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(tracks.firstOrNull()?.id) { railState.scrollToItem(0) }
    HorizontalRail(state = railState) {
        items(tracks.size, key = { tracks[it].id }) { i ->
            val t = tracks[i]
            SquareCard(
                title = t.title, coverUrl = t.coverUrl, seedId = t.id,
                onClick = { onPlay(i) }, subtitle = t.artist, size = 120.dp,
            )
        }
    }
}

/** 64 dp row with a 48 dp cover, title, meta, chevron or more. */
@Composable
private fun CollectionRow(
    title: String,
    meta: String,
    coverUrl: String?,
    seed: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().height(Spacing.trackRowHeight)
            .pressScale(interaction)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
            .padding(start = Spacing.gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(coverUrl, seed, Modifier.size(Spacing.thumb), shape = TuneShapes.sm)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null) TuneIconButton(Icons.Rounded.MoreVert, "More", onClick = onMore)
        else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TuneColors.TextSecondary, modifier = Modifier.padding(end = 12.dp))
    }
}

/** Dashed-outline "create" tile at the end of a list. */
@Composable
private fun CreateTile(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val outline = TuneColors.Taupe
    Row(
        Modifier.padding(horizontal = Spacing.gutter, vertical = 12.dp).fillMaxWidth().height(Spacing.trackRowHeight)
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .drawBehind {
                drawRoundRect(
                    color = outline,
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()))),
                )
            }
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(TuneShapes.circle).background(TuneColors.Cream), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, null, tint = TuneColors.Navy)
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
    }
}
