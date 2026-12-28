package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.MAX_INSTANT_PAYOUT_FEE_CENTS
import com.steven.nightlybudget.domain.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * An instant payout fee is real money the driver never receives. Moving money from an instant
 * app to the bank with the fee takes the whole amount out of the app, credits the bank with
 * amount minus fee, and counts the fee as a cost so net and spending tell the truth.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InstantPayoutFeeTest {

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    @Test
    fun `an instant cash-out fee comes off the balance and counts as a cost`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 10_000L, Account.BANK to 1_000L))
        repo.setPayoutTiming(Account.UBER, com.steven.nightlybudget.domain.PayoutTiming.INSTANT)

        assertTrue(repo.transfer(Account.UBER, Account.BANK, 10_000L, 150L))

        val state = repo.state.value
        assertEquals(0L, state.balance(Account.UBER))
        assertEquals(10_850L, state.balance(Account.BANK))
        // Total money drops by the fee: the app did not keep money the driver never received.
        assertEquals(10_850L, state.totalBalance())
        val row = state.shifts.single()
        assertEquals(150L, row.otherCents)
        assertEquals("Uber instant payout fee", row.otherItems.single().label)
        assertEquals(Account.UBER, row.otherItems.single().account)
    }

    @Test
    fun `the fee lands on the night already logged instead of a second row`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 10_000L, Account.BANK to 0L))
        repo.quickLog(Account.UBER, 10_000L)

        assertTrue(repo.transfer(Account.UBER, Account.BANK, 10_000L, 200L))

        val row = repo.state.value.shifts.single()
        assertEquals(10_000L, row.earningsCents)
        assertEquals(200L, row.otherCents)
        assertEquals(9_800L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a transfer without a fee adds no cost`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 5_000L, Account.BANK to 0L))

        assertTrue(repo.transfer(Account.UBER, Account.BANK, 5_000L))

        assertEquals(5_000L, repo.state.value.balance(Account.BANK))
        assertTrue(repo.state.value.shifts.isEmpty())
    }

    @Test
    fun `a fee that is not less than the amount is refused`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 10_000L, Account.BANK to 0L))

        assertFalse(repo.transfer(Account.UBER, Account.BANK, 500L, 500L))
        assertFalse(repo.transfer(Account.UBER, Account.BANK, 500L, 600L))
        assertFalse(repo.transfer(Account.UBER, Account.BANK, 500L, -1L))
        assertEquals(10_000L, repo.state.value.balance(Account.UBER))
        assertTrue(repo.state.value.shifts.isEmpty())
    }

    @Test
    fun `undo puts the fee cost and both balances back in one step`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 10_000L, Account.BANK to 1_000L))

        assertTrue(repo.transfer(Account.UBER, Account.BANK, 10_000L, 150L))
        val label = repo.moneyUndoLabel()
        assertNotNull(label)
        repo.undoMoneyMove(label)

        val state = repo.state.value
        assertEquals(10_000L, state.balance(Account.UBER))
        assertEquals(1_000L, state.balance(Account.BANK))
        assertTrue(state.shifts.isEmpty())
    }

    @Test
    fun `the saved fee is clamped kept per app and cleared with zero`() {
        val repo = repository()

        repo.setInstantPayoutFee(Account.UBER, 175L)
        repo.setInstantPayoutFee(Account.LYFT, 999_999L)
        repo.setInstantPayoutFee(Account.BANK, 50L)

        assertEquals(175L, repo.state.value.instantPayoutFee(Account.UBER))
        assertEquals(MAX_INSTANT_PAYOUT_FEE_CENTS, repo.state.value.instantPayoutFee(Account.LYFT))
        assertEquals(0L, repo.state.value.instantPayoutFee(Account.BANK))

        repo.setInstantPayoutFee(Account.UBER, 0L)
        assertEquals(0L, repo.state.value.instantPayoutFee(Account.UBER))
        assertEquals(MAX_INSTANT_PAYOUT_FEE_CENTS, repo.state.value.instantPayoutFee(Account.LYFT))
    }

    @Test
    fun `saved instant fees survive a save and load`() {
        val original = AppState(
            settings = Settings(
                instantPayoutFeeCents = mapOf(
                    Account.UBER to 150L,
                    Account.LYFT to 0L,
                    Account.BANK to 200L,
                ),
            ),
        )

        val restored = BudgetStore.decode(BudgetStore.encode(original))

        assertEquals(mapOf(Account.UBER to 150L), restored.settings.instantPayoutFeeCents)

        // An older document has no fee key and reads as no fee set.
        val old = BudgetStore.decode(BudgetStore.encode(AppState()))
        assertTrue(old.settings.instantPayoutFeeCents.isEmpty())
        assertEquals(0L, old.instantPayoutFee(Account.UBER))
    }
}
