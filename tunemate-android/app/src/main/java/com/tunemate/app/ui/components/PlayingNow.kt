package com.tunemate.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.rounded.Pause
import com.tunemate.app.playback.NowPlaying
import com.tunemate.app.ui.LocalPlayer

/** The current item and whether it plays: what a track list needs to mark the playing row. */
@Immutable
data class PlayingNow(val item: NowPlaying?, val isPlaying: Boolean)

/**
 * [PlayingNow] without the 250 ms position ticks of the full player state: list screens that
 * collected the whole state re-ran every visible row 4 times a second while music played
 * (review-security-ux #13). This changes only when the song or play/pause changes.
 */
@Composable
fun rememberPlayingNow(): State<PlayingNow> {
    val player = LocalPlayer.current
    // The raw state is collected but never read here; only the derived value is, and it
    // notifies readers only when it changes.
    val raw = player.state.collectAsState()
    return remember(raw) { derivedStateOf(structuralEqualityPolicy()) { raw.value.let { PlayingNow(it.item, it.isPlaying) } } }
}

/**
 * The big Play button of a collection screen. While this collection ([playContext]) is the one
 * playing it shows Pause; while it is loaded but paused it resumes instead of restarting.
 */
@Composable
fun CollectionPlayFab(
    playContext: String?,
    onPlay: () -> Unit,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    contentDescription: String = "Play",
) {
    val player = LocalPlayer.current
    val now by rememberPlayingNow()
    val mine = playContext != null && now.item?.context == playContext
    if (mine && now.isPlaying) {
        PlayFab(onClick = { player.pause() }, modifier = modifier, icon = androidx.compose.material.icons.Icons.Rounded.Pause, contentDescription = "Pause")
    } else {
        PlayFab(onClick = { if (mine) player.play() else onPlay() }, modifier = modifier, contentDescription = contentDescription)
    }
}
