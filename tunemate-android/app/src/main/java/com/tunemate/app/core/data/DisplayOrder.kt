package com.tunemate.app.core.data

import com.tunemate.app.core.net.Mix
import com.tunemate.app.core.net.TrackOut
import kotlin.math.floor

/*
 * The one Kotlin port of frontend/src/displayOrder.js (F-039), used by Home, For You, Mix, Mood,
 * Browse, Regional and the hobby playlist, so every screen shows the same order as the web app
 * within a 4.5-hour window.
 */

/** Seeded per-window display order for discovery sections only (never Liked, playlists, search, recent, downloads). */
object DisplayOrder {
    const val WINDOW_MS: Long = 16_200_000L // 4.5 h
    private const val LEADS = 4

    private val INDIAN = setOf(
        "as", "bn", "brx", "doi", "gu", "hi", "kn", "ks", "kok", "mai", "ml", "mni",
        "mr", "ne", "or", "pa", "sa", "sat", "sd", "ta", "te", "ur",
    )

    /** FNV-1a over code points, unsigned 32-bit (same numbers as hashString in displayOrder.js). */
    fun hashString(text: String): Long {
        var h = 2166136261L.toInt()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            h = h xor cp
            h *= 16777619
            i += Character.charCount(cp)
        }
        return h.toLong() and 0xFFFFFFFFL
    }

    /** mulberry32, returning doubles in [0, 1). */
    fun seeded(seed: Long): () -> Double {
        var a = seed.toInt()
        return {
            a += 0x6D2B79F5
            var t = a
            t = (t xor (t ushr 15)) * (t or 1)
            t = t xor (t + (t xor (t ushr 7)) * (t or 61))
            ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0
        }
    }

    fun windowIndex(nowMs: Long = System.currentTimeMillis()): Long = floor(nowMs.toDouble() / WINDOW_MS).toLong()

    fun <T> shuffled(items: List<T>, seed: Long): List<T> {
        val out = items.toMutableList()
        val r = seeded(seed)
        for (i in out.size - 1 downTo 1) {
            val j = floor(r() * (i + 1)).toInt()
            val tmp = out[i]; out[i] = out[j]; out[j] = tmp
        }
        return out
    }

    fun isRealArt(url: String?): Boolean = !url.isNullOrBlank() && !url.startsWith("data:")

    /** Regional Indian music: tagged with an Indian language or an Indian state. */
    fun isRegional(track: TrackOut): Boolean =
        track.languages.any { it in INDIAN } || track.regions.isNotEmpty() ||
            track.source == "archive" || track.source == "wikimedia"

    /** English or international (untagged catalogue music), with real artwork. */
    fun isEnglishWithArt(track: TrackOut): Boolean {
        if (!isRealArt(track.coverUrl)) return false
        if ("en" in track.languages) return true
        return !isRegional(track) && (track.source == "jamendo" || track.source == "audius")
    }

    private fun <T> interleave(a: List<T>, b: List<T>): List<T> {
        if (a.isEmpty() || b.isEmpty()) return a + b
        val out = ArrayList<T>(a.size + b.size)
        val total = a.size + b.size
        var i = 0
        var j = 0
        for (k in 0 until total) {
            if (j < b.size && (i >= a.size || (j + 1).toDouble() / b.size <= (k + 1).toDouble() / total)) out.add(b[j++])
            else out.add(a[i++])
        }
        return out
    }

    /**
     * The display order of one discovery section. Returns a new list of the same objects; [usedLeads]
     * (shared across a screen) stops one song from leading two sections.
     */
    fun order(
        tracks: List<TrackOut>,
        key: String,
        nowMs: Long = System.currentTimeMillis(),
        usedLeads: MutableSet<Long>? = null,
    ): List<TrackOut> {
        if (tracks.size < 2) return tracks
        val mixed = shuffled(tracks, hashString("${windowIndex(nowMs)}:$key"))
        val candidates = mixed.filter(::isEnglishWithArt)
        val fresh = candidates.filter { usedLeads?.contains(it.id) != true }
        val reused = candidates.filter { usedLeads?.contains(it.id) == true }
        val leads = (fresh + reused).take(LEADS)
        val leadIds = leads.map { it.id }.toSet()
        leads.forEach { usedLeads?.add(it.id) }
        val rest = mixed.filter { it.id !in leadIds }
        val regional = rest.filter(::isRegional)
        val others = rest.filter { !isRegional(it) }
        return leads + interleave(others, regional)
    }

    /** Orders every mix's tracks ("mix:<key>" or "daily:<key>"), sharing [usedLeads]. */
    fun arrange(mixes: List<Mix>, prefix: String, nowMs: Long, usedLeads: MutableSet<Long>): List<Mix> =
        mixes.map { it.copy(tracks = order(it.tracks, "$prefix:${it.key}", nowMs, usedLeads)) }
}

