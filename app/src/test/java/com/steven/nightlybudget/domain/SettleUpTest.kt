package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class SettleUpTest {

    private val today = LocalDate.of(2026, 11, 24) // a Tuesday

    @Test
    fun `a logged night reports what it paid per hour`() {
        val shift = Shift(id = "s", date = "2026-11-24", uberCents = 15_000L, minutes = 300)
        // $150 over five hours is $30 an hour, in cents, exactly.
        assertEquals(3_000L, shift.perHourCents)
    }

    @Test
    fun `a night without hours has no hourly rate`() {
        assertEquals(0L, Shift(id = "s", date = "2026-11-24", uberCents = 10_000L).perHourCents)
    }

    @Test
    fun `a week's close states the gap against its target`() {
        val state = AppState(
            items = listOf(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 70_000L,
                    dueDate = "2026-11-27",
                    recurrence = Recurrence.ONE_TIME,
                ),
            ),
            shifts = listOf(
                Shift(id = "s1", date = "2026-11-23", uberCents = 20_000L, minutes = 240),
                Shift(id = "s2", date = "2026-11-24", uberCents = 10_000L, minutes = 180),
            ),
            settings = Settings(
                onboarded = true,
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = setOf(
                    DayOfWeek.TUESDAY,
                    DayOfWeek.WEDNESDAY,
                    DayOfWeek.THURSDAY,
                    DayOfWeek.FRIDAY,
                ),
            ),
        )

        val close = SettleUp.of(state, TargetEngine.compute(state, today))

        assertEquals(LocalDate.of(2026, 11, 23), close.start)
        assertEquals(LocalDate.of(2026, 11, 29), close.end)
        assertEquals(30_000L, close.earnedCents)
        assertEquals(2, close.nightsWorked)
        assertEquals(70_000L, close.targetCents)
        assertEquals(40_000L, close.gapCents)
        assertEquals(0L, close.surplusCents)
        assertTrue(close.gapCents > 0L)
    }

    @Test
    fun `the last days of the week are the closing ones`() {
        val close = WeekClose(
            start = today,
            end = today.plusDays(6),
            today = today.plusDays(5),
            targetCents = 50_000L,
            earnedCents = 60_000L,
            spentCents = 5_000L,
            nightsWorked = 4,
            nightsPlanned = 5,
            carryCents = 0L,
            nextWeekCents = 40_000L,
            nextWeekNights = 3,
        )

        assertEquals(2, close.daysLeft)
        assertTrue(close.closing)
        assertEquals(55_000L, close.netCents)
        assertEquals(5_000L, close.surplusCents)
        assertEquals(0L, close.gapCents)
        // 400.00 over three nights rounds up so the last night is never short.
        assertEquals(13_334L, close.perNightNextCents)
        assertFalse(close.headline.startsWith("$0"))
    }
}
