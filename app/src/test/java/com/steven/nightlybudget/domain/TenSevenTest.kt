package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** The 10.7 readings: planned time off, money carried through the bills, and a period statement. */
class TenSevenTest {

    private val today = LocalDate.of(2026, 11, 24) // a Tuesday

    private fun settings(days: Set<DayOfWeek> = setOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY)) =
        Settings(drivingDays = days, payoutDay = DayOfWeek.MONDAY)

    @Test
    fun `a planned day off is not a night and is not a skip`() {
        val state = AppState(settings = settings())
        assertTrue(Schedule.isNight(state, today))

        val off = state.copy(timeOff = setOf(Dates.key(today)))
        assertFalse(Schedule.isNight(off, today))
        // It is a decision, not a missed night: nothing was skipped.
        assertTrue(off.skipped.isEmpty())
        assertEquals(setOf(Dates.key(today)), off.timeOff)
    }

    @Test
    fun `a week planned off carries nothing into the next one`() {
        val weekStart = Dates.payWeekStart(today, DayOfWeek.MONDAY)
        val lastStart = weekStart.minusWeeks(1)
        val short = AppState(
            settings = settings(),
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 40_000L,
                    dueDate = Dates.key(lastStart.plusDays(2)),
                ),
            ),
            // Two nights worked, both far short of what the week asked for.
            shifts = listOf(
                Shift(id = "a", date = Dates.key(lastStart.plusDays(1)), uberCents = 5_000L),
                Shift(id = "b", date = Dates.key(lastStart.plusDays(2)), uberCents = 5_000L),
            ),
        )
        val carried = TargetEngine.compute(short, today).weekSummary.carriedCents
        assertTrue(carried > 0L)

        val plannedOff = short.copy(
            timeOff = (0L..6L).map { Dates.key(lastStart.plusDays(it)) }.toSet(),
        )
        assertEquals(0L, TargetEngine.compute(plannedOff, today).weekSummary.carriedCents)

        // One day off in a bad week is still a bad week: its gap keeps carrying, or a real shortfall
        // would be hidden by a single rest day.
        val oneDayOff = short.copy(timeOff = setOf(Dates.key(lastStart.plusDays(3))))
        assertTrue(TargetEngine.compute(oneDayOff, today).weekSummary.carriedCents > 0L)
    }

    @Test
    fun `a pinned bill is never earned on a night planned off`() {
        val state = AppState(
            settings = settings(setOf(DayOfWeek.TUESDAY)),
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 9_000L,
                    dueDate = Dates.key(today.plusDays(4)),
                    pinnedNight = Dates.key(today),
                ),
            ),
        )
        val planned = TargetEngine.compute(state, today)
        assertTrue(planned.week.first { it.date == today }.isNight)
        assertEquals(9_000L, planned.week.first { it.date == today }.dueCents)

        // A date planned off is not a night: the pin rolls to the next one instead of landing on a
        // date the driver has already decided not to drive.
        val off = state.copy(timeOff = setOf(Dates.key(today)))
        val result = TargetEngine.compute(off, today)
        val todayPlan = result.week.first { it.date == today }
        assertFalse(todayPlan.isNight)
        assertTrue(todayPlan.isOff)
        assertEquals(0L, todayPlan.dueCents)
        assertEquals(today.plusWeeks(1), result.nextShift?.date)
    }

    @Test
    fun `a planned-off night is not counted as a night left this week`() {
        val state = AppState(settings = settings(setOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY)))
        val twoNights = TargetEngine.compute(state, today).weekSummary.nightsLeft
        val oneOff = state.copy(timeOff = setOf(Dates.key(today)))
        assertEquals(twoNights - 1, TargetEngine.compute(oneOff, today).weekSummary.nightsLeft)
    }

    @Test
    fun `the bills on the books are carried through the money on hand`() {
        val state = AppState(
            balances = mapOf(Account.BANK to 10_000L),
            items = listOf(
                BudgetItem(
                    id = "phone",
                    name = "Phone",
                    amountCents = 4_000L,
                    dueDate = Dates.key(today.plusDays(3)),
                ),
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 12_000L,
                    dueDate = Dates.key(today.plusDays(9)),
                ),
            ),
        )
        val projection = Projection.read(state, Horizon.read(state, today))

        assertEquals(10_000L, projection.startCents)
        assertEquals(6_000L, projection.days.first().balanceCents)
        // The rent takes the account below zero, which is the fact the nightly number never states.
        assertEquals(-6_000L, projection.low?.balanceCents)
        assertNotNull(projection.short)
        assertEquals(today.plusDays(9), projection.short?.date)
    }

    @Test
    fun `a period statement reads the nights over its own range`() {
        val state = AppState(
            settings = settings(),
            shifts = listOf(
                Shift(
                    id = "s1",
                    date = Dates.key(today.minusDays(3)),
                    uberCents = 10_000L,
                    uberTipsCents = 500L,
                    minutes = 120,
                ),
                Shift(id = "s2", date = Dates.key(today), lyftCents = 8_000L, minutes = 60),
                Shift(id = "old", date = Dates.key(today.minusDays(40)), uberCents = 99_999L),
            ),
        )
        val text = Statement.period(state, today.minusDays(29), today)

        assertTrue(text.contains("Nights worked    2"))
        // The tips are inside the platform line, not added on top of it.
        assertTrue(text.contains(Money.format(10_500L)))
        assertTrue(text.contains(Money.format(8_000L)))
        assertFalse(text.contains(Money.format(99_999L)))
        assertTrue(text.contains("Paid per hour"))
    }
}
