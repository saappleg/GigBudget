package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Recurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Set aside first is a rule about what the night is asked to earn, not a rule about what the driver
 * is allowed to have already paid. On the day the money leaves, a bill has to be recordable even
 * when its envelope only covers part of it — otherwise the app refuses a payment that really
 * happened, and its balances drift away from the bank by exactly that amount.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DueDayPaymentTest {

    private fun repo() = BudgetRepository(RuntimeEnvironment.getApplication())

    private fun rent(due: String) =
        BudgetItem("rent", "Rent", 45_000L, due, Recurrence.MONTHLY)

    @Test
    fun `a bill due today can be part paid from an envelope that does not cover it`() {
        val repo = repo()
        repo.setSetAsideEnabled(true)
        repo.addItem(rent("2026-11-24"))
        repo.setBalances(mapOf(Account.BANK to 20_000L))
        repo.reserve("rent", 10_000L)

        val paid = repo.markPaid("rent", mapOf(Account.BANK to 10_000L), LocalDate.of(2026, 11, 24))

        assertTrue(paid)
        val item = repo.state.value.items.single()
        assertEquals(10_000L, item.paidTowardCents)
        assertEquals(0L, item.setAsideCents)
        assertEquals(35_000L, item.amountDueCents)
        assertEquals(10_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a bill still ahead still has to be set aside first`() {
        val repo = repo()
        repo.setSetAsideEnabled(true)
        repo.addItem(rent("2026-12-20"))
        repo.setBalances(mapOf(Account.BANK to 20_000L))
        repo.reserve("rent", 10_000L)

        val paid = repo.markPaid("rent", mapOf(Account.BANK to 10_000L), LocalDate.of(2026, 11, 24))

        assertFalse(paid)
        assertEquals(20_000L, repo.state.value.balance(Account.BANK))
        assertEquals(10_000L, repo.state.value.items.single().setAsideCents)
    }
}
