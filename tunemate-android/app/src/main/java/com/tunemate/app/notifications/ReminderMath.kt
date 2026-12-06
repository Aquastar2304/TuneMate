package com.tunemate.app.notifications

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Pure reminder time maths (unit tested). Times are wall-clock in the given zone. */
object ReminderMath {
    const val ALARM_BASE = 700_000
    val QUIET_START: LocalTime = LocalTime.of(23, 30)
    val QUIET_END: LocalTime = LocalTime.of(6, 0)
    const val DAILY_CAP = 6
    const val DISMISS_COOLDOWN_MS = 2 * 60 * 60 * 1000L

    /** DAILY, WEEKDAYS, WEEKENDS and single codes (MON..SUN, also "MON;WED") → days. */
    fun expandDays(days: List<String>): Set<DayOfWeek> {
        val out = mutableSetOf<DayOfWeek>()
        days.flatMap { it.split(';', ',') }.map { it.trim().uppercase() }.forEach { code ->
            when (code) {
                "DAILY", "EVERYDAY" -> out += DayOfWeek.entries
                "WEEKDAYS" -> out += listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
                "WEEKENDS", "WEEKEND" -> out += listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
                "MON" -> out += DayOfWeek.MONDAY
                "TUE" -> out += DayOfWeek.TUESDAY
                "WED" -> out += DayOfWeek.WEDNESDAY
                "THU" -> out += DayOfWeek.THURSDAY
                "FRI" -> out += DayOfWeek.FRIDAY
                "SAT" -> out += DayOfWeek.SATURDAY
                "SUN" -> out += DayOfWeek.SUNDAY
            }
        }
        return out
    }

    /** "HH:MM" → LocalTime, or null. */
    fun parseTime(hhmm: String?): LocalTime? {
        val m = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$").matchEntire(hhmm?.trim().orEmpty()) ?: return null
        return LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
    }

    /**
     * The next moment strictly after [now] whose day is in [days] and whose wall time in [zone] is
     * [startTime]. DST gaps move forward (ZonedDateTime rules). Null when nothing can match.
     */
    fun nextOccurrence(days: List<String>, startTime: String?, zone: ZoneId, now: Instant): ZonedDateTime? {
        val time = parseTime(startTime) ?: return null
        val allowed = expandDays(days)
        if (allowed.isEmpty()) return null
        val today = now.atZone(zone).toLocalDate()
        for (offset in 0..7) {
            val date: LocalDate = today.plusDays(offset.toLong())
            if (date.dayOfWeek !in allowed) continue
            val at = ZonedDateTime.of(date, time, zone)
            if (at.toInstant().isAfter(now)) return at
        }
        return null
    }

    /**
     * The latest moment at or before [now] whose day is in [days] and whose wall time in [zone] is
     * [startTime] (the occurrence that should have fired last). Null when nothing can match.
     */
    fun previousOccurrence(days: List<String>, startTime: String?, zone: ZoneId, now: Instant): ZonedDateTime? {
        val time = parseTime(startTime) ?: return null
        val allowed = expandDays(days)
        if (allowed.isEmpty()) return null
        val today = now.atZone(zone).toLocalDate()
        for (offset in 0..7) {
            val date: LocalDate = today.minusDays(offset.toLong())
            if (date.dayOfWeek !in allowed) continue
            val at = ZonedDateTime.of(date, time, zone)
            if (!at.toInstant().isAfter(now)) return at
        }
        return null
    }

    /** How long after its time a reminder that never fired is still worth showing in the app. */
    const val MISSED_WINDOW_MS = 60 * 60 * 1000L

    /**
     * RM-03: an alarm was armed for [previousMs] (the last occurrence), that time has passed less
     * than [windowMs] ago, and the alarm never fired for it ([firedAtMs] is older). That happens
     * after a force-stop, which cancels every alarm of the app without telling it.
     */
    fun isMissed(armedForMs: Long, firedAtMs: Long, previousMs: Long?, nowMs: Long, windowMs: Long = MISSED_WINDOW_MS): Boolean =
        previousMs != null && armedForMs == previousMs && firedAtMs < previousMs && nowMs - previousMs in 0..windowMs

    /** Stable alarm request code: 700000 + hobbyId * 10 + ISO weekday (1..7). */
    fun alarmId(hobbyId: Long, day: DayOfWeek): Int = (ALARM_BASE + hobbyId * 10 + day.value).toInt()

    /** All request codes a hobby can use (to cancel them). */
    fun alarmIds(hobbyId: Long): List<Int> = DayOfWeek.entries.map { alarmId(hobbyId, it) }

    /** Quiet hours 23:30-06:00 (wrapping midnight). */
    fun inQuietHours(time: LocalTime, start: LocalTime = QUIET_START, end: LocalTime = QUIET_END): Boolean =
        if (start <= end) time >= start && time < end else time >= start || time < end

    /** Server-like suppression applied on the phone. Null = show it; otherwise the reason. */
    fun suppression(
        localTime: LocalTime,
        shownToday: Int,
        dismissedAtMs: Long,
        nowMs: Long,
        notificationsOn: Boolean = true,
    ): String? = when {
        !notificationsOn -> "disabled"
        inQuietHours(localTime) -> "quiet_hours"
        dismissedAtMs > 0 && nowMs - dismissedAtMs < DISMISS_COOLDOWN_MS -> "recently_dismissed"
        shownToday >= DAILY_CAP -> "daily_cap"
        else -> null
    }

    fun zoneOrDefault(id: String?): ZoneId = try {
        if (id.isNullOrBlank()) ZoneId.systemDefault() else ZoneId.of(id)
    } catch (_: Exception) {
        ZoneId.systemDefault()
    }
}
