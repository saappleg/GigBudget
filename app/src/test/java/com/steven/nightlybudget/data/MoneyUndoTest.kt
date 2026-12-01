package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The one-step undo behind Mark paid, Payout landed, Reconcile and Save balances. It has to put the
 * whole document back — money, envelopes and pending — and it has to be gone the moment anything
 * else writes, so an Undo can never roll back a night that was logged after the mistake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoneyUndoTest {

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    @Test
    fun `saving balances can be put back`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        repo.setBalances(mapOf(Account.BANK to 5_000L))
        assertEquals(5_000L, repo.state.value.balance(Account.BANK))
        assertEquals("Balances saved", repo.moneyUndoLabel())

        assertEquals("Balances saved", repo.undoMoneyMove())
        assertEquals(10_000L, repo.state.value.balance(Account.BANK))
        assertNull(repo.moneyUndoLabel())
    }

    @Test
    fun `a reconciliation goes back to the balances before it`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.CASH to 2_000L, Account.BANK to 8_000L))
        repo.reconcile(mapOf(Account.CASH to 1_500L, Account.BANK to 9_000L))
        assertEquals(1_500L, repo.state.value.balance(Account.CASH))

        assertEquals("Reconciled to real balances", repo.undoMoneyMove())
        assertEquals(2_000L, repo.state.value.balance(Account.CASH))
        assertEquals(8_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a landed payout goes back to pending`() {
        val repo = repository()
        repo.setPendingEnabled(true)
        repo.logShift(
            Shift(
                id = "night",
                date = "2026-11-24",
                uberCents = 5_000L,
                gasAccount = Account.UBER,
                foodAccount = Account.BANK,
            ),
        )
        assertEquals(5_000L, repo.state.value.pendingTotal())
        repo.markPayoutLanded()
        assertEquals(0L, repo.state.value.pendingTotal())

        assertEquals("Payout landed", repo.undoMoneyMove())
        assertEquals(5_000L, repo.state.value.pendingTotal())
    }

    @Test
    fun `a payment goes back with its bill still open`() {
        val repo = repository()
        repo.addItem(BudgetItem(id = "phone", name = "Phone", amountCents = 1_000L))
        repo.setBalances(mapOf(Account.BANK to 5_000L))
        assertTrue(repo.markPaid("phone", mapOf(Account.BANK to 1_000L), LocalDate.of(2026, 11, 24)))
        assertEquals(4_000L, repo.state.value.balance(Account.BANK))
        assertTrue(repo.state.value.items.single().closed)

        assertEquals("Payment · Phone", repo.undoMoneyMove())
        assertEquals(5_000L, repo.state.value.balance(Account.BANK))
        assertFalse(repo.state.value.items.single().closed)
    }

    @Test
    fun `any other write drops the step`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 9_000L))
        repo.setAllowances(1_000L, 2_000L)
        assertNull(repo.moneyUndoLabel())
        assertNull(repo.undoMoneyMove())
        assertEquals(9_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a failed payment leaves nothing to undo`() {
        val repo = repository()
        repo.addItem(BudgetItem(id = "rent", name = "Rent", amountCents = 9_000L))
        repo.setBalances(mapOf(Account.BANK to 100L))
        assertFalse(repo.markPaid("rent", mapOf(Account.BANK to 9_000L), LocalDate.of(2026, 11, 24)))
        assertNull(repo.moneyUndoLabel())
    }
}
