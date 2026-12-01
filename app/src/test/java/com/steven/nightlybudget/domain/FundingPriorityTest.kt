package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A night is about the bill that leaves first.
 *
 * The night's shares used to be listed largest first, and the money already on hand was applied to
 * the night as a single figure, so a night earning for a big payment next week and a small one
 * tomorrow said only "$800 of $2,500 covered" — it never said which of the two the balance had
 * actually paid for. The shares are now in due-date order, and the balance is laid onto them in that
 * order, so the earliest bill is the one that reads covered.
 */
class FundingPriorityTest {

    private val monday = LocalDate.of(2026, 3, 2)
    private val everyDay = DayOfWeek.entries.toSet()

    private fun state(balances: Map<Account, Long>, items: List<BudgetItem>) = AppState(
        balances = balances,
        items = items,
        settings = Settings(
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            drivingDays = everyDay,
        ),
    )

    private val sooner = BudgetItem(
        "a",
        "Cat food",
        1_000L,
        Dates.key(monday.plusDays(2)),
        Recurrence.ONE_TIME,
    )
    private val later = BudgetItem(
        "b",
        "Rental",
        6_000L,
        Dates.key(monday.plusDays(3)),
        Recurrence.ONE_TIME,
    )

    @Test
    fun `the night lists the soonest bill first, whatever its size`() {
        val tonight = TargetEngine
            .compute(state(emptyMap(), listOf(sooner, later)), monday, LocalTime.of(10, 0))
            .week
            .first { it.date == monday }

        assertEquals(2, tonight.funded.size)
        // Cat food leaves a day before the rental, so it is the first line even though it is smaller.
        assertEquals("Cat food", tonight.funded.first().itemName)
        assertEquals(500L, tonight.funded.first().cents)
        assertEquals(monday.plusDays(2), tonight.funded.first().dueDate)
        assertEquals("Rental", tonight.funded.last().itemName)
        assertEquals(2_000L, tonight.funded.last().cents)
    }

    @Test
    fun `the money on hand pays the earliest bill first`() {
        val tonight = TargetEngine
            .compute(state(mapOf(Account.CASH to 800L), listOf(sooner, later)), monday, LocalTime.of(10, 0))
            .week
            .first { it.date == monday }

        // $800 of a $2,500 night: the $500 cat food is paid in full, the rental has $300 toward it.
        assertEquals(800L, tonight.coveredCents)
        assertEquals(500L, tonight.funded.first().coveredCents)
        assertEquals(300L, tonight.funded.last().coveredCents)
        assertEquals(2_000L - 300L, tonight.funded.last().cents - tonight.funded.last().coveredCents)
    }

    @Test
    fun `a payment due tonight is ahead of one due later in the week`() {
        val tonightBill = BudgetItem(
            "c",
            "Turo",
            2_000L,
            Dates.key(monday),
            Recurrence.ONE_TIME,
        ).copy(dueTime = "21:30")
        val nextWeek = BudgetItem(
            "d",
            "Cheaper rental",
            8_000L,
            Dates.key(monday.plusDays(2)),
            Recurrence.ONE_TIME,
        )

        val tonight = TargetEngine
            .compute(state(emptyMap(), listOf(nextWeek, tonightBill)), monday, LocalTime.of(10, 0))
            .week
            .first { it.date == monday }

        // A single-night bill due at 9:30 PM is the first thing the night is earning for.
        assertEquals("Turo", tonight.funded.first().itemName)
        assertEquals(LocalTime.of(21, 30), tonight.funded.first().dueTime)
    }
}
