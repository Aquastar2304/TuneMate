package com.tunemate.app.record

import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File

/**
 * Local preview of a draft version (original / cleaned) on the review screen, with a plain
 * MediaPlayer: drafts are private files that are never handed to the main player or its queue.
 * Main thread only.
 */
class PreviewPlayer(private val onChange: () -> Unit) {

    private var player: MediaPlayer? = null
    private var loadedPath: String? = null

    val isPlaying: Boolean get() = runCatching { player?.isPlaying == true }.getOrDefault(false)
    val positionMs: Long get() = runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
    val durationMs: Long get() = runCatching { player?.duration?.toLong()?.takeIf { it > 0 } ?: 0L }.getOrDefault(0L)

    /** Loads [file] (if not already loaded), seeks to [startMs] and plays when [play]. Returns false if the file can't be played. */
    fun load(file: File, startMs: Long = 0, play: Boolean = false): Boolean {
        if (loadedPath != file.path) {
            release()
            val p = MediaPlayer()
            try {
                p.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                p.setDataSource(file.path)
                p.prepare()
            } catch (_: Exception) {
                runCatching { p.release() }
                onChange()
                return false
            }
            p.setOnCompletionListener { onChange() }
            player = p
            loadedPath = file.path
        }
        seekTo(startMs)
        if (play) play()
        onChange()
        return true
    }

    fun play() {
        runCatching { player?.start() }
        onChange()
    }

    fun pause() {
        runCatching { if (player?.isPlaying == true) player?.pause() }
        onChange()
    }

    fun seekTo(ms: Long) {
        val p = player ?: return
        val max = durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        runCatching { p.seekTo(ms.coerceIn(0, max).toInt()) }
        onChange()
    }

    fun release() {
        runCatching { player?.release() }
        player = null
        loadedPath = null
    }
}
