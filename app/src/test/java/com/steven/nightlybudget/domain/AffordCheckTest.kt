package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** A price is priced from the driver's own logged hours and the engine's own weekly target. */
class AffordCheckTest {
    private val today = LocalDate.of(2026, 11, 23) // a Monday
    private val noon = LocalTime.NOON
    private val actualNow = LocalDateTime.of(today, noon)

    private fun shift(date: LocalDate, minutes: Int, cents: Long) = Shift(
        id = "s-${Dates.key(date)}",
        date = Dates.key(date),
        uberCents = cents,
        minutes = minutes,
    )

    private fun state(shifts: List<Shift> = emptyList()) = AppState(
        shifts = shifts,
        items = listOf(
            BudgetItem("rent", "Rent", 30_000L, Dates.key(today.plusDays(5))),
        ),
        settings = Settings(),
    )

    /** Four logged weeks at 300 minutes and $100 a night: $20 an hour. */
    private fun history() = (1..4).map { week ->
        shift(today.minusWeeks(week.toLong()).minusDays(2), 300, 10_000L)
    }

    @Test
    fun `a price is priced at the logged rate and spread over the nights ahead`() {
        val base = state(shifts = history())
        val target = TargetEngine.compute(base, today, noon, actualNow)

        val reading = AffordCheck.read(base, target, 10_000L, noon, actualNow)
        assertNotNull(reading)
        reading!!

        assertEquals(10_000L, reading.amountCents)
        // $20/hr from the logged shifts, so $100 is five hours.
        assertEquals(300, reading.minutesAtLoggedRate)
        val nights = target.week.count { it.isNight }
        assertTrue(nights > 0)
        assertEquals(nights, reading.nightsAhead)
        assertEquals((10_000L + nights - 1) / nights, reading.perNightCents)

        val preview = base.copy(
            items = base.items + BudgetItem(
                "afford-check",
                "Afford check",
                10_000L,
                Dates.key(today.plusDays(AffordCheck.DUE_IN_DAYS)),
            ),
        )
        val after = TargetEngine.compute(preview, today, noon, actualNow)
        assertEquals(target.weekSummary.targetCents, reading.weekTargetBeforeCents)
        assertEquals(after.weekSummary.targetCents, reading.weekTargetAfterCents)
        assertTrue(reading.weekTargetDeltaCents > 0L)
    }

    @Test
    fun `without enough history the hours stay unknown instead of guessed`() {
        val base = state()
        val target = TargetEngine.compute(base, today, noon, actualNow)

        val reading = AffordCheck.read(base, target, 5_000L, noon, actualNow)!!
        assertNull(reading.minutesAtLoggedRate)
        assertEquals(5_000L, reading.amountCents)
    }

    @Test
    fun `a zero or negative price has no reading`() {
        val base = state()
        val target = TargetEngine.compute(base, today, noon, actualNow)

        assertNull(AffordCheck.read(base, target, 0L, noon, actualNow))
        assertNull(AffordCheck.read(base, target, -100L, noon, actualNow))
    }
}
