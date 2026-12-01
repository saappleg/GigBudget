package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** What a night was planned to cost against what the nights actually cost. */
class AllowanceTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun shift(
        date: LocalDate,
        cents: Long,
        food: Long = 0L,
        other: Long = 0L,
        gas: Long = 0L,
    ) = Shift(
        id = "s-${Dates.key(date)}",
        date = Dates.key(date),
        uberCents = cents,
        foodCents = food,
        otherCents = other,
        gasCents = gas,
    )

    @Test
    fun `the plan is the allowance over the nights actually worked`() {
        val state = AppState(
            shifts = listOf(
                shift(today, 10_000, food = 1_500, other = 500),
                shift(today.minusDays(1), 8_000),
            ),
            fillUps = listOf(
                FillUp(
                    id = "f",
                    date = Dates.key(today),
                    gallonsThousandths = 8_000,
                    costCents = 4_000,
                ),
            ),
        )
        val reading = Allowances.read(state, today)
        assertEquals(2, reading.nights)
        assertEquals(12_000L, reading.plannedCents)
        assertEquals(6_000L, reading.actualCents)
        assertEquals(6_000L, reading.plannedPerNightCents)
        assertEquals(3_000L, reading.actualPerNightCents)
        assertFalse(reading.over)
        assertTrue(reading.hasReading)
    }

    @Test
    fun `a night with no earnings is not a worked night`() {
        val state = AppState(
            shifts = listOf(
                shift(today, 10_000),
                shift(today.minusDays(2), 0L, food = 2_000),
            ),
        )
        val reading = Allowances.read(state, today)
        assertEquals(1, reading.nights)
        assertEquals(6_000L, reading.plannedCents)
        assertEquals(2_000L, reading.actualCents)
    }

    @Test
    fun `spending past the plan reads as over`() {
        val state = AppState(
            shifts = listOf(shift(today, 10_000, food = 5_000, gas = 4_000)),
        )
        val reading = Allowances.read(state, today)
        assertTrue(reading.over)
        assertEquals(3_000L, reading.overPerNightCents)
        assertEquals(9_000L, reading.actualPerNightCents)
    }

    @Test
    fun `nothing worked leaves no reading`() {
        val reading = Allowances.read(AppState(), today)
        assertFalse(reading.hasReading)
        assertEquals(0L, reading.actualPerNightCents)
    }
}
