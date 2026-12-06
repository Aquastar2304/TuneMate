package com.tunemate.app.core.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** Small formatting helpers shared by screens (pure, unit-testable). */
object Format {
    /**
     * Display name for a catalogue genre slug: "r-n-b" -> "R&B", "drum-and-bass" -> "Drum & Bass",
     * "acidjazz" -> "Acid Jazz", "jazz" -> "Jazz" (QA screens D8: raw slugs were shown).
     */
    fun genreLabel(slug: String): String {
        val key = slug.trim().lowercase()
        GENRE_NAMES[key]?.let { return it }
        return key.split('-', '_', ' ').filter { it.isNotBlank() }.joinToString(" ") { word ->
            when (word) {
                "and" -> "&"
                "n" -> "&"
                else -> word.replaceFirstChar { it.uppercase() }
            }
        }.ifBlank { slug }
    }

    private val GENRE_NAMES = mapOf(
        "r-n-b" to "R&B", "rnb" to "R&B", "randb" to "R&B",
        "edm" to "EDM", "idm" to "IDM", "uk-garage" to "UK Garage",
        "drum-and-bass" to "Drum & Bass", "drumnbass" to "Drum & Bass", "dnb" to "Drum & Bass",
        "hip-hop" to "Hip-Hop", "hiphop" to "Hip-Hop", "trip-hop" to "Trip-Hop", "triphop" to "Trip-Hop",
        "lofi" to "Lo-Fi", "lo-fi" to "Lo-Fi", "acidjazz" to "Acid Jazz", "nujazz" to "Nu Jazz",
        "jpop" to "J-Pop", "j-pop" to "J-Pop", "kpop" to "K-Pop", "k-pop" to "K-Pop",
        "synthpop" to "Synth-Pop", "chillout" to "Chill-Out", "newage" to "New Age",
    )

    /**
     * Wraps [text] in Unicode first-strong isolates (FSI ... PDI) so mixed-direction text (an
     * Arabic artist name followed by " · 2:54") keeps its parts in order.
     */
    fun isolate(text: String): String = "\u2068$text\u2069"

    /**
     * The current IANA name for a zone the phone may report under an old alias ("Asia/Calcutta"
     * -> "Asia/Kolkata"), so sign-up and Settings show the same zone as the server.
     */
    fun canonicalZone(id: String): String = ZONE_ALIASES[id] ?: id

    private val ZONE_ALIASES = mapOf(
        "Asia/Calcutta" to "Asia/Kolkata", "Asia/Katmandu" to "Asia/Kathmandu",
        "Asia/Saigon" to "Asia/Ho_Chi_Minh", "Asia/Rangoon" to "Asia/Yangon",
        "Asia/Dacca" to "Asia/Dhaka", "Asia/Thimbu" to "Asia/Thimphu",
        "Europe/Kiev" to "Europe/Kyiv", "America/Buenos_Aires" to "America/Argentina/Buenos_Aires",
    )

    /** 3:07, 1:02:03 */
    fun duration(ms: Long?): String {
        val total = ((ms ?: 0L) / 1000L).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** "42 min", "1 h 5 min" for playlist totals; "12 s" under a minute (not "0 min"). */
    fun totalMinutes(ms: Long): String {
        if (ms in 1 until 60_000L) return "${((ms + 999) / 1000).coerceAtLeast(1)} s"
        val minutes = (ms / 60_000L).coerceAtLeast(0)
        return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
    }

    /**
     * Server timestamps are "YYYY-MM-DD HH:MM:SS" UTC (or ISO). Returns the instant or null.
     */
    fun parseServerTime(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(value).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                LocalDateTime.parse(value.trim().replace(' ', 'T')).toInstant(ZoneOffset.UTC)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** "Just now", "5 min ago", "2 h ago", "Yesterday", "3 days ago". */
    fun relative(value: String?, now: Instant = Instant.now()): String {
        val at = parseServerTime(value) ?: return ""
        val d = Duration.between(at, now)
        val minutes = d.toMinutes()
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            minutes < 48 * 60 -> "Yesterday"
            else -> "${minutes / (24 * 60)} days ago"
        }
    }
}
