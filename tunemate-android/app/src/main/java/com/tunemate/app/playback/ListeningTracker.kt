package com.tunemate.app.playback

import com.tunemate.app.core.net.ListeningEventIn
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * Counts REAL listening time per play and turns each finished play into a listening event
 * (POST /me/listening-events). Plain Kotlin with injected clocks, so it is unit tested; the
 * PlaybackService feeds it player callbacks.
 *
 * Rules (ARCHITECTURE.md §6.7): time accumulates only while playing (seeks never add the jumped
 * span); a play ends on track change, end, stop, sign-out or the sleep timer; outcome = complete
 * (reached the end), skip (< 30 s), partial (changed after ≥ 30 s), stopped; plays under 1 s are
 * dropped unless complete; recordings and plays from a public shared link (context "shared",
 * F-065) are never tracked; "really started" (≥ 1 s) fires once per play for
 * POST /library/recent/{id}.
 */
class ListeningTracker(
    private val sink: Sink,
    private val elapsed: () -> Long,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    interface Sink {
        fun onEvent(event: ListeningEventIn)
        fun onReallyStarted(trackId: Long)
    }

    enum class End { Complete, Changed, Stopped }

    private class Play(
        val item: NowPlaying,
        val startedAtWall: Long,
        val offline: Boolean,
    ) {
        var accumulatedMs = 0L
        var playingSince: Long? = null
        var startSent = false
    }

    private var current: Play? = null

    /** A new item became current (or null when the queue emptied). Ends the previous play first. */
    fun onItemChanged(item: NowPlaying?, isPlaying: Boolean, previousEnd: End, offline: Boolean = false) {
        finish(previousEnd)
        if (item == null || !isTracked(item)) return
        current = Play(item, wallClock(), offline).also { if (isPlaying) it.playingSince = elapsed() }
    }

    fun onIsPlayingChanged(isPlaying: Boolean) {
        val play = current ?: return
        val t = elapsed()
        if (isPlaying) {
            if (play.playingSince == null) play.playingSince = t
        } else {
            play.playingSince?.let { play.accumulatedMs += (t - it).coerceAtLeast(0) }
            play.playingSince = null
        }
        checkStarted(play)
    }

    /** Called about once a second while playing, to send "really started" at 1 s. */
    fun tick() {
        current?.let { checkStarted(it) }
    }

    /** Ends the current play (track ended, stopped, sign-out, sleep timer). */
    fun finish(end: End) {
        val play = current ?: return
        current = null
        val ms = listenedMs(play)
        val seconds = (ms / 1000L).toInt()
        val outcome = when (end) {
            End.Complete -> "complete"
            End.Changed -> if (seconds < SKIP_SECONDS) "skip" else "partial"
            End.Stopped -> if (seconds < SKIP_SECONDS) "skip" else "stopped"
        }
        if (ms < MIN_MS && end != End.Complete) return
        sink.onEvent(
            ListeningEventIn(
                clientId = newId(),
                trackId = play.item.trackId,
                startedAt = OffsetDateTime.ofInstant(Instant.ofEpochMilli(play.startedAtWall), zone()).toString(),
                seconds = seconds.coerceIn(0, MAX_SECONDS),
                outcome = outcome,
                context = sanitizeContext(play.item.context),
                offline = play.offline,
            )
        )
    }

    val currentListenedMs: Long get() = current?.let { listenedMs(it) } ?: 0L

    private fun listenedMs(play: Play): Long =
        play.accumulatedMs + (play.playingSince?.let { (elapsed() - it).coerceAtLeast(0) } ?: 0L)

    private fun checkStarted(play: Play) {
        if (!play.startSent && listenedMs(play) >= MIN_MS) {
            play.startSent = true
            sink.onReallyStarted(play.item.trackId)
        }
    }

    companion object {
        const val SKIP_SECONDS = 30
        const val MIN_MS = 1_000L
        const val MAX_SECONDS = 4 * 60 * 60
        const val CONTEXT_SHARED = "shared"

        /**
         * Whether a play may be recorded at all (listening events, recently played, hobby
         * feedback). Recordings are never tracked, and neither are plays from a shared link
         * (F-065: they must not count towards the visitor's history or recommendations).
         */
        fun isTracked(item: NowPlaying): Boolean =
            !item.isRecording && item.trackId > 0 && item.context != CONTEXT_SHARED
        private val CONTEXT = Regex("^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$")

        /** The server accepts ^[a-z_]{1,20}(:[A-Za-z0-9_-]{1,40})?$ ; anything else is dropped. */
        fun sanitizeContext(context: String?): String? {
            if (context.isNullOrBlank()) return null
            if (CONTEXT.matches(context)) return context
            val head = context.substringBefore(':').lowercase().filter { it in 'a'..'z' || it == '_' }.take(20)
            val tail = context.substringAfter(':', "").filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40)
            val fixed = if (tail.isEmpty()) head else "$head:$tail"
            return fixed.takeIf { CONTEXT.matches(it) }
        }
    }
}
