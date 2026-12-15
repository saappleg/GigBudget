package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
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
}
