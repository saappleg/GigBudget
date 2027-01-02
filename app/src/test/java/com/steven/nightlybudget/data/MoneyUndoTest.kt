package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.FillUp
import com.steven.nightlybudget.domain.Payout
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun `saved and reconciled balances are marked as edits not money brought in`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        assertTrue(repo.state.value.activity.first().adjustment)
        repo.reconcile(mapOf(Account.BANK to 9_000L))
        assertTrue(repo.state.value.activity.first().adjustment)
        repo.logSpend("Coffee", 500L, Account.BANK)
        assertFalse(repo.state.value.activity.first().adjustment)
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
    fun `instant and weekly payout timing stay separate and a partial payout is recorded`() {
        val repo = repository()
        repo.setPayoutTiming(Account.LYFT, PayoutTiming.WEEKLY)
        repo.logShift(
            Shift(
                id = "mixed-night",
                date = "2026-11-24",
                uberCents = 5_000L,
                lyftCents = 3_000L,
            ),
        )

        val earned = repo.state.value
        assertEquals(PayoutTiming.INSTANT, earned.payoutTiming(Account.UBER))
        assertEquals(PayoutTiming.WEEKLY, earned.payoutTiming(Account.LYFT))
        assertEquals(3_000L, earned.pendingTotal())
        assertEquals(5_000L, earned.unassigned())

        repo.markPayoutLanded(Account.LYFT, 1_000L)
        val partial = repo.state.value
        assertEquals(2_000L, partial.pendingBalance(Account.LYFT))
        assertEquals(2_000L, partial.pendingTotal())
        assertEquals(1_000L, partial.payouts.single().cents)
        assertEquals(Account.LYFT, partial.payouts.single().platform)

        // Switching the app to Instant cannot release an amount the driver has not confirmed.
        repo.setPayoutTiming(Account.LYFT, PayoutTiming.INSTANT)
        assertEquals(PayoutTiming.WEEKLY, repo.state.value.payoutTiming(Account.LYFT))
        repo.markPayoutLanded(Account.LYFT, 2_000L)
        repo.setPayoutTiming(Account.LYFT, PayoutTiming.INSTANT)
        assertEquals(PayoutTiming.INSTANT, repo.state.value.payoutTiming(Account.LYFT))
        assertEquals(0L, repo.state.value.pendingTotal())

        val withOtherPlatformPayout = repo.state.value.copy(
            payouts = repo.state.value.payouts + Payout(
                id = "doordash-payout",
                date = "2026-11-25",
                platform = Account.DOORDASH,
                cents = 4_500L,
            ),
        )
        val restored = BudgetStore.decode(BudgetStore.encode(withOtherPlatformPayout))
        assertEquals(PayoutTiming.INSTANT, restored.payoutTiming(Account.LYFT))
        assertEquals(3, restored.payouts.size)
        assertEquals(Account.DOORDASH, restored.payouts.first { it.id == "doordash-payout" }.platform)
    }

    @Test
    fun `changing to weekly does not let edits or deletion of old instant shifts consume new pending`() {
        val repo = repository()
        repo.logShift(Shift(id = "instant-night", date = "2026-11-20", uberCents = 5_000L))
        repo.setPayoutTiming(Account.UBER, PayoutTiming.WEEKLY)
        repo.logShift(Shift(id = "weekly-night", date = "2026-11-24", uberCents = 10_000L))

        repo.updateShift(Shift(id = "instant-night", date = "2026-11-20", uberCents = 6_000L))
        assertEquals(11_000L, repo.state.value.pendingBalance(Account.UBER))
        repo.updateShift(Shift(id = "instant-night", date = "2026-11-20", uberCents = 5_000L))
        assertEquals(10_000L, repo.state.value.pendingBalance(Account.UBER))

        repo.deleteShift("instant-night")
        assertEquals(10_000L, repo.state.value.pendingBalance(Account.UBER))
        repo.markPayoutLanded(Account.UBER, 4_000L)
        assertEquals(6_000L, repo.state.value.pendingBalance(Account.UBER))
        assertEquals(6_000L, repo.state.value.shifts.single().pendingEarnings?.get(Account.UBER))
    }

    @Test
    fun `legacy pending total is attached to the newest shifts when payout markers are migrated`() {
        val repo = repository()
        repo.setPayoutTiming(Account.UBER, PayoutTiming.WEEKLY)
        repo.logShift(Shift(id = "paid", date = "2026-11-20", uberCents = 5_000L))
        repo.logShift(Shift(id = "waiting", date = "2026-11-24", uberCents = 10_000L))
        repo.markPayoutLanded(Account.UBER, 5_000L)

        val legacy = BudgetStore.encode(repo.state.value)
        legacy.getJSONObject("settings").apply {
            put("pendingEnabled", true)
            remove("payoutTimings")
        }
        val shifts = legacy.getJSONArray("shifts")
        for (index in 0 until shifts.length()) {
            shifts.getJSONObject(index).remove("pendingEarnings")
        }

        val loaded = BudgetStore.decode(legacy)
        assertEquals(10_000L, loaded.pendingBalance(Account.UBER))
        assertEquals(0L, loaded.shifts.first { it.id == "paid" }.pendingEarnings?.get(Account.UBER) ?: 0L)
        assertEquals(10_000L, loaded.shifts.first { it.id == "waiting" }.pendingEarnings?.get(Account.UBER))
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
    fun `a logged spend goes back with its place on the night`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        repo.logSpend("Toll", 500L, Account.BANK, LocalDate.of(2026, 11, 24))
        assertEquals(9_500L, repo.state.value.balance(Account.BANK))
        assertEquals("Spend · Toll · $5.00", repo.moneyUndoLabel())

        assertEquals("Spend · Toll · $5.00", repo.undoMoneyMove())
        assertEquals(10_000L, repo.state.value.balance(Account.BANK))
        assertTrue(repo.state.value.shifts.isEmpty())
    }

    @Test
    fun `a fill-up goes back out of the pump log and the account`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        repo.logFillUp(
            FillUp(
                id = "f1",
                date = "2026-11-24",
                gallonsThousandths = 10_000,
                costCents = 4_000L,
                account = Account.BANK,
            ),
        )
        assertEquals(6_000L, repo.state.value.balance(Account.BANK))
        assertEquals(1, repo.state.value.fillUps.size)
        assertEquals("Fill-up · $40.00", repo.moneyUndoLabel())

        assertEquals("Fill-up · $40.00", repo.undoMoneyMove())
        assertEquals(10_000L, repo.state.value.balance(Account.BANK))
        assertTrue(repo.state.value.fillUps.isEmpty())
    }

    @Test
    fun `a snackbar undo does not reverse a later money move`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        val spend = repo.logSpend("Toll", 500L, Account.BANK, LocalDate.of(2026, 11, 24))
        val fillUp = repo.logFillUp(
            FillUp(
                id = "f1",
                date = "2026-11-24",
                gallonsThousandths = 10_000,
                costCents = 4_000L,
                account = Account.BANK,
            ),
        )
        assertNotNull(spend)
        assertNotNull(fillUp)

        // The spend's snackbar Undo must not put back the fill-up instead.
        assertNull(repo.undoMoneyMove(spend))
        assertEquals(5_500L, repo.state.value.balance(Account.BANK))
        assertEquals(1, repo.state.value.fillUps.size)

        // The fill-up's own Undo still works.
        assertEquals(fillUp, repo.undoMoneyMove(fillUp))
        assertEquals(9_500L, repo.state.value.balance(Account.BANK))
        assertEquals(1, repo.state.value.shifts.size)
        assertTrue(repo.state.value.fillUps.isEmpty())
    }

    @Test
    fun `identical moves have different undo tokens`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 2_000L))
        repo.logSpend("Toll", 500L, Account.BANK)
        val first = repo.moneyUndoToken()
        repo.logSpend("Toll", 500L, Account.BANK)
        val second = repo.moneyUndoToken()
        assertNotNull(first)
        assertNotNull(second)
        assertTrue(first != second)
        assertNull(repo.undoMoneyMove(first))
        assertEquals(1_000L, repo.state.value.balance(Account.BANK))
        assertNotNull(repo.undoMoneyMove(second))
        assertEquals(1_500L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `pending payouts cannot fund recorded costs`() {
        val repo = repository()
        repo.replaceAll(repo.state.value.copy(
            settings = repo.state.value.settings.copy(payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY)),
            balances = mapOf(Account.UBER to 10_000L),
            pending = mapOf(Account.UBER to 8_000L),
        ))
        val before = repo.state.value
        assertNull(repo.logSpend("Toll", 2_001L, Account.UBER))
        repo.logFood(2_001L, Account.UBER)
        assertNull(repo.logFillUp(com.steven.nightlybudget.domain.FillUp(
            id = "fuel", date = "2027-01-04", gallonsThousandths = 1_000, costCents = 2_001L, account = Account.UBER,
        )))
        assertEquals(before, repo.state.value)
        assertNotNull(repo.logSpend("Toll", 2_000L, Account.UBER))
        assertEquals(8_000L, repo.state.value.balance(Account.UBER))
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
