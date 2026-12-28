package com.steven.nightlybudget.domain

import com.steven.nightlybudget.reminders.LogNudge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class LogNudgeTest {

    private val zone = ZoneId.of("UTC")
    private val monday = LocalDate.of(2026, 12, 28) // a Monday

    private fun atMills(date: LocalDate, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute))
            .atZone(zone).toInstant().toEpochMilli()

    private fun settings(
        enabled: Boolean = true,
        days: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY),
        startMinute: Int = 18 * 60,
        endMinute: Int = 23 * 60,
        windows: Map<DayOfWeek, ShiftWindow> = emptyMap(),
    ) = Settings(
        logNudgeEnabled = enabled,
        drivingDays = days,
        shiftStartMinuteOfDay = startMinute,
        shiftEndTimeMinuteOfDay = endMinute,
        nightShiftWindows = windows,
    )

    @Test
    fun switchedOffHasNoTrigger() {
        assertNull(LogNudge.next(settings(enabled = false), atMills(monday, 12), zone))
    }

    @Test
    fun nextNudgeIsThirtyMinutesAfterTheScheduledEnd() {
        val trigger = LogNudge.next(settings(), atMills(monday, 12), zone)
        assertEquals(monday, trigger?.night)
        assertEquals(atMills(monday, 23), trigger?.endAtMillis)
        assertEquals(atMills(monday, 23, 30), trigger?.triggerAtMillis)
        assertEquals(30, LogNudge.DELAY_MINUTES)
    }

    @Test
    fun afterTheTriggerTheNextDrivingNightIsChosen() {
        val trigger = LogNudge.next(settings(), atMills(monday, 23, 45), zone)
        assertEquals(monday.plusDays(7), trigger?.night)
        assertEquals(atMills(monday.plusDays(7), 23, 30), trigger?.triggerAtMillis)
    }

    @Test
    fun eachWeekdaysOwnWindowIsRespected() {
        // Monday closes at 22:00; every other driving day keeps the usual 23:00 end.
        val custom = settings(
            days = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
            windows = mapOf(DayOfWeek.MONDAY to ShiftWindow(18 * 60, 22 * 60)),
        )
        val mondayNoon = LogNudge.next(custom, atMills(monday, 12), zone)
        assertEquals(monday, mondayNoon?.night)
        assertEquals(atMills(monday, 22, 30), mondayNoon?.triggerAtMillis)

        val mondayLate = LogNudge.next(custom, atMills(monday, 22, 45), zone)
        assertEquals(monday.plusDays(1), mondayLate?.night)
        assertEquals(atMills(monday.plusDays(1), 23, 30), mondayLate?.triggerAtMillis)
    }

    @Test
    fun aShiftThatEndsAfterMidnightNudgesAfterItsRealEnd() {
        // Monday runs 20:00–02:00, so the night is Monday and the nudge is Tuesday 02:30.
        val wrapped = settings(
            startMinute = 20 * 60,
            endMinute = 2 * 60,
        )
        val trigger = LogNudge.next(wrapped, atMills(monday, 21), zone)
        assertEquals(monday, trigger?.night)
        assertEquals(atMills(monday.plusDays(1), 2), trigger?.endAtMillis)
        assertEquals(atMills(monday.plusDays(1), 2, 30), trigger?.triggerAtMillis)
    }

    @Test
    fun alreadyScheduledTriggerIsNotChosenAgain() {
        // Exactly at 23:30 the Monday trigger has passed, so the next Monday is the answer.
        val trigger = LogNudge.next(settings(), atMills(monday, 23, 30), zone)
        assertEquals(monday.plusDays(7), trigger?.night)
    }

    @Test
    fun emptyDrivingDaysFallsBackToEveryNight() {
        val trigger = LogNudge.next(settings(days = emptySet()), atMills(monday, 12), zone)
        assertEquals(monday, trigger?.night)
    }

    @Test
    fun needsNudgeWhenNoShiftIsSavedForTheNight() {
        assertTrue(LogNudge.needsNudge(emptyList(), monday))
    }

    @Test
    fun aLoggedShiftForTheNightSilencesTheNudge() {
        val logged = listOf(Shift(id = "s1", date = Dates.key(monday), uberCents = 12_000L, minutes = 240))
        assertFalse(LogNudge.needsNudge(logged, monday))
        // Another night's shift says nothing about this one.
        assertTrue(LogNudge.needsNudge(logged, monday.plusDays(1)))
    }

    @Test
    fun aCostOnlyRowIsNotALoggedNight() {
        val foodOnly = listOf(Shift(id = "s2", date = Dates.key(monday), foodCents = 1_200L))
        assertTrue(foodOnly.single().costOnly)
        assertTrue(LogNudge.needsNudge(foodOnly, monday))
    }
}
