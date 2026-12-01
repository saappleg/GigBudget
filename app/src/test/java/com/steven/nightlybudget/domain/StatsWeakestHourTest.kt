package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The night that looks fine on gross and is the worst of the week per hour. */
class StatsWeakestHourTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun shift(daysAgo: Long, cents: Long, minutes: Int) = Shift(
        id = "s$daysAgo",
        date = Dates.key(today.minusDays(daysAgo)),
        uberCents = cents,
        minutes = minutes,
    )

    @Test
    fun `the long ordinary night is named as the worst paid hour`() {
        val state = AppState(
            shifts = listOf(
                shift(3, 15_000L, 300), // $30/hr
                shift(2, 18_000L, 420), // $25.71/hr, the worst
                shift(1, 12_000L, 180), // $40/hr
            ),
        )

        val insights = Stats.compute(state, today)

        val weakest = insights.weakestRate
        assertEquals(today.minusDays(2), weakest?.date)
        assertEquals(2_571L, weakest?.perHourCents)
        assertEquals(420, weakest?.minutes)
    }

    @Test
    fun `nights without hours are not ranked`() {
        val state = AppState(
            shifts = listOf(
                shift(2, 9_000L, 0),
                shift(1, 12_000L, 240),
            ),
        )

        val insights = Stats.compute(state, today)

        assertEquals(today.minusDays(1), insights.weakestRate?.date)
    }

    @Test
    fun `no hours means no ranking at all`() {
        val insights = Stats.compute(AppState(shifts = listOf(shift(1, 9_000L, 0))), today)
        assertNull(insights.weakestRate)
    }
}
