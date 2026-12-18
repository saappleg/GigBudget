package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ShiftScheduleTest {
    private val newYork = ZoneId.of("America/New_York")

    private fun settings(endHour: Int, endMinute: Int = 0) = Settings(
        shiftStartMinuteOfDay = 22 * 60,
        shiftEndTimeMinuteOfDay = endHour * 60 + endMinute,
        shiftMinutes = 360,
    )

    @Test
    fun `an evening shift ends the next morning at its saved local time`() {
        val start = ZonedDateTime.of(2026, 12, 13, 23, 0, 0, 0, newYork).toInstant()
        val deadline = Instant.ofEpochMilli(
            ShiftSchedule.nextEndAtMillis(start.toEpochMilli(), settings(4), newYork),
        ).atZone(newYork)

        assertEquals(LocalDateTime.of(2026, 12, 14, 4, 0), deadline.toLocalDateTime())
        assertEquals(300, ShiftSchedule.minutesUntilEnd(start.toEpochMilli(), deadline.toInstant().toEpochMilli()))
    }

    @Test
    fun `a one am start inside the window ends at four that same morning`() {
        val start = ZonedDateTime.of(2026, 12, 14, 1, 0, 0, 0, newYork).toInstant()
        val deadline = ShiftSchedule.nextEndAtMillis(start.toEpochMilli(), settings(4), newYork)

        assertEquals(
            LocalDateTime.of(2026, 12, 14, 4, 0),
            Instant.ofEpochMilli(deadline).atZone(newYork).toLocalDateTime(),
        )
        assertEquals(180, ShiftSchedule.minutesUntilEnd(start.toEpochMilli(), deadline))
    }

    @Test
    fun `editing a running shift uses the same window date and exposes an end already passed`() {
        val start = ZonedDateTime.of(2026, 12, 13, 23, 0, 0, 0, newYork).toInstant()
        val currentEnd = ZonedDateTime.of(2026, 12, 14, 4, 0, 0, 0, newYork).toInstant()
        val edited = ShiftSchedule.editedEndForCurrentWindowAtMillis(
            startedAtMillis = start.toEpochMilli(),
            currentEndAtMillis = currentEnd.toEpochMilli(),
            settings = settings(4),
            newEndMinuteOfDay = 2 * 60 + 30,
            zone = newYork,
        )

        assertEquals(
            LocalDateTime.of(2026, 12, 14, 2, 30),
            Instant.ofEpochMilli(edited).atZone(newYork).toLocalDateTime(),
        )
    }

    @Test
    fun `a spring gap resolves to the first valid local time after the gap`() {
        val start = ZonedDateTime.of(2026, 3, 8, 0, 30, 0, 0, newYork).toInstant()
        val deadline = ShiftSchedule.nextEndAtMillis(
            start.toEpochMilli(),
            Settings(shiftEndTimeMinuteOfDay = 2 * 60 + 30),
            newYork,
        )

        assertEquals(
            LocalDateTime.of(2026, 3, 8, 3, 0),
            Instant.ofEpochMilli(deadline).atZone(newYork).toLocalDateTime(),
        )
        assertEquals(90, Duration.between(start, Instant.ofEpochMilli(deadline)).toMinutes().toInt())
    }

    @Test
    fun `the later occurrence of a repeated fall time avoids stopping an hour early`() {
        val start = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, newYork).toInstant()
        val deadline = ShiftSchedule.nextEndAtMillis(
            start.toEpochMilli(),
            Settings(shiftEndTimeMinuteOfDay = 90),
            newYork,
        )

        assertEquals(
            ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, newYork).withLaterOffsetAtOverlap(),
            Instant.ofEpochMilli(deadline).atZone(newYork),
        )
        assertEquals(150, Duration.between(start, Instant.ofEpochMilli(deadline)).toMinutes().toInt())
    }

    @Test
    fun `weekday shift end and budget cutoff follow that nights saved window`() {
        val monday = LocalDate.of(2026, 3, 2)
        val settings = Settings(
            nightCutoffFollowsShiftEnd = true,
            nightShiftWindows = mapOf(
                DayOfWeek.MONDAY to ShiftWindow(18 * 60, 1 * 60),
                DayOfWeek.TUESDAY to ShiftWindow(19 * 60, 5 * 60),
            ),
        )
        val mondayEnd = ShiftSchedule.nightEndAtMillis(monday, settings, newYork)
        val tuesdayAt0059 = ZonedDateTime.of(2026, 3, 3, 0, 59, 0, 0, newYork).toInstant().toEpochMilli()
        val tuesdayAt0100 = ZonedDateTime.of(2026, 3, 3, 1, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val tuesdayEnd = ShiftSchedule.nightEndAtMillis(monday.plusDays(1), settings, newYork)

        assertEquals(LocalDateTime.of(2026, 3, 3, 1, 0), Instant.ofEpochMilli(mondayEnd).atZone(newYork).toLocalDateTime())
        assertEquals(monday, ShiftSchedule.budgetNightDateAt(settings, tuesdayAt0059, newYork))
        assertEquals(monday.plusDays(1), ShiftSchedule.budgetNightDateAt(settings, tuesdayAt0100, newYork))
        assertEquals(LocalDateTime.of(2026, 3, 4, 5, 0), Instant.ofEpochMilli(tuesdayEnd).atZone(newYork).toLocalDateTime())
        assertEquals(tuesdayAt0100, ShiftSchedule.nextBudgetBoundaryAfterMillis(tuesdayAt0059, settings, newYork))
    }

    @Test
    fun `editing an active per weekday shift resolves the new end from its own start time`() {
        val tuesday = LocalDate.of(2026, 3, 3)
        val settings = Settings(
            shiftStartMinuteOfDay = 18 * 60,
            shiftEndTimeMinuteOfDay = 4 * 60,
            nightShiftWindows = mapOf(
                DayOfWeek.TUESDAY to ShiftWindow(10 * 60, 14 * 60),
            ),
        )
        val startedAt = ZonedDateTime.of(2026, 3, 3, 11, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val currentEnd = ZonedDateTime.of(2026, 3, 3, 14, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val edited = ShiftSchedule.editedEndForCurrentWindowAtMillis(
            startedAtMillis = startedAt,
            currentEndAtMillis = currentEnd,
            settings = settings,
            newEndMinuteOfDay = 22 * 60,
            zone = newYork,
        )

        assertEquals(
            LocalDateTime.of(2026, 3, 3, 22, 0),
            Instant.ofEpochMilli(edited).atZone(newYork).toLocalDateTime(),
        )
    }
}
