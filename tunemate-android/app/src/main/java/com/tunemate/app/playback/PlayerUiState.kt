package com.tunemate.app.playback

import kotlinx.serialization.Serializable

/** What a queue item is, as the service and every controller see it. */
@Serializable
data class NowPlaying(
    /** MediaItem.mediaId: the track id, or "rec:<id>" for recordings. */
    val mediaId: String,
    val trackId: Long,
    /** "track" or "recording" (recordings are never tracked). */
    val kind: String = KIND_TRACK,
    val title: String = "",
    val artist: String = "",
    val coverUrl: String? = null,
    val audioUrl: String? = null,
    val durationMs: Long = 0,
    val downloadable: Boolean = false,
    val downloadReason: String? = null,
    val credit: String? = null,
    val license: String? = null,
    val licenseUrl: String? = null,
    val attributionUrl: String? = null,
    val genre: String? = null,
    val styles: List<String> = emptyList(),
    val recordingId: Long? = null,
    /** Where it was started from: "hobby:<playlistId>", "mix:daily_mix", "playlist:5", "liked"... */
    val context: String? = null,
    /** Hobby id for hobby feedback (like/dislike/skip/complete). */
    val hobbyId: Long? = null,
) {
    val isRecording: Boolean get() = kind == KIND_RECORDING

    companion object {
        const val KIND_TRACK = "track"
        const val KIND_RECORDING = "recording"
    }
}

enum class RepeatMode { Off, All, One }

/** Sleep timer state published by the service. */
data class SleepState(val endsAtMs: Long? = null, val endOfTrack: Boolean = false) {
    fun minutesLeft(nowMs: Long): Int? = endsAtMs?.let { ((it - nowMs).coerceAtLeast(0) / 60_000L).toInt() + 1 }
}

/** Sleep timer request from the UI. */
sealed interface SleepRequest {
    data class Minutes(val minutes: Int) : SleepRequest
    data object EndOfTrack : SleepRequest
    data object Off : SleepRequest
}

/** Everything the UI shows about playback. */
data class PlayerUiState(
    val connected: Boolean = false,
    val item: NowPlaying? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    /** Ticks every 250 ms while playing. */
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val queue: List<NowPlaying> = emptyList(),
    val index: Int = -1,
    /** The user wants playback (true while buffering after Play). */
    val playWhenReady: Boolean = false,
    /** Queue indices after the current one, in play order (shuffle-aware). */
    val upNext: List<Int> = emptyList(),
    /**
     * The album-cover carousel's neighbours, exactly as the skip buttons would move: the queue
     * index Previous goes to (-1 when none) and the next two that Next goes to, honouring shuffle
     * and repeat-all (repeat-one counts as off, like Media3's skip). Never the current index.
     */
    val previousIndex: Int = -1,
    val nextIndices: List<Int> = emptyList(),
    val sleep: SleepState? = null,
    val volume: Float = 1f,
    val error: String? = null,
) {
    val hasQueue: Boolean get() = queue.isNotEmpty() && item != null
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}
