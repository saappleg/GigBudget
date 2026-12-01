package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The 10.5 readings: a week driven by hand, a goal counted in the nightly number, the rental's
 * overage charged, the car's wear on a night, one week against the last, and the month's ask per
 * night.
 */
class FollowUpsTest {

    private val today = LocalDate.of(2026, 11, 24) // a Tuesday

    private fun settings(days: Set<DayOfWeek> = setOf(DayOfWeek.TUESDAY)) = Settings(
        drivingDays = days,
        payoutDay = DayOfWeek.MONDAY,
    )

    private fun shift(date: LocalDate, cents: Long, milesTenths: Int = 0) = Shift(
        id = "s-${Dates.key(date)}",
        date = Dates.key(date),
        uberCents = cents,
        milesTenths = milesTenths,
    )

    @Test
    fun `a date can be driven without changing the weekly pattern`() {
        val state = AppState(settings = settings())
        val monday = today.minusDays(1)
        assertFalse(Schedule.isNight(state, monday))

        val added = state.copy(drivenAnyway = setOf(Dates.key(monday)))
        assertTrue(Schedule.isNight(added, monday))
        // The pattern itself is untouched, so next Monday is still a rest day.
        assertFalse(Schedule.isNight(added, monday.minusWeeks(1)))

        // A skip on the same date wins: the later decision is the one the driver meant.
        val rested = added.copy(skipped = setOf(Dates.key(monday)))
        assertFalse(Schedule.isNight(rested, monday))
    }

    @Test
    fun `an added night carries its own target`() {
        // A Sunday, which is not a usual night, added by hand for one week.
        val sunday = today.plusDays(5)
        val state = AppState(
            settings = settings(),
            drivenAnyway = setOf(Dates.key(sunday)),
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 20_000,
                    dueDate = Dates.key(today.plusDays(8)),
                ),
            ),
        )
        val target = TargetEngine.compute(state, today)
        val added = target.week.firstOrNull { it.date == sunday }
        assertNotNull(added)
        assertTrue(added!!.isNight)
        assertTrue(added.totalCents > 0L)
    }

    @Test
    fun `a goal counted in the target is spread over the nights before its date`() {
        val goal = Goal(
            id = "g",
            name = "Transmission",
            targetCents = 10_000,
            byDate = Dates.key(today.plusDays(14)),
            startedOn = Dates.key(today),
            countInTarget = true,
        )
        val state = AppState(settings = settings(), goals = listOf(goal))
        val target = TargetEngine.compute(state, today)

        // Two Tuesdays before the date: today and next week. 10,000 over two nights is 5,000 each.
        assertEquals(5_000L, target.nextShift?.goalCents)
        assertEquals(5_000L, target.weekSummary.goalCents)
        assertTrue((target.nextShift?.totalCents ?: 0L) >= 5_000L)
        assertEquals(5_000L, Goals.progress(goal, state, today).askPerNightCents)
    }

    @Test
    fun `a goal is left out of the target unless it is asked for or already closed`() {
        val base = Goal(
            id = "g",
            name = "Transmission",
            targetCents = 10_000,
            byDate = Dates.key(today.plusDays(14)),
            startedOn = Dates.key(today),
        )
        val off = TargetEngine.compute(AppState(settings = settings(), goals = listOf(base)), today)
        assertEquals(0L, off.weekSummary.goalCents)

        val closed = TargetEngine.compute(
            AppState(
                settings = settings(),
                goals = listOf(
                    base.copy(countInTarget = true, closedOn = Dates.key(today)),
                ),
            ),
            today,
        )
        assertEquals(0L, closed.weekSummary.goalCents)
    }

    @Test
    fun `miles past a rental allowance are charged to the week`() {
        val state = AppState(
            settings = settings().copy(
                rentalMilesTenths = 1_000,
                rentalOverageCents = 25L,
            ),
            // 120 miles in the week: 20 over the allowance at 25c a mile is $5.00.
            shifts = listOf(shift(today, 20_000, milesTenths = 1_200)),
        )
        val start = Dates.payWeekStart(today, DayOfWeek.MONDAY)
        assertEquals(500L, Vehicle.rentalOverageCents(state, start, start.plusDays(6)))

        val target = TargetEngine.compute(state, today)
        assertEquals(500L, target.weekSummary.spentCents)
    }

    @Test
    fun `the car's wear is priced on the miles driven and taken off the night`() {
        val state = AppState(
            settings = settings().copy(
                carYearlyCents = 240_000L,
                carYearlyMilesTenths = 300_000,
            ),
            shifts = listOf(shift(today, 20_000, milesTenths = 1_000)),
        )
        // $2,400 over 30,000 miles is 8c a mile, so 100 miles is $8.00 of wear.
        val insights = Stats.compute(state, today)
        assertEquals(800L, insights.wearCents)
        assertEquals(20_000L - 800L, insights.netAfterCarCents)
        assertEquals(19_200L, insights.netAfterCarPerNightCents)
    }

    @Test
    fun `this week is compared with the one before`() {
        val lastStart = Dates.payWeekStart(today, DayOfWeek.MONDAY).minusWeeks(1)
        val state = AppState(
            settings = settings(),
            shifts = listOf(
                shift(today, 20_000, milesTenths = 500),
                shift(lastStart.plusDays(2), 10_000, milesTenths = 500),
            ),
        )
        val compare = Compare.weeks(state, today)
        assertTrue(compare.comparable)
        assertEquals(10_000L, compare.current.netCents - compare.previous.netCents)
        val net = compare.changes.first { it.label == "Net" }
        assertEquals(true, net.better)
        assertEquals("+${Money.format(10_000L)}", net.delta)
    }

    @Test
    fun `a week with nothing logged is not a trend`() {
        val compare = Compare.weeks(AppState(settings = settings()), today)
        assertFalse(compare.comparable)
        assertTrue(compare.headline.contains("nothing logged", ignoreCase = true))
    }

    @Test
    fun `the month's total is read as an amount per remaining night`() {
        val state = AppState(
            settings = settings(),
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 30_000,
                    dueDate = Dates.key(today.plusDays(10)),
                ),
            ),
        )
        val reading = Horizon.read(state, today)
        assertEquals(30_000L, reading.totalCents)
        // Two Tuesdays fall inside the horizon: today and a week from today.
        assertEquals(2, reading.nightsLeft)
        assertEquals(15_000L, reading.perNightCents)
    }
}
