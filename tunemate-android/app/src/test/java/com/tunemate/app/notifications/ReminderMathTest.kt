package com.tunemate.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderMathTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")

    @Test fun dayExpansion() {
        assertEquals(DayOfWeek.entries.toSet(), ReminderMath.expandDays(listOf("DAILY")))
        assertEquals(5, ReminderMath.expandDays(listOf("WEEKDAYS")).size)
        assertEquals(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), ReminderMath.expandDays(listOf("WEEKENDS")))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), ReminderMath.expandDays(listOf("MON;WED")))
        assertEquals(setOf(DayOfWeek.FRIDAY), ReminderMath.expandDays(listOf("fri")))
        assertTrue(ReminderMath.expandDays(listOf("NOPE")).isEmpty())
    }

    @Test fun nextOccurrenceLaterToday() {
        val now = ZonedDateTime.of(2026, 12, 7, 6, 0, 0, 0, kolkata).toInstant() // Monday
        val next = ReminderMath.nextOccurrence(listOf("DAILY"), "07:30", kolkata, now)!!
        assertEquals(ZonedDateTime.of(2026, 12, 7, 7, 30, 0, 0, kolkata), next)
    }

    @Test fun nextOccurrenceTomorrowWhenPassed() {
        val now = ZonedDateTime.of(2026, 12, 7, 8, 0, 0, 0, kolkata).toInstant()
        val next = ReminderMath.nextOccurrence(listOf("DAILY"), "07:30", kolkata, now)!!
        assertEquals(8, next.dayOfMonth)
    }

    @Test fun exactlyNowIsNotNext() {
        val now = ZonedDateTime.of(2026, 12, 7, 7, 30, 0, 0, kolkata).toInstant()
        val next = ReminderMath.nextOccurrence(listOf("DAILY"), "07:30", kolkata, now)!!
        assertEquals(8, next.dayOfMonth)
    }

    @Test fun weekdaysSkipWeekend() {
        val friday = ZonedDateTime.of(2026, 12, 11, 20, 0, 0, 0, kolkata).toInstant()
        val next = ReminderMath.nextOccurrence(listOf("WEEKDAYS"), "18:00", kolkata, friday)!!
        assertEquals(DayOfWeek.MONDAY, next.dayOfWeek)
        assertEquals(14, next.dayOfMonth)
    }

    @Test fun crossesMidnightIntoNextWeek() {
        val sunday = ZonedDateTime.of(2026, 12, 13, 23, 59, 0, 0, kolkata).toInstant()
        val next = ReminderMath.nextOccurrence(listOf("SUN"), "23:30", kolkata, sunday)!!
        assertEquals(20, next.dayOfMonth)
    }

    @Test fun dstGapMovesForward() {
        val ny = ZoneId.of("America/New_York")
        // 2026-03-08 02:30 does not exist in New York.
        val now = ZonedDateTime.of(2026, 3, 8, 0, 0, 0, 0, ny).toInstant()
        val next = ReminderMath.nextOccurrence(listOf("DAILY"), "02:30", ny, now)!!
        assertEquals(8, next.dayOfMonth)
        assertEquals(3, next.hour)
    }

    @Test fun timezoneMatters() {
        val utcNow = ZonedDateTime.of(2026, 12, 7, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant()
        val inKolkata = ReminderMath.nextOccurrence(listOf("DAILY"), "07:00", kolkata, utcNow)!!
        assertEquals(utcNow.plusSeconds(90 * 60), inKolkata.toInstant()) // 07:00 IST = 01:30 UTC
    }

    @Test fun invalidInputsGiveNull() {
        val now = java.time.Instant.parse("2026-12-07T00:00:00Z")
        assertNull(ReminderMath.nextOccurrence(listOf("DAILY"), null, kolkata, now))
        assertNull(ReminderMath.nextOccurrence(listOf("DAILY"), "25:00", kolkata, now))
        assertNull(ReminderMath.nextOccurrence(emptyList(), "07:00", kolkata, now))
    }

    @Test fun alarmIdScheme() {
        assertEquals(700_000 + 12 * 10 + 1, ReminderMath.alarmId(12, DayOfWeek.MONDAY))
        assertEquals(7, ReminderMath.alarmIds(3).toSet().size)
    }

    @Test fun quietHoursWrapMidnight() {
        assertTrue(ReminderMath.inQuietHours(LocalTime.of(23, 30)))
        assertTrue(ReminderMath.inQuietHours(LocalTime.of(2, 0)))
        assertFalse(ReminderMath.inQuietHours(LocalTime.of(6, 0)))
        assertFalse(ReminderMath.inQuietHours(LocalTime.of(23, 29)))
    }

    @Test fun suppressionOrder() {
        val noon = LocalTime.NOON
        val now = 10_000_000L
        assertEquals("disabled", ReminderMath.suppression(noon, 0, 0, now, notificationsOn = false))
        assertEquals("quiet_hours", ReminderMath.suppression(LocalTime.of(1, 0), 0, 0, now))
        assertEquals("recently_dismissed", ReminderMath.suppression(noon, 0, now - 60_000, now))
        assertNull(ReminderMath.suppression(noon, 0, now - ReminderMath.DISMISS_COOLDOWN_MS, now))
        assertEquals("daily_cap", ReminderMath.suppression(noon, 6, 0, now))
        assertNull(ReminderMath.suppression(noon, 5, 0, now))
    }

    // ---------------------------------------------------------------- RM-03 missed reminders

    @Test fun previousOccurrenceIsTheLastOneAtOrBeforeNow() {
        val now = ZonedDateTime.of(2026, 12, 7, 21, 20, 0, 0, kolkata).toInstant() // Monday
        assertEquals(ZonedDateTime.of(2026, 12, 7, 21, 0, 0, 0, kolkata), ReminderMath.previousOccurrence(listOf("DAILY"), "21:00", kolkata, now))
        // Later today has not happened yet: yesterday's.
        assertEquals(ZonedDateTime.of(2026, 12, 6, 22, 0, 0, 0, kolkata), ReminderMath.previousOccurrence(listOf("DAILY"), "22:00", kolkata, now))
        // Weekdays only, on a Monday morning: last Friday.
        val monMorning = ZonedDateTime.of(2026, 12, 7, 6, 0, 0, 0, kolkata).toInstant()
        assertEquals(ZonedDateTime.of(2026, 12, 4, 7, 0, 0, 0, kolkata), ReminderMath.previousOccurrence(listOf("WEEKDAYS"), "07:00", kolkata, monMorning))
        assertNull(ReminderMath.previousOccurrence(emptyList(), "07:00", kolkata, now))
    }

    @Test fun missedOnlyWhenArmedForThatTimeAndNeverFiredWithinTheHour() {
        val at = 1_000_000_000L
        val min = 60_000L
        assertTrue(ReminderMath.isMissed(armedForMs = at, firedAtMs = at - 86_400_000L, previousMs = at, nowMs = at + 20 * min))
        assertTrue(ReminderMath.isMissed(armedForMs = at, firedAtMs = 0L, previousMs = at, nowMs = at + 60 * min))
        // It fired (posted or suppressed).
        assertFalse(ReminderMath.isMissed(armedForMs = at, firedAtMs = at + 2_000L, previousMs = at, nowMs = at + 20 * min))
        // More than an hour ago.
        assertFalse(ReminderMath.isMissed(armedForMs = at, firedAtMs = 0L, previousMs = at, nowMs = at + 61 * min))
        // No alarm was ever armed for that occurrence (hobby created after its time, reminders just turned on).
        assertFalse(ReminderMath.isMissed(armedForMs = at + 86_400_000L, firedAtMs = 0L, previousMs = at, nowMs = at + 5 * min))
        assertFalse(ReminderMath.isMissed(armedForMs = 0L, firedAtMs = 0L, previousMs = at, nowMs = at + 5 * min))
        assertFalse(ReminderMath.isMissed(armedForMs = at, firedAtMs = 0L, previousMs = null, nowMs = at + 5 * min))
    }
}
