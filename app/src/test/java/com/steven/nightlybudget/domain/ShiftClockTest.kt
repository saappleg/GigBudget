package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ShiftClockTest {
    private val start = 1_000_000L
    private val minute = 60_000L

    private fun stateAt(startedAt: Long?, breakStartedAt: Long? = null, banked: Long = 0L) =
        AppState(activeShiftStartedAt = startedAt, activeBreakStartedAt = breakStartedAt, activeBreakMillis = banked)

    @Test
    fun `no shift means no time`() {
        assertEquals(0L, ShiftClock.workingMinutes(stateAt(null), start + 90 * minute))
    }

    @Test
    fun `a plain shift counts every minute`() {
        assertEquals(90L, ShiftClock.workingMinutes(stateAt(start), start + 90 * minute))
    }

    @Test
    fun `a finished break is removed from the hours`() {
        val state = stateAt(start, banked = 25 * minute)
        assertEquals(65L, ShiftClock.workingMinutes(state, start + 90 * minute))
        assertEquals(90 * minute - 25 * minute, ShiftClock.workingMillis(state, start + 90 * minute))
    }

    @Test
    fun `a break in progress is removed while it runs`() {
        val state = stateAt(start, breakStartedAt = start + 40 * minute)
        // 90 minutes elapsed, 50 of them on break so far.
        assertEquals(40L, ShiftClock.workingMinutes(state, start + 90 * minute))
        assertEquals(50 * minute, ShiftClock.breakMillis(state, start + 90 * minute))
    }

    @Test
    fun `several breaks add up`() {
        // 110 minutes elapsed: 15 banked plus a 10-minute break still running.
        val state = stateAt(start, breakStartedAt = start + 100 * minute, banked = 15 * minute)
        assertEquals(85 * minute, ShiftClock.workingMillis(state, start + 110 * minute))
    }

    @Test
    fun `the clock never runs backwards`() {
        val state = stateAt(start, banked = 120 * minute)
        assertEquals(0L, ShiftClock.workingMillis(state, start + 10 * minute))
    }

    @Test
    fun `the selected end caps work time and removes only the break before it`() {
        val end = start + 5 * 60 * minute
        val state = stateAt(start, banked = 30 * minute).copy(activeShiftEndAtMillis = end)

        assertEquals(270L, ShiftClock.workingMinutes(state, end + 90 * minute))
    }

    @Test
    fun `a break still running at the deadline is counted only until the deadline`() {
        val end = start + 5 * 60 * minute
        val state = stateAt(start, breakStartedAt = end - 20 * minute).copy(activeShiftEndAtMillis = end)

        assertEquals(280L, ShiftClock.workingMinutes(state, end + 90 * minute))
    }

    @Test
    fun `durations read the way the timer prints them`() {
        assertEquals("0m", ShiftClock.short(0))
        assertEquals("25m", ShiftClock.short(25))
        assertEquals("1h 05m", ShiftClock.short(65))
        assertEquals("4m 05s", ShiftClock.ticking(245_000L))
    }
}
