package com.tunemate.app.ui.sheets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.UserPlaylistCreate
import com.tunemate.app.core.net.UserPlaylistOut
import com.tunemate.app.navigation.BackGuard
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SkeletonTrackRow
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.ToastMessage
import com.tunemate.app.ui.components.TuneTextButton
import com.tunemate.app.ui.screens.library.songs
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

/**
 * Add songs to one of your playlists: a "New playlist" row that expands into an inline name field
 * (creates the playlist with the songs in it), then your playlists. Tapping one adds the songs
 * (duplicates are skipped by the server) and toasts "Added to <name>" with an Open action.
 */
@Composable
fun AddToPlaylistSheet(trackIds: List<Long>, dismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()

    var playlists by remember { mutableStateOf<List<UserPlaylistOut>?>(null) }
    var problem by remember { mutableStateOf<ApiException?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var busyId by remember { mutableStateOf<Long?>(null) }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var createBusy by remember { mutableStateOf(false) }
    var createProblem by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(attempt) {
        problem = null
        try {
            playlists = container.api.userPlaylists()
        } catch (e: ApiException) {
            problem = e
        }
    }

    // Back first closes the inline field (keeps the sheet), then closes the sheet.
    BackGuard(enabled = creating) {
        creating = false
        name = ""
        createProblem = null
    }

    fun opened(id: Long, playlistName: String) {
        toast.show(
            ToastMessage(
                "Added to $playlistName", ToastKind.Ok, actionLabel = "Open",
                onAction = { navigator.navigate(Route.UserPlaylist(id)) },
            )
        )
    }

    fun addTo(p: UserPlaylistOut) {
        if (busyId != null || trackIds.isEmpty()) return
        busyId = p.id
        scope.launch {
            try {
                container.api.addPlaylistTracks(p.id, trackIds)
                dismiss()
                opened(p.id, p.name)
            } catch (e: ApiException) {
                toast.show(e.message, ToastKind.Warn)
                // A timed-out add may already have been applied: refresh before a repeat.
                if (e.isWaking) attempt++
            } finally {
                busyId = null
            }
        }
    }

    fun create() {
        val n = name.trim()
        if (n.isEmpty() || createBusy) return
        createBusy = true
        createProblem = null
        scope.launch {
            try {
                val made = container.api.createPlaylist(UserPlaylistCreate(name = n, trackIds = trackIds))
                dismiss()
                opened(made.id, made.name)
            } catch (e: ApiException) {
                createProblem = e.message
                if (e.isWaking) attempt++
            } finally {
                createBusy = false
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).animateContentSize()) {
        Column(Modifier.padding(horizontal = Spacing.gutter, vertical = 8.dp)) {
            Text("Add to playlist", style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
            Text(songs(trackIds.size), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        }

        // New playlist row / inline field.
        Row(
            Modifier.fillMaxWidth().height(64.dp)
                .clickable(enabled = !creating) { creating = true }
                .padding(horizontal = Spacing.gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(Spacing.thumb).clip(TuneShapes.sm).background(TuneColors.Fill),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, null, tint = TuneColors.OnNavy) }
            Spacer(Modifier.width(12.dp))
            Text("New playlist", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
        }
        AnimatedVisibility(creating, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Column(Modifier.padding(horizontal = Spacing.gutter, vertical = 4.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(120); createProblem = null },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    isError = createProblem != null,
                    supportingText = if (createProblem != null) {
                        { Text(createProblem.orEmpty()) }
                    } else null,
                    shape = TuneShapes.md,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { create() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TuneColors.Navy, unfocusedBorderColor = TuneColors.Taupe,
                        focusedLabelColor = TuneColors.Navy, cursorColor = TuneColors.Navy,
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TuneTextButton("Cancel", { creating = false; name = ""; createProblem = null })
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton("Create and add", { create() }, enabled = name.isNotBlank(), loading = createBusy)
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        val list = playlists
        when {
            list == null && problem != null -> ErrorState(problem!!.message, onRetry = { attempt++ }, offline = problem!!.isOffline)
            list == null -> Column { repeat(3) { SkeletonTrackRow() } }
            list.isEmpty() -> Text(
                "You have no playlists yet. Make one above.",
                style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary,
                modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = 16.dp),
            )
            else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(list, key = { it.id }) { p ->
                    val busy = busyId == p.id
                    Row(
                        Modifier.animateItem().fillMaxWidth().height(Spacing.trackRowHeight)
                            .clickable(enabled = busyId == null) { addTo(p) }
                            .alpha(if (busyId != null && !busy) 0.5f else 1f)
                            .padding(horizontal = Spacing.gutter),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(p.coverUrl, p.id, Modifier.size(Spacing.thumb), shape = TuneShapes.sm)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(songs(p.trackCount), style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
                        }
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = TuneColors.Navy, strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Add, null, tint = TuneColors.Ocean)
                    }
                }
            }
        }
    }
}
