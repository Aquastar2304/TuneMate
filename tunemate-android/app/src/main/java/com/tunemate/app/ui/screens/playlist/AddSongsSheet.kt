package com.tunemate.app.ui.screens.playlist

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.TrackOut
import com.tunemate.app.core.net.UserPlaylistDetail
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.theme.Motion
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PAGE = 40

/**
 * Search-and-add panel for one playlist (F-062): search the catalogue as you type (playable
 * songs only), tick as many as you like, "Add N songs" in one call. Songs already in the
 * playlist show "Added" and can't be picked again. Back with a selection first clears it.
 */
@Composable
internal fun AddSongsSheet(
    playlistId: Long,
    playlistName: String,
    existingIds: Set<Long>,
    onAdded: (UserPlaylistDetail, Int) -> Unit,
    dismiss: () -> Unit,
) {
    val api = LocalAppContainer.current.api
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val results = remember { mutableStateListOf<TrackOut>() }
    var total by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<ApiException?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var addProblem by remember { mutableStateOf<String?>(null) }
    val picked = remember { mutableStateListOf<Long>() }
    val listState = rememberLazyListState()

    BackGuard(enabled = picked.isNotEmpty() && !busy) { picked.clear() }

    suspend fun fetch(q: String, offset: Int) = api.catalogueTracks(
        q = q.trim().ifBlank { null },
        sort = if (q.isBlank()) "recent" else "title",
        playableOnly = true,
        limit = PAGE,
        offset = offset,
    )

    // Search as you type, a moment after the last key.
    LaunchedEffect(query, attempt) {
        if (query.isNotBlank()) delay(250)
        loading = true
        problem = null
        try {
            val page = fetch(query, 0)
            results.clear()
            results.addAll(page.tracks)
            total = page.total.coerceAtLeast(page.tracks.size)
            listState.scrollToItem(0)
        } catch (e: ApiException) {
            problem = e
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || loading) return
        loadingMore = true
        val q = query
        scope.launch {
            try {
                val page = fetch(q, results.size)
                if (q == query) {
                    val seen = results.map { it.id }.toSet()
                    results.addAll(page.tracks.filterNot { it.id in seen })
                    total = page.total
                }
            } catch (e: ApiException) {
                addProblem = e.message
            } finally {
                loadingMore = false
            }
        }
    }

    fun add() {
        if (picked.isEmpty() || busy) return
        busy = true
        addProblem = null
        val ids = picked.toList()
        scope.launch {
            try {
                val updated = api.addPlaylistTracks(playlistId, ids)
                onAdded(updated, ids.size)
                dismiss()
            } catch (e: ApiException) {
                addProblem = e.message
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Add songs", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
                Text("to $playlistName", style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TuneIconButton(Icons.Rounded.Close, "Close", onClick = dismiss)
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(100) },
            placeholder = { Text("Search songs or artists") },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TuneColors.TextSecondary) },
            trailingIcon = if (query.isNotEmpty()) {
                { TuneIconButton(Icons.Rounded.Close, "Clear", onClick = { query = "" }, size = 40.dp, iconSize = 20.dp) }
            } else null,
            singleLine = true,
            shape = TuneShapes.pill,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = TuneColors.Navy, unfocusedBorderColor = TuneColors.Taupe,
                cursorColor = TuneColors.Navy, focusedContainerColor = TuneColors.Paper, unfocusedContainerColor = TuneColors.Paper,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = 8.dp),
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && results.isEmpty() -> Column { repeat(6) { SkeletonTrackRow() } }
                problem != null && results.isEmpty() -> ErrorState(problem!!.message, onRetry = { attempt++ }, offline = problem!!.isOffline)
                results.isEmpty() -> EmptyState(Icons.Rounded.SearchOff, "No songs found", "Try another title or artist.")
                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().alpha(if (loading) 0.6f else 1f)) {
                    items(results, key = { it.id }) { t ->
                        val already = t.id in existingIds
                        val on = t.id in picked
                        PickRow(t, already, on, Modifier.animateItem()) {
                            if (!already) {
                                if (on) picked.remove(t.id) else picked.add(t.id)
                            }
                        }
                    }
                    if (results.size < total) {
                        item(key = "more") {
                            LaunchedEffect(results.size) { loadMore() }
                            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                if (loadingMore) SkeletonTrackRow() else TuneTextButton("Load more", { loadMore() })
                            }
                        }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(TuneColors.Surface).padding(horizontal = Spacing.gutter, vertical = 12.dp)) {
            if (addProblem != null) {
                Text(addProblem!!, style = MaterialTheme.typography.labelMedium, color = TuneColors.Danger, modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (picked.isNotEmpty()) TuneTextButton("Clear", { picked.clear() })
                PrimaryButton(
                    text = when (picked.size) {
                        0 -> "Select songs"
                        1 -> "Add 1 song"
                        else -> "Add ${picked.size} songs"
                    },
                    onClick = { add() },
                    enabled = picked.isNotEmpty(),
                    loading = busy,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PickRow(track: TrackOut, already: Boolean, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) TuneColors.Sage.copy(alpha = 0.35f) else TuneColors.Surface, tween(Motion.SHORT), label = "pickBg")
    Row(
        modifier.fillMaxWidth().height(Spacing.trackRowHeight).background(bg)
            .clickable(enabled = !already, onClick = onClick)
            .alpha(if (already) 0.55f else 1f)
            .padding(horizontal = Spacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(track.coverUrl, track.id, Modifier.size(Spacing.thumb), style = track.styles.firstOrNull(), shape = TuneShapes.sm)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (already) {
            Text("ADDED", style = MaterialTheme.typography.labelSmall, color = TuneColors.Success)
        } else {
            val fill by animateColorAsState(if (on) TuneColors.Primary else TuneColors.Surface, tween(Motion.SHORT), label = "pickFill")
            Box(
                Modifier.size(24.dp).clip(TuneShapes.circle).background(fill)
                    .then(if (on) Modifier else Modifier.border(1.5.dp, TuneColors.Taupe, TuneShapes.circle)),
                contentAlignment = Alignment.Center,
            ) {
                if (on) Icon(Icons.Rounded.Check, null, tint = TuneColors.OnNavy, modifier = Modifier.size(16.dp))
            }
        }
    }
}
