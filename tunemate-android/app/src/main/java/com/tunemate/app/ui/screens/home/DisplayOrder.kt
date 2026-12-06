package com.tunemate.app.ui.screens.home

import com.tunemate.app.core.data.DisplayOrder
import com.tunemate.app.core.net.HobbyOut
import com.tunemate.app.core.net.Mix
import com.tunemate.app.core.net.TrackOut
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToLong

/*
 * Pure ports of the web app's display helpers, so Android shows the same order and the same lines
 * as the web app within a 4.5-hour window:
 *   frontend/src/displayOrder.js  -> core/data/DisplayOrder (F-039, shared by every screen)
 *   frontend/src/messages.js      -> Messages     (F-038)
 *   frontend/src/api.js           -> HobbyTime    (minutesUntil / formatGap)
 *   components/MixParts.jsx       -> mixCovers
 */

/** The greeting and the short rotating lines under personal sections (messages.js). */
object Messages {
    enum class Part { Morning, Afternoon, Evening, Night }

    fun partOfDay(hour: Int): Part = when (hour) {
        in 5..11 -> Part.Morning
        in 12..16 -> Part.Afternoon
        in 17..20 -> Part.Evening
        else -> Part.Night
    }

    fun greeting(hour: Int): String = when (partOfDay(hour)) {
        Part.Morning -> "Good morning"
        Part.Afternoon -> "Good afternoon"
        Part.Evening -> "Good evening"
        Part.Night -> "Good night"
    }

    private class Lines(val any: List<String>, val byPart: Map<Part, List<String>> = emptyMap())

    private val LINES: Map<String, Lines> = mapOf(
        "madeForYou" to Lines(
            listOf("Made for your mood today", "Music for your kind of day", "Your favourite vibes, refreshed", "Chosen with you in mind"),
            mapOf(
                Part.Morning to listOf("A bright start, made for you"),
                Part.Afternoon to listOf("Something for your afternoon"),
                Part.Evening to listOf("A little something for your evening"),
                Part.Night to listOf("Late-night picks, just for you"),
            ),
        ),
        "daily" to Lines(
            listOf("Your daily soundtrack", "Fresh mixes for today", "Today's mixes, ready when you are"),
            mapOf(
                Part.Morning to listOf("Mixes to start your morning"),
                Part.Afternoon to listOf("Mixes to carry you through the day"),
                Part.Evening to listOf("Mixes to wind down with"),
                Part.Night to listOf("Quiet mixes for tonight"),
            ),
        ),
        "hobbies" to Lines(
            listOf("Soundtracks for your routine", "Music for what you love doing", "Made around your day"),
            mapOf(Part.Morning to listOf("Get your day moving"), Part.Evening to listOf("Music for your evening plans")),
        ),
        "regional" to Lines(
            listOf("Discover something new today", "Sounds from across India", "Voices from every corner of India"),
            mapOf(Part.Evening to listOf("Folk and devotional songs for the evening"), Part.Night to listOf("Gentle sounds from across India")),
        ),
        "fresh" to Lines(listOf("Just added", "New in the catalogue", "Fresh arrivals")),
    )

    private fun partKey(part: Part): String = part.name.lowercase()

    /** This section's line for [nowMs] (local time), steady within a 4.5-hour window. */
    fun messageFor(section: String, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val lines = LINES[section] ?: return ""
        val hour = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs), zone).hour
        val part = partOfDay(hour)
        val pool = (lines.byPart[part] ?: emptyList()) + lines.any
        val h = DisplayOrder.hashString("${DisplayOrder.windowIndex(nowMs)}:${partKey(part)}:$section")
        return pool[(h % pool.size).toInt()]
    }
}

/** Countdown to a hobby's next start (api.js minutesUntil / formatGap). Device local time. */
object HobbyTime {
    private val CODES = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

    private fun minutesOfDay(clock: String): Int? {
        val parts = clock.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    /** Minutes until the hobby's next start time, or null when it has no time. */
    fun minutesUntil(hobby: HobbyOut, now: LocalDateTime = LocalDateTime.now()): Int? {
        val start = hobby.startTime?.let(::minutesOfDay) ?: return null
        val days = hobby.days.ifEmpty { listOf("DAILY") }
        val nowMinutes = now.hour * 60 + now.minute
        val today = now.dayOfWeek.ordinal // MONDAY = 0 like DAY_CODES
        var best: Int? = null
        for (offset in 0 until 8) {
            val code = CODES[(today + offset) % 7]
            if ("DAILY" !in days && code !in days) continue
            val delta = offset * 1440 + start - nowMinutes
            if (delta >= 0 && (best == null || delta < best)) best = delta
        }
        return best
    }

    fun formatGap(minutes: Int?): String = when {
        minutes == null -> "no time set"
        minutes == 0 -> "now"
        minutes < 60 -> "in $minutes min"
        else -> {
            val hours = (minutes / 60.0).roundToLong()
            if (hours < 24) "in $hours h" else "in ${(hours / 24.0).roundToLong()} d"
        }
    }

    /** "07:00–08:00" or "07:00". */
    fun window(hobby: HobbyOut): String =
        listOfNotNull(hobby.startTime, hobby.endTime).joinToString("–")
}

/** A mix's cover art: up to 3 distinct real covers from its shown songs, else the first songs' art. */
fun mixCovers(mix: Mix): List<Pair<String?, Long>> {
    val real = mix.tracks.filter { DisplayOrder.isRealArt(it.coverUrl) }.distinctBy { it.coverUrl }
    if (real.isNotEmpty()) return real.take(3).map { it.coverUrl to it.id }
    val first = mix.tracks.take(3).map { it.coverUrl to it.id }
    return first.ifEmpty { listOf(null to DisplayOrder.hashString(mix.key)) }
}

/** Listening-event context for a mix (server resolves "mix:<key>" in Jump back in). */
fun mixContext(mix: Mix): String = "mix:" + mix.key.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
