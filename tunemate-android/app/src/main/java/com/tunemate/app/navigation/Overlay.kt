package com.tunemate.app.navigation

import androidx.compose.runtime.Composable
import com.tunemate.app.core.net.TrackOut

/**
 * Things drawn above the current screen, in the same window, by the app's OverlayHost. Each one
 * takes exactly one Back press. Overlays are transient: they are not saved across recreation.
 */
sealed interface Overlay {
    /** Dark immersive player (the mini player's artwork morphs into it). */
    data object FullPlayer : Overlay

    /** Queue panel over the full player. */
    data object Queue : Overlay

    data class AddToPlaylist(val trackIds: List<Long>) : Overlay

    data object SleepTimer : Overlay

    /** "Why this song" for a mix track. */
    data class WhySong(val track: TrackOut, val mixKey: String) : Overlay

    /** Row "more" sheet: play next, add to queue, add to playlist, go to artist, download, share. */
    data class TrackActions(val track: TrackOut, val context: String? = null) : Overlay

    /** Any custom bottom sheet. [content] receives a dismiss callback. */
    class Sheet(
        val tag: String,
        val dark: Boolean = false,
        val content: @Composable (dismiss: () -> Unit) -> Unit,
    ) : Overlay

    /** In-window dialog (never an android.app.Dialog). */
    data class Dialog(val spec: DialogSpec) : Overlay
}

/** A confirm / input dialog description. */
data class DialogSpec(
    val title: String,
    val message: String? = null,
    val confirmLabel: String = "OK",
    val dismissLabel: String? = "Cancel",
    val destructive: Boolean = false,
    /** When set, the dialog shows a text field and onConfirm receives its value. */
    val input: InputSpec? = null,
    val onConfirm: (String) -> Unit = {},
    val onDismiss: () -> Unit = {},
)

data class InputSpec(
    val label: String,
    val initial: String = "",
    val maxLength: Int = 120,
    val singleLine: Boolean = true,
)

/** An overlay with a stable id for animation keys. */
data class OverlayEntry(val id: Long, val overlay: Overlay)
