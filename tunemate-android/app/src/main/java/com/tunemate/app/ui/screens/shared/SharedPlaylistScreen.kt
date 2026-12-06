package com.tunemate.app.ui.screens.shared

import com.tunemate.app.ui.theme.Backdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.tunemate.app.ui.components.TunePullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.core.data.Format
import com.tunemate.app.core.net.ApiException
import com.tunemate.app.core.net.SharedPlaylistOut
import com.tunemate.app.core.net.UserPlaylistCreate
import com.tunemate.app.navigation.LocalNavigator
import com.tunemate.app.navigation.Route
import com.tunemate.app.ui.LocalAppContainer
import com.tunemate.app.ui.LocalChromePadding
import com.tunemate.app.ui.LocalPlayer
import com.tunemate.app.ui.LocalToast
import com.tunemate.app.ui.components.Artwork
import com.tunemate.app.ui.components.EmptyState
import com.tunemate.app.ui.components.ErrorState
import com.tunemate.app.ui.components.PlayFab
import com.tunemate.app.ui.components.PrimaryButton
import com.tunemate.app.ui.components.SecondaryButton
import com.tunemate.app.ui.components.SkeletonBox
import com.tunemate.app.ui.components.SkeletonList
import com.tunemate.app.ui.components.SurfaceCard
import com.tunemate.app.ui.components.ToastKind
import com.tunemate.app.ui.components.TonalButton
import com.tunemate.app.ui.components.TrackRow
import com.tunemate.app.ui.components.TuneIconButton
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlinx.coroutines.launch

private const val CONTEXT = "shared"

/**
 * What a share link opens (F-065). Public: works signed out (GET /shared/{token}, no auth) above
 * the Auth gate. Read-only rows (no hearts, add or download). Signed in: "Save a copy" makes an
 * ordinary playlist of these songs. Signed out: "Sign in to save a copy".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedPlaylistScreen(route: Route.Shared) {
    val container = LocalAppContainer.current
    val navigator = LocalNavigator.current
    val player = LocalPlayer.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val chrome = LocalChromePadding.current
    val session by container.session.state.collectAsState()
    val signedIn = session is SessionState.SignedIn

    var playlist by remember { mutableStateOf<SharedPlaylistOut?>(null) }
    var error by remember { mutableStateOf<ApiException?>(null) }
    var pulling by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    suspend fun load() {
        try {
            playlist = container.api.sharedPlaylist(route.token)
            error = null
        } catch (e: ApiException) {
            if (playlist == null || e.isNotFound) {
                playlist = null
                error = e
            } else {
                toast.show(e.message, ToastKind.Warn)
            }
        }
    }

    LaunchedEffect(route.token, attempt) { load() }

    fun toSignIn() {
        navigator.returnAfterSignIn(route)
        val below = navigator.current.entries.dropLast(1).lastOrNull()?.route
        if (below == Route.Auth) navigator.pop() else navigator.navigate(Route.Auth)
    }

    fun play(index: Int, shuffle: Boolean? = null) {
        val tracks = playlist?.tracks.orEmpty()
        if (tracks.none { it.canPlay }) {
            toast.show("None of these songs can play right now.", ToastKind.Warn)
            return
        }
        player.playTracks(tracks, index, CONTEXT, shuffle)
    }

    fun saveCopy() {
        val p = playlist ?: return
        if (saving || p.tracks.isEmpty()) return
        saving = true
        scope.launch {
            try {
                val copy = container.api.createPlaylist(
                    UserPlaylistCreate(
                        name = p.name.take(120),
                        description = p.ownerName?.let { "Saved from $it" } ?: p.description,
                        trackIds = p.tracks.map { it.id },
                    )
                )
                toast.show("Saved to your library", ToastKind.Ok)
                navigator.navigate(Route.UserPlaylist(copy.id))
            } catch (e: ApiException) {
                toast.show(
                    if (e.isWaking) "The server was waking up. Check your Library before saving again; the copy may already be there." else e.message,
                    ToastKind.Warn,
                )
            } finally {
                saving = false
            }
        }
    }

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 400 } }
    val playerState by com.tunemate.app.ui.components.rememberPlayingNow()
    val p = playlist

    Box(Modifier.fillMaxSize().background(Backdrop.page)) {
        when {
            p == null && error == null -> SharedSkeleton()
            p == null -> Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars).height(56.dp))
                val e = error
                if (e != null && e.isNotFound) {
                    EmptyState(
                        icon = Icons.Rounded.LinkOff,
                        title = "Link not available",
                        message = "This playlist is no longer shared. The link may have been turned off.",
                        actionLabel = if (signedIn) "Open my library" else "Sign in or create an account",
                        onAction = { if (signedIn) navigator.navigate(Route.Library) else toSignIn() },
                    )
                } else {
                    ErrorState(e?.message ?: "Couldn't open the playlist.", onRetry = { attempt++ }, offline = e?.isOffline == true)
                }
            }
            else -> TunePullToRefreshBox(
                isRefreshing = pulling,
                onRefresh = {
                    pulling = true
                    scope.launch {
                        load()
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
                    item(key = "hero") { SharedHero(p, route.token) }
                    item(key = "actions") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x4)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // Play / Pause: signed out there is no mini player, so this is the
                                // only in-app control for a shared-link play (QA screens D2).
                                val playingHere = playerState.item?.context == CONTEXT
                                if (p.tracks.isNotEmpty()) {
                                    PlayFab(
                                        onClick = { if (playingHere) player.toggle() else play(0) },
                                        icon = if (playingHere && playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playingHere && playerState.isPlaying) "Pause" else "Play ${p.name}",
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                SecondaryButton("Shuffle", onClick = { play(0, shuffle = true) }, icon = Icons.Rounded.Shuffle, enabled = p.tracks.isNotEmpty())
                            }
                            Spacer(Modifier.height(Spacing.x3))
                            if (signedIn) {
                                TonalButton(
                                    "Save a copy", onClick = { saveCopy() }, loading = saving,
                                    enabled = p.tracks.isNotEmpty(), icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                TonalButton(
                                    "Sign in to save a copy", onClick = { toSignIn() }, icon = Icons.AutoMirrored.Rounded.Login,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    if (p.tracks.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(icon = Icons.Rounded.MusicNote, title = "This playlist is empty", message = "The owner hasn't added songs yet.")
                        }
                    } else {
                        itemsIndexed(p.tracks, key = { i, t -> "${t.id}-$i" }) { index, track ->
                            val item = playerState.item
                            val current = item != null && item.trackId == track.id && item.context == CONTEXT
                            TrackRow(
                                track = track,
                                onClick = { play(index) },
                                isCurrent = current,
                                isPlaying = current && playerState.isPlaying,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (!signedIn) {
                        item(key = "pitch") {
                            SurfaceCard(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.x5), color = TuneColors.Cream) {
                                Column {
                                    Text("Make playlists like this from your own week.", style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy)
                                    Spacer(Modifier.height(4.dp))
                                    Text("Playlists for every part of your day.", style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary)
                                    Spacer(Modifier.height(12.dp))
                                    PrimaryButton("Try TuneMate", onClick = { toSignIn() })
                                }
                            }
                        }
                    }
                }
            }
        }

        val barAlpha by animateFloatAsState(if (scrolled) 1f else 0f, tween(200), label = "sharedBar")
        Row(
            Modifier
                .fillMaxWidth()
                .background(TuneColors.Paper.copy(alpha = barAlpha))
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TuneIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = { if (!navigator.pop()) toSignIn() })
            AnimatedVisibility(scrolled && p != null, modifier = Modifier.weight(1f), enter = fadeIn(), exit = fadeOut()) {
                Text(p?.name.orEmpty(), style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SharedHero(p: SharedPlaylistOut, token: String) {
    val cover = p.coverUrl ?: p.tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
    val total = p.tracks.sumOf { it.durationMs ?: 0L }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(TuneColors.Cream, TuneColors.Paper)))
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 56.dp, start = Spacing.gutter, end = Spacing.gutter),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            url = cover,
            seedId = p.tracks.firstOrNull()?.id ?: token.hashCode().toLong(),
            modifier = Modifier.fillMaxWidth(0.6f).widthIn(max = 280.dp).aspectRatio(1f).shadow(16.dp, TuneShapes.md),
            shape = TuneShapes.md,
        )
        Spacer(Modifier.height(Spacing.x5))
        Text("SHARED PLAYLIST", style = MaterialTheme.typography.labelSmall, color = TuneColors.TextSecondary)
        Spacer(Modifier.height(4.dp))
        Text(p.name, style = MaterialTheme.typography.headlineSmall, color = TuneColors.Navy, textAlign = TextAlign.Center)
        p.description?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = TuneColors.TextSecondary, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        val count = p.trackCount.takeIf { it > 0 } ?: p.tracks.size
        Text(
            listOfNotNull(
                p.ownerName?.let { "By $it" },
                "$count ${if (count == 1) "song" else "songs"}",
                total.takeIf { it > 0 }?.let { Format.totalMinutes(it) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SharedSkeleton() {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SkeletonBox(Modifier.fillMaxWidth(0.6f).aspectRatio(1f), TuneShapes.md)
        Spacer(Modifier.height(Spacing.x5))
        SkeletonBox(Modifier.fillMaxWidth(0.5f).height(24.dp), TuneShapes.xs)
        Spacer(Modifier.height(10.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.35f).height(14.dp), TuneShapes.xs)
        Spacer(Modifier.height(Spacing.x5))
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
            SkeletonBox(Modifier.size(56.dp), TuneShapes.circle)
            Spacer(Modifier.width(12.dp))
            SkeletonBox(Modifier.width(120.dp).height(52.dp), TuneShapes.pill)
        }
        Spacer(Modifier.height(Spacing.x4))
        SkeletonList(rows = 6)
    }
}
