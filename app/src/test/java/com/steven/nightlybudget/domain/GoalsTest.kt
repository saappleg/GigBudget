package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** A goal read from the nights since it started: net, rate and how many nights are left. */
class GoalsTest {

    private val today = LocalDate.of(2026, 11, 24)

    private val goal = Goal(
        id = "g",
        name = "Transmission",
        targetCents = 10_000,
        byDate = Dates.key(today.plusDays(10)),
        startedOn = Dates.key(today.minusDays(4)),
    )

    private fun shift(date: LocalDate, cents: Long, food: Long = 0L, gas: Long = 0L) = Shift(
        id = "s-${Dates.key(date)}",
        date = Dates.key(date),
        uberCents = cents,
        foodCents = food,
        gasCents = gas,
    )

    @Test
    fun `progress is the net the nights since it started kept`() {
        val state = AppState(
            shifts = listOf(
                shift(today.minusDays(4), 6_000, food = 1_000),
                shift(today.minusDays(3), 5_000, gas = 2_000),
                // Before the goal started: this money is not the goal's.
                shift(today.minusDays(20), 50_000),
            ),
        )
        val progress = Goals.progress(goal, state, today)
        assertEquals(8_000L, progress.savedCents)
        assertEquals(2, progress.nights)
        assertEquals(4_000L, progress.perNightCents)
        assertEquals(2_000L, progress.remainingCents)
        assertEquals(1, progress.nightsNeeded)
        assertEquals(10L, progress.daysLeft)
        assertFalse(progress.done)
    }

    @Test
    fun `a goal past its amount is reached`() {
        val state = AppState(shifts = listOf(shift(today.minusDays(1), 20_000)))
        val progress = Goals.progress(goal, state, today)
        assertTrue(progress.done)
        assertEquals(0L, progress.remainingCents)
        assertNull(progress.nightsNeeded)
        assertEquals(1f, progress.progress)
    }

    @Test
    fun `no nights yet means no rate to promise`() {
        val progress = Goals.progress(goal, AppState(), today)
        assertEquals(0L, progress.savedCents)
        assertFalse(progress.hasRate)
        assertNull(progress.nightsNeeded)
        assertNull(progress.behind)
    }

    @Test
    fun `a date that needs more nights than the schedule has reads as behind`() {
        val tight = goal.copy(byDate = Dates.key(today.plusDays(1)), targetCents = 500_000)
        val state = AppState(
            shifts = listOf(shift(today.minusDays(1), 10_000)),
            settings = Settings(drivingDays = setOf(today.plusDays(1).dayOfWeek)),
        )
        val progress = Goals.progress(tight, state, today)
        assertEquals(1, progress.nightsAvailable)
        assertTrue(progress.nightsNeeded!! > 1)
        assertTrue(progress.behind == true)
    }

    @Test
    fun `the list reads every goal against the same nights`() {
        val state = AppState(
            goals = listOf(goal, goal.copy(id = "g2", name = "Week off", targetCents = 2_000)),
            shifts = listOf(shift(today.minusDays(1), 5_000)),
        )
        val all = Goals.all(state, today)
        assertEquals(2, all.size)
        assertTrue(all[1].done)
    }
}
