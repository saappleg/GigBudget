package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.TargetEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * An expense is a cost without a bill behind it: what it was and what it cost. One already paid has
 * to stop being asked for — a paid cost left as an open bill looks like money that has to be earned
 * back, and the week comes up short only on paper.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExpenseTest {

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    private val monday = LocalDate.of(2026, 11, 30)

    @Test
    fun `an expense owed is part of what must be earned`() {
        val repo = repository()

        repo.addExpense("Litter", 4_000L, monday.plusDays(2))

        val item = repo.state.value.items.single()
        assertEquals("Litter", item.name)
        assertFalse(item.closed)
        assertEquals(4_000L, repo.state.value.neededForEverything())

        // It reaches the nightly number without a recurrence, a grace period or an envelope.
        val plan = TargetEngine.compute(repo.state.value, monday)
        val pressure = plan.items.first { it.item.id == item.id }
        assertEquals(4_000L, pressure.remainingCents)
        assertTrue(pressure.perNightCents > 0L)
    }

    @Test
    fun `an expense already paid takes the money and is not asked for again`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))

        repo.addExpense("Litter", 4_000L, monday.plusDays(2), paidFrom = Account.BANK)

        val state = repo.state.value
        assertEquals(6_000L, state.balance(Account.BANK))
        val item = state.items.single()
        assertTrue(item.closed)
        assertEquals(4_000L, item.paidTowardCents)
        assertEquals(0L, state.neededForEverything())
        // A settled cost puts nothing on a night.
        assertTrue(TargetEngine.compute(state, monday).items.all { it.item.id != item.id || it.remainingCents == 0L })
    }

    @Test
    fun `an expense bigger than the account is refused, not clamped`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 1_000L))

        repo.addExpense("Litter", 4_000L, monday.plusDays(2), paidFrom = Account.BANK)

        val state = repo.state.value
        assertEquals(1_000L, state.balance(Account.BANK))
        assertTrue(state.items.isEmpty())
        assertEquals(0L, state.neededForEverything())
    }

    @Test
    fun `what is needed follows the payments already made`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        repo.addExpense("Litter", 4_000L, monday.plusDays(2))
        val item = repo.state.value.items.single()

        repo.markPaid(item.id, mapOf(Account.BANK to 1_500L), monday)

        // Part paid: the rest is still owed, and nothing more than that.
        assertEquals(2_500L, repo.state.value.neededForEverything())
        assertEquals(8_500L, repo.state.value.balance(Account.BANK))

        repo.markPaid(item.id, mapOf(Account.BANK to 2_500L), monday)

        assertEquals(0L, repo.state.value.neededForEverything())
        assertEquals(6_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `an expense only counts towards the nights before it is needed`() {
        val repo = repository()
        repo.addExpense("Litter", 4_000L, monday.plusDays(2))

        val plan = TargetEngine.compute(repo.state.value, monday)

        // Mon and Tue are the nights before a Wednesday expense, so Monday carries a share of it
        // and the night of the expense itself carries none.
        assertTrue(plan.week.first { it.date == monday }.dueCents > 0L)
        assertEquals(0L, plan.week.first { it.date == monday.plusDays(2) }.dueCents)
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
    }
}
