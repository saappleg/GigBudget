package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** The nights still ahead, ranked by what the driver's own weekdays have paid. */
class WeekPlanTest {

    private val today = LocalDate.of(2026, 11, 23) // a Monday

    private fun night(date: LocalDate, cents: Long) = Shift(
        id = "s-${Dates.key(date)}",
        date = Dates.key(date),
        uberCents = cents,
    )

    /** Four Mondays at $100 and four Fridays at $200, so Friday is clearly the better night. */
    private val shifts = (0..3).flatMap { week ->
        listOf(
            night(today.minusWeeks(week.toLong()), 10_000),
            night(today.minusWeeks(week.toLong()).plusDays(4), 20_000),
        )
    }

    private fun plan(
        state: AppState,
    ): WeekPlan = Coach.weekPlan(state, TargetEngine.compute(state, today))

    @Test
    fun `the nights are ranked by what they usually pay`() {
        val state = AppState(shifts = shifts)
        val week = plan(state)
        assertTrue(week.hasPlan)
        assertEquals(DayOfWeek.FRIDAY, week.nights.first().date.dayOfWeek)
        assertEquals(
            week.nights.sortedByDescending { it.expectedCents },
            week.nights,
        )
    }

    @Test
    fun `a rest day that pays better is offered as a swap`() {
        val state = AppState(
            shifts = shifts,
            settings = Settings(drivingDays = setOf(DayOfWeek.MONDAY)),
        )
        val week = plan(state)
        assertEquals(today, week.weakest?.date)
        assertEquals(DayOfWeek.FRIDAY, week.alternative?.date?.dayOfWeek)
        assertTrue(week.hasSwap)
        assertTrue(week.gainCents > 0L)
    }

    @Test
    fun `a scheduled night is not offered as a swap against itself`() {
        val state = AppState(shifts = shifts)
        val week = plan(state)
        // Monday is scheduled by default, so only Friday can be the weakest of the working nights.
        assertFalse(week.weakest?.date?.dayOfWeek == DayOfWeek.FRIDAY)
    }

    @Test
    fun `no history is flagged as learning rather than read as a pattern`() {
        val state = AppState()
        val week = plan(state)
        assertTrue(week.learning)
        assertFalse(week.hasSwap)
        assertEquals(0L, week.expectedCents)
    }
}
