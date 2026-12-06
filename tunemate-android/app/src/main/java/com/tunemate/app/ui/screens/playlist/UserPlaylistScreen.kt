package com.tunemate.app.ui.screens.playlist

import com.tunemate.app.ui.theme.Backdrop
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.UserPlaylistDetail
import com.tunemate.app.core.net.UserPlaylistPatch
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.navigation.DialogSpec
import com.tunemate.app.navigation.InputSpec
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Overlay
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.CropShape
import com.tunemate.app.ui.components.ImageCropSheet
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.CollectionPlayFab
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.ScreenHeader
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SheetRow
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneChip
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.pressScale
import com.tunemate.app.ui.screens.library.BandTopBar
import com.tunemate.app.ui.screens.library.DownloadAllButton
import com.tunemate.app.ui.screens.library.LibraryMemory
import com.tunemate.app.ui.screens.library.rememberRemote
import com.tunemate.app.ui.screens.library.showError
import com.tunemate.app.ui.screens.library.songs
import com.tunemate.app.ui.screens.library.totalLength
import com.tunemate.app.ui.sheets.TrackActionsSheet
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/**
 * One hand-made playlist (F-060..F-064): cover (tap to change), name, description, "N songs ·
 * 42 min". Play / Shuffle / Add songs / Download all / Share / more (rename, description, cover,
 * edit order, delete). Rows: more → song actions + "Remove from this playlist" (Undo). "Edit
 * order" mode: drag handles and up/down arrows, optimistic with rollback; the play queue follows
 * when it is this playlist and shuffle is off. openAddSongs opens the search-and-add panel once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserPlaylistScreen(route: Route.UserPlaylist) {
    val container = LocalAppContainer.current
    val api = container.api
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val listState = rememberLazyListState()
    val playContext = "playlist:${route.id}"

    val remote = rememberRemote("playlist:${route.id}") { api.userPlaylist(route.id, fresh) }
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val downloads by container.downloads.items.collectAsState()
    val downloadedIds = remember(downloads) { downloads.map { it.track.id }.toSet() }

    var editOrder by rememberSaveable { mutableStateOf(false) }
    var openedAdd by rememberSaveable { mutableStateOf(false) }
    var coverBusy by remember { mutableStateOf(false) }

    // Drag state (edit order mode).
    var dragOrder by remember { mutableStateOf<List<TrackOut>?>(null) }
    var dragStart by remember { mutableStateOf<List<TrackOut>?>(null) }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }

    BackGuard(enabled = editOrder) { editOrder = false }

    val detail = remote.data

    // ------------------------------------------------------------ actions

    fun patch(body: UserPlaylistPatch, ok: String? = null) {
        scope.launch {
            try {
                remote.set(api.patchPlaylist(route.id, body))
                if (ok != null) toast.show(ok, ToastKind.Ok)
            } catch (e: ApiException) {
                toast.showError(e) { patch(body, ok) }
            }
        }
    }

    // F-061 / F-135: pick, then crop (pan and zoom) to a 400 px square before saving.
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            navigator.openOverlay(
                Overlay.Sheet(tag = "cover-crop") { dismiss ->
                    ImageCropSheet(
                        uri = uri,
                        shape = CropShape.Square,
                        outPx = 400,
                        title = "Playlist cover",
                        confirmLabel = "Use picture",
                        onCropped = { dataUrl ->
                            coverBusy = true
                            try {
                                remote.set(api.patchPlaylist(route.id, UserPlaylistPatch(coverImage = dataUrl)))
                                toast.show("Cover updated", ToastKind.Ok)
                            } finally {
                                coverBusy = false
                            }
                        },
                        dismiss = dismiss,
                    )
                }
            )
        }
    }

    fun changeCover() = pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    fun rename(d: UserPlaylistDetail) = navigator.showDialog(
        DialogSpec(
            title = "Rename playlist",
            input = InputSpec("Name", initial = d.name, maxLength = 120),
            confirmLabel = "Save",
            onConfirm = { name -> if (name != d.name) patch(UserPlaylistPatch(name = name), "Renamed") },
        )
    )

    fun describe(d: UserPlaylistDetail) = navigator.showDialog(
        DialogSpec(
            title = if (d.description.isNullOrBlank()) "Add a description" else "Edit description",
            input = InputSpec("Description", initial = d.description.orEmpty(), maxLength = 500, singleLine = false),
            confirmLabel = "Save",
            onConfirm = { text -> if (text != d.description) patch(UserPlaylistPatch(description = text)) },
        )
    )

    fun delete(d: UserPlaylistDetail) = navigator.showDialog(
        DialogSpec(
            title = "Delete “${d.name}”?",
            message = "This can't be undone. Its share link stops working too.",
            confirmLabel = "Delete playlist",
            destructive = true,
            onConfirm = {
                scope.launch {
                    try {
                        api.deletePlaylist(route.id)
                        LibraryMemory.remove(container.session.userId, "playlist:${route.id}")
                        toast.show("Deleted ${d.name}", ToastKind.Ok)
                        navigator.pop()
                    } catch (e: ApiException) {
                        if (e.isNotFound) navigator.pop() else toast.showError(e)
                    }
                }
            },
        )
    )

    fun openAddSongs(d: UserPlaylistDetail) {
        val existing = d.tracks.map { it.id }.toSet()
        navigator.openOverlay(Overlay.Sheet(tag = "add-songs") { dismiss ->
            AddSongsSheet(
                playlistId = route.id,
                playlistName = d.name,
                existingIds = existing,
                onAdded = { updated, n ->
                    remote.set(updated)
                    toast.show("Added ${songs(n)} to ${updated.name}", ToastKind.Ok)
                },
                dismiss = dismiss,
            )
        })
    }

    fun openShare(d: UserPlaylistDetail) {
        navigator.openOverlay(Overlay.Sheet(tag = "share-playlist") { dismiss ->
            PlaylistShareSheet(
                playlistId = route.id,
                playlistName = d.name,
                initialToken = d.shareToken,
                onTokenChange = { token -> remote.update { it.copy(shareToken = token) } },
                dismiss = dismiss,
            )
        })
    }

    /** Moves the play queue the same way when it is this playlist and shuffle is off. */
    fun followQueue(@Suppress("UNUSED_PARAMETER") movedId: Long, after: List<TrackOut>) {
        player.followReorder(playContext, after.map { it.id })
    }

    fun commitOrder(before: List<TrackOut>, after: List<TrackOut>, movedId: Long) {
        if (before.map { it.id } == after.map { it.id }) return
        val old = remote.data ?: return
        remote.set(old.copy(tracks = after))
        followQueue(movedId, after)
        scope.launch {
            try {
                remote.set(api.reorderPlaylist(route.id, after.map { it.id }))
            } catch (e: ApiException) {
                remote.set(old)
                followQueue(movedId, before)
                toast.showError(e)
            }
        }
    }

    fun move(index: Int, by: Int) {
        val list = remote.data?.tracks ?: return
        val to = index + by
        if (index !in list.indices || to !in list.indices) return
        val after = list.toMutableList().apply { add(to, removeAt(index)) }
        commitOrder(list, after, list[index].id)
    }

    fun removeTrack(t: TrackOut) {
        val old = remote.data ?: return
        val oldIds = old.tracks.map { it.id }
        remote.set(old.copy(tracks = old.tracks.filterNot { it.id == t.id }, trackCount = (old.trackCount - 1).coerceAtLeast(0)))
        scope.launch {
            try {
                remote.set(api.removePlaylistTrack(route.id, t.id))
                toast.showAction("Removed from ${old.name}", "Undo") {
                    container.appScope.launch {
                        try {
                            api.addPlaylistTracks(route.id, listOf(t.id))
                            val restored = api.reorderPlaylist(route.id, oldIds)
                            LibraryMemory.put(container.session.userId, "playlist:${route.id}", restored)
                            remote.set(restored)
                        } catch (e: ApiException) {
                            toast.showError(e)
                            remote.reload()
                        }
                    }
                }
            } catch (e: ApiException) {
                remote.set(old)
                toast.showError(e) { removeTrack(t) }
            }
        }
    }

    fun rowMore(t: TrackOut) {
        navigator.openOverlay(Overlay.Sheet(tag = "playlist-track") { dismiss ->
            Column {
                TrackActionsSheet(t, playContext, dismiss)
                SheetRow(
                    "Remove from this playlist", { dismiss(); removeTrack(t) }, destructive = true,
                    leading = { Icon(Icons.Rounded.RemoveCircleOutline, null, tint = TuneColors.Danger) },
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        })
    }

    fun more(d: UserPlaylistDetail) {
        val ownCover = d.coverUrl?.startsWith("data:") == true
        navigator.openOverlay(Overlay.Sheet(tag = "playlist-options") { dismiss ->
            Column(Modifier.padding(bottom = 12.dp)) {
                Text(d.name, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 8.dp))
                val icon: @Composable (androidx.compose.ui.graphics.vector.ImageVector) -> Unit = { Icon(it, null, tint = TuneColors.Navy) }
                SheetRow("Rename", { dismiss(); rename(d) }, leading = { icon(Icons.Rounded.Edit) })
                SheetRow(if (d.description.isNullOrBlank()) "Add a description" else "Edit description", { dismiss(); describe(d) }, leading = { icon(Icons.Rounded.Description) })
                if (!d.description.isNullOrBlank()) {
                    SheetRow("Remove description", { dismiss(); patch(UserPlaylistPatch(description = ""), "Description removed") }, leading = { icon(Icons.Rounded.RemoveCircleOutline) })
                }
                SheetRow("Change cover", { dismiss(); changeCover() }, leading = { icon(Icons.Rounded.AddPhotoAlternate) })
                if (ownCover) {
                    SheetRow("Use song artwork", { dismiss(); patch(UserPlaylistPatch(coverImage = ""), "Cover reset") }, leading = { icon(Icons.Rounded.Image) })
                }
                if (d.tracks.size > 1) {
                    SheetRow("Edit order", { dismiss(); editOrder = true }, leading = { icon(Icons.Rounded.SwapVert) })
                }
                SheetRow(if (d.shareToken != null) "Sharing" else "Share", { dismiss(); openShare(d) }, leading = { icon(Icons.Rounded.Share) })
                SheetRow("Delete playlist", { dismiss(); delete(d) }, destructive = true, leading = { Icon(Icons.Rounded.DeleteOutline, null, tint = TuneColors.Danger) })
            }
        })
    }

    // Straight after creating a playlist, open the song picker once.
    LaunchedEffect(detail != null) {
        val d = remote.data
        if (route.openAddSongs && !openedAdd && d != null) {
            openedAdd = true
            openAddSongs(d)
        }
    }

    // ------------------------------------------------------------ drag reorder

    fun startDrag(id: Long) {
        val list = remote.data?.tracks ?: return
        dragStart = list
        dragOrder = list
        draggingId = id
        dragDelta = 0f
    }

    fun dragBy(dy: Float) {
        val id = draggingId ?: return
        val order = dragOrder ?: return
        dragDelta += dy
        val items = listState.layoutInfo.visibleItemsInfo
        val me = items.firstOrNull { it.key == id } ?: return
        val index = order.indexOfFirst { it.id == id }
        if (index < 0) return
        val center = me.offset + dragDelta + me.size / 2f
        if (dragDelta > 0 && index < order.lastIndex) {
            val next = items.firstOrNull { it.key == order[index + 1].id } ?: return
            if (center > next.offset + next.size / 2f) {
                dragOrder = order.toMutableList().apply { add(index + 1, removeAt(index)) }
                dragDelta -= next.size
            }
        } else if (dragDelta < 0 && index > 0) {
            val prev = items.firstOrNull { it.key == order[index - 1].id } ?: return
            if (center < prev.offset + prev.size / 2f) {
                dragOrder = order.toMutableList().apply { add(index - 1, removeAt(index)) }
                dragDelta += prev.size
            }
        }
    }

    fun endDrag() {
        val id = draggingId
        val before = dragStart
        val after = dragOrder
        draggingId = null
        dragDelta = 0f
        dragStart = null
        dragOrder = null
        if (id != null && before != null && after != null) commitOrder(before, after, id)
    }

    // ------------------------------------------------------------ UI

    val error = remote.error
    if (detail == null && error?.isNotFound == true) {
        Column(Modifier.fillMaxSize().background(Backdrop.page)) {
            ScreenHeader("Playlist")
            EmptyState(
                Icons.Rounded.LibraryMusic, "This playlist is gone",
                "It may have been deleted on another device.", "Back to Library", { navigator.pop() },
            )
        }
        return
    }

    TunePullToRefreshBox(
        isRefreshing = remote.refreshing,
        onRefresh = { remote.reload(pull = true) },
        modifier = Modifier.fillMaxSize().background(Backdrop.page),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = chrome.calculateBottomPadding() + 16.dp),
            userScrollEnabled = draggingId == null,
        ) {
            item(key = "top") {
                BandTopBar(TuneColors.Navy) {
                    if (detail != null) {
                        if (editOrder) {
                            TuneChip("Done", selected = true, onClick = { editOrder = false }, modifier = Modifier.padding(end = 8.dp))
                        } else {
                            TuneIconButton(
                                if (detail.shareToken != null) Icons.Rounded.Link else Icons.Rounded.Share,
                                if (detail.shareToken != null) "Shared" else "Share",
                                onClick = { openShare(detail) },
                                tint = if (detail.shareToken != null) TuneColors.Ocean else TuneColors.Navy,
                            )
                            TuneIconButton(Icons.Rounded.MoreVert, "More", onClick = { more(detail) })
                        }
                    }
                }
            }

            item(key = "hero") {
                if (detail == null && error == null) HeroSkeleton()
                else if (detail != null) Hero(detail, coverBusy, onCover = { changeCover() }, onDescribe = { describe(detail) })
            }

            if (detail == null && error != null) {
                item(key = "error") { ErrorState(error.message, onRetry = { remote.reload() }, offline = error.isOffline) }
            } else if (detail == null) {
                items(6, contentType = { "skeleton" }) { SkeletonTrackRow() }
            } else {
                val tracks = dragOrder ?: detail.tracks
                item(key = "actions") {
                    Column(Modifier.animateContentSize()) {
                        AnimatedVisibility(!editOrder) {
                            Column {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CollectionPlayFab(playContext = playContext, onPlay = { player.playTracks(detail.tracks, 0, playContext) })
                                    SecondaryButton("Shuffle", { player.playTracks(detail.tracks, 0, playContext, shuffle = true) }, icon = Icons.Rounded.Shuffle, enabled = detail.tracks.isNotEmpty())
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter).padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    SecondaryButton("Add songs", { openAddSongs(detail) }, icon = Icons.AutoMirrored.Rounded.PlaylistAdd)
                                    DownloadAllButton(detail.tracks)
                                }
                            }
                        }
                        AnimatedVisibility(editOrder) {
                            Text(
                                "Drag the handle or use the arrows to change the order.",
                                style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 12.dp),
                            )
                        }
                    }
                }

                if (tracks.isEmpty()) {
                    item(key = "empty") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            val interaction = remember { MutableInteractionSource() }
                            Box(
                                Modifier.size(96.dp).pressScale(interaction).clip(TuneShapes.circle).background(TuneColors.Cream)
                                    .clickable(interaction, androidx.compose.material3.ripple()) { openAddSongs(detail) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Add, "Add songs", tint = TuneColors.Navy, modifier = Modifier.size(48.dp)) }
                            Spacer(Modifier.height(16.dp))
                            Text("No songs yet", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                            Spacer(Modifier.height(16.dp))
                            PrimaryButton("Add songs", { openAddSongs(detail) }, icon = Icons.AutoMirrored.Rounded.PlaylistAdd)
                        }
                    }
                } else {
                    itemsIndexed(tracks, key = { _, t -> t.id }, contentType = { _, _ -> "track" }) { i, t ->
                        val dragging = draggingId == t.id
                        val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, Motion.lift(), label = "lift")
                        val rowModifier = if (dragging) {
                            Modifier.zIndex(1f).graphicsLayer { translationY = dragDelta; scaleX = 1.02f; scaleY = 1.02f }
                                .shadow(elevation, TuneShapes.sm).background(TuneColors.Surface)
                        } else {
                            Modifier.animateItem()
                        }
                        val current = playerState.item?.trackId == t.id && playerState.item?.context == playContext
                        if (editOrder) {
                            TrackRow(
                                track = t,
                                onClick = {},
                                modifier = rowModifier,
                                isCurrent = current,
                                isPlaying = current && playerState.isPlaying,
                                downloaded = t.id in downloadedIds,
                                trailing = {
                                    TuneIconButton(Icons.Rounded.KeyboardArrowUp, "Move up", onClick = { move(i, -1) }, enabled = i > 0 && draggingId == null)
                                    TuneIconButton(Icons.Rounded.KeyboardArrowDown, "Move down", onClick = { move(i, 1) }, enabled = i < tracks.lastIndex && draggingId == null)
                                    Box(
                                        Modifier.size(48.dp).pointerInput(t.id) {
                                            detectDragGestures(
                                                onDragStart = { startDrag(t.id) },
                                                onDrag = { change, amount -> change.consume(); dragBy(amount.y) },
                                                onDragEnd = { endDrag() },
                                                onDragCancel = { endDrag() },
                                            )
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = TuneColors.TextSecondary) }
                                },
                            )
                        } else {
                            TrackRow(
                                track = t,
                                onClick = { player.playTracks(detail.tracks, i, playContext) },
                                modifier = rowModifier,
                                isCurrent = current,
                                isPlaying = current && playerState.isPlaying,
                                showLike = true,
                                downloaded = t.id in downloadedIds,
                                onMore = { rowMore(t) },
                            )
                        }
                    }
                    item(key = "edit-hint") {
                        Column {
                        AnimatedVisibility(!editOrder && tracks.size > 1) {
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
                                TuneChip("Edit order", selected = false, onClick = { editOrder = true }, leading = {
                                    Icon(Icons.Rounded.SwapVert, null, tint = TuneColors.Navy, modifier = Modifier.size(16.dp))
                                })
                            }
                        }
                        AnimatedVisibility(editOrder) {
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
                                TuneChip("Done", selected = true, onClick = { editOrder = false })
                            }
                        }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(d: UserPlaylistDetail, coverBusy: Boolean, onCover: () -> Unit, onDescribe: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth(0.6f).widthIn(max = 260.dp).aspectRatio(1f)
                .pressScale(interaction)
                .shadow(12.dp, TuneShapes.md)
                .clip(TuneShapes.md)
                .clickable(interaction, androidx.compose.material3.ripple(), onClick = onCover),
        ) {
            Artwork(d.coverUrl ?: d.tracks.firstOrNull()?.coverUrl, d.id, Modifier.fillMaxSize(), shape = TuneShapes.md, contentDescription = "Playlist cover")
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp).size(36.dp).clip(TuneShapes.circle).background(TuneColors.Fill.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center,
            ) {
                if (coverBusy) CircularProgressIndicator(Modifier.size(18.dp), color = TuneColors.OnNavy, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.AddPhotoAlternate, "Change cover", tint = TuneColors.OnNavy, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("YOUR PLAYLIST", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
        Text(d.name, style = MaterialTheme.typography.headlineMedium, color = TuneColors.Navy, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (!d.description.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                d.description, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, textAlign = TextAlign.Center,
                modifier = Modifier.clip(TuneShapes.xs).clickable(onClick = onDescribe).padding(4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        val meta = listOfNotNull(songs(d.tracks.size), totalLength(d.tracks), if (d.shareToken != null) "Shared" else null).joinToString(" · ")
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (d.shareToken != null) {
                Icon(Icons.Rounded.Check, null, tint = TuneColors.Success, modifier = Modifier.size(14.dp))
                Spacer(Modifier.size(4.dp))
            }
            Text(meta, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        }
    }
}

@Composable
private fun HeroSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
        SkeletonBox(Modifier.fillMaxWidth(0.6f).widthIn(max = 260.dp).aspectRatio(1f), TuneShapes.md)
        Spacer(Modifier.height(16.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.5f).height(24.dp), TuneShapes.xs)
        Spacer(Modifier.height(8.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.3f).height(12.dp), TuneShapes.xs)
    }
}
