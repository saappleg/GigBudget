package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The two extra What-if previews: working one more night, and running every scheduled shift an
 * hour longer. Both agree with the target engine, and neither invents a rate when the driver has
 * not logged enough hours yet.
 */
class WhatIfExtraTest {

    private val today = LocalDate.of(2026, 11, 23) // a Monday
    private val noon = LocalTime.NOON
    private val actualNow = LocalDateTime.of(today, noon)
    private val sunday = today.plusDays(6) // 2026-11-29, not a usual driving night

    private fun shift(date: LocalDate, minutes: Int, cents: Long) = Shift(
        id = "s-${Dates.key(date)}",
        date = Dates.key(date),
        uberCents = cents,
        minutes = minutes,
    )

    private fun state(
        shifts: List<Shift> = emptyList(),
        settings: Settings = Settings(),
    ): AppState = AppState(
        shifts = shifts,
        items = listOf(
            BudgetItem("rent", "Rent", 30_000L, Dates.key(today.plusDays(5)), Recurrence.ONE_TIME),
        ),
        settings = settings,
    )

    /** Four logged weeks at 300 minutes and $100 a night: $20 an hour. */
    private fun history(minutes: Int = 300, cents: Long = 10_000L, weeks: Int = 4) =
        (1..weeks).map { week -> shift(today.minusWeeks(week.toLong()).minusDays(2), minutes, cents) }

    @Test
    fun `an added night raises the seven-day target and hours by the engine's own numbers`() {
        val base = state()

        val reading = WhatIfExtra.extraNight(base, today, sunday, noon, actualNow)
        assertNotNull(reading)
        reading!!

        val expectedBase = TargetEngine.compute(base, today, noon, actualNow)
        val preview = base.copy(drivenAnyway = base.drivenAnyway + Dates.key(sunday))
        val expectedAfter = TargetEngine.compute(preview, today, noon, actualNow)

        assertEquals(expectedBase.nextSeven.targetCents, reading.baselineWeekTargetCents)
        assertEquals(expectedAfter.nextSeven.targetCents, reading.withNightWeekTargetCents)
        assertEquals(expectedBase.nextSeven.nightsLeft, reading.baselineNightsLeft)
        assertEquals(expectedBase.nextSeven.nightsLeft + 1, reading.withNightNightsLeft)
        // Monday to Saturday are usual driving nights (6 x 5 hours); Sunday adds 5 more.
        assertEquals(6 * 300, reading.baselineWeekMinutes)
        assertEquals(7 * 300, reading.withNightWeekMinutes)
        assertEquals(300, reading.extraMinutes)
        assertEquals(300, reading.weekMinutesDelta)
        // The added night carries gas and food ($60) and does not cut the bill.
        assertEquals(6_000L, reading.weekTargetDeltaCents)
        assertTrue(reading.withNightWeekTargetCents > reading.baselineWeekTargetCents)
    }

    @Test
    fun `only rest days in the seven days ahead are offered`() {
        val base = state()
        assertEquals(listOf(sunday), WhatIfExtra.eligibleNights(base, today))

        val mondaysOnly = state(settings = Settings(drivingDays = setOf(DayOfWeek.MONDAY)))
        assertEquals(
            (1L..6L).map { today.plusDays(it) },
            WhatIfExtra.eligibleNights(mondaysOnly, today),
        )
    }

    @Test
    fun `a scheduled, skipped, planned-off or already-added night is not offered`() {
        val base = state()
        // Monday is a scheduled driving night.
        assertNull(WhatIfExtra.extraNight(base, today, today, noon, actualNow))

        val skipped = base.copy(skipped = setOf(Dates.key(sunday)))
        assertNull(WhatIfExtra.extraNight(skipped, today, sunday, noon, actualNow))

        val off = base.copy(timeOff = setOf(Dates.key(sunday)))
        assertNull(WhatIfExtra.extraNight(off, today, sunday, noon, actualNow))
        assertTrue(WhatIfExtra.eligibleNights(off, today).isEmpty())

        val added = base.copy(drivenAnyway = setOf(Dates.key(sunday)))
        assertNull(WhatIfExtra.extraNight(added, today, sunday, noon, actualNow))

        // A skipped rest day is a later decision that wins: it is never offered as an extra night.
        val mondaysOnly = state(settings = Settings(drivingDays = setOf(DayOfWeek.MONDAY)))
        val tuesday = today.plusDays(1)
        val tuesdaySkipped = mondaysOnly.copy(skipped = setOf(Dates.key(tuesday)))
        assertFalse(tuesday in WhatIfExtra.eligibleNights(tuesdaySkipped, today))
        assertNull(WhatIfExtra.extraNight(tuesdaySkipped, today, tuesday, noon, actualNow))

        // Outside the seven days the Plan screen shows.
        assertNull(WhatIfExtra.extraNight(base, today, today.plusDays(7), noon, actualNow))
    }

    @Test
    fun `with no history an extra night is not priced`() {
        val reading = WhatIfExtra.extraNight(state(), today, sunday, noon, actualNow)!!
        assertTrue(reading.evidence.learning)
        assertEquals(0L, reading.evidence.ratePerHourCents)
        assertEquals(0L, reading.expectedExtraCents)
        // The target and hours still change; only the earnings estimate waits for history.
        assertEquals(300, reading.extraMinutes)
        assertTrue(reading.weekTargetDeltaCents > 0L)
    }

    @Test
    fun `a thin sample of hours is still a learning state`() {
        // 120 minutes is below the Coach's 180-minute trust bar.
        val thin = state(shifts = history(minutes = 120, cents = 10_000L, weeks = 1))
        val reading = WhatIfExtra.extraNight(thin, today, sunday, noon, actualNow)!!
        assertTrue(reading.evidence.learning)
        assertEquals(0L, reading.evidence.ratePerHourCents)
        assertEquals(0L, reading.expectedExtraCents)
    }

    @Test
    fun `the driver's own hourly rate prices the extra time`() {
        val withHistory = state(shifts = history())
        val reading = WhatIfExtra.extraNight(withHistory, today, sunday, noon, actualNow)!!

        assertFalse(reading.evidence.learning)
        assertEquals(1_200, reading.evidence.minutes)
        assertEquals(4, reading.evidence.nights)
        assertEquals(2_000L, reading.evidence.ratePerHourCents)
        // Five extra hours at $20 an hour.
        assertEquals(10_000L, reading.expectedExtraCents)
    }

    @Test
    fun `an hour on each scheduled shift agrees with the engine and adds planned hours`() {
        val base = state()
        val reading = WhatIfExtra.extraHour(base, today, noon, actualNow)

        val expectedBase = TargetEngine.compute(base, today, noon, actualNow)
        assertEquals(expectedBase.nextSeven.targetCents, reading.baselineWeekTargetCents)
        assertEquals(6 * 300, reading.baselineWeekMinutes)
        assertEquals(6 * 360, reading.withHourWeekMinutes)
        assertEquals(360, reading.extraMinutes)
        assertEquals(360, reading.weekMinutesDelta)
        assertEquals(6, reading.nightsExtended)
        assertTrue(reading.withHourWeekTargetCents >= reading.baselineWeekTargetCents)

        // Cross-check the after figure against the engine given the same extended windows.
        val windows = (0L..5L).associate { offset ->
            val date = today.plusDays(offset)
            val window = base.settings.shiftWindowFor(date)
            val end = (window.startMinuteOfDay + window.durationMinutes + WhatIfExtra.ADDED_HOUR_MINUTES) % 1_440
            date.dayOfWeek to ShiftWindow(window.startMinuteOfDay, end)
        }
        val preview = base.copy(
            settings = base.settings.copy(nightShiftWindows = base.settings.nightShiftWindows + windows),
        )
        val expectedAfter = TargetEngine.compute(preview, today, noon, actualNow)
        assertEquals(expectedAfter.nextSeven.targetCents, reading.withHourWeekTargetCents)
    }

    @Test
    fun `an hour is not added past the twelve-hour cap`() {
        val long = state(settings = Settings(shiftMinutes = 720))
        assertEquals(720, long.settings.shiftWindowFor(today).durationMinutes)

        val reading = WhatIfExtra.extraHour(long, today, noon, actualNow)
        assertEquals(0, reading.nightsExtended)
        assertEquals(0, reading.extraMinutes)
        assertEquals(0, reading.weekMinutesDelta)
        assertEquals(reading.baselineWeekMinutes, reading.withHourWeekMinutes)
        assertEquals(reading.baselineWeekTargetCents, reading.withHourWeekTargetCents)
    }

    @Test
    fun `a running shift keeps its started length when an hour is added`() {
        val startedAt = today.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val running = state().copy(
            activeShiftStartedAt = startedAt,
            activeShiftMinutes = 240,
            activeShiftEndAtMillis = startedAt + 240 * 60_000L,
        )
        assertEquals(240, ShiftClock.plannedMinutes(running, today))

        val reading = WhatIfExtra.extraHour(running, today, noon, actualNow)
        // Tonight runs 240 minutes whatever the plan says; the other five scheduled nights gain an hour.
        assertEquals(5 * 60, reading.extraMinutes)
        assertEquals(6, reading.nightsExtended)
    }

    @Test
    fun `an extra hour is not priced without enough history and is priced with it`() {
        val learning = WhatIfExtra.extraHour(state(), today, noon, actualNow)
        assertTrue(learning.evidence.learning)
        assertEquals(0L, learning.expectedExtraCents)
        assertEquals(360, learning.extraMinutes)

        val priced = WhatIfExtra.extraHour(state(shifts = history()), today, noon, actualNow)
        assertFalse(priced.evidence.learning)
        assertEquals(2_000L, priced.evidence.ratePerHourCents)
        // Six extra hours at $20 an hour.
        assertEquals(12_000L, priced.expectedExtraCents)
    }
}
