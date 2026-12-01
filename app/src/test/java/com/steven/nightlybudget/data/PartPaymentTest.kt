package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Horizon
import com.steven.nightlybudget.domain.Projection
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.TargetEngine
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
import java.time.LocalTime

/**
 * A bill paid in parts. Rent handed over as $200 on the 1st and $250 on the 3rd is one bill part
 * paid, not two bills: what is left is what the night, the month ahead and the cash flow must read,
 * and the bill only moves on once the whole amount has gone out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartPaymentTest {

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    private val today = LocalDate.of(2026, 11, 24)
    private val rent = BudgetItem(
        id = "rent",
        name = "Rent",
        amountCents = 45_000L,
        dueDate = "2026-11-30",
        recurrence = Recurrence.MONTHLY,
    )

    @Test
    fun `a part payment leaves the rest owed on the same bill`() {
        val repo = repository()
        repo.addItem(rent)
        repo.setBalances(mapOf(Account.BANK to 50_000L))

        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))

        val item = repo.state.value.items.single()
        assertFalse(item.closed)
        assertEquals(20_000L, item.paidTowardCents)
        assertEquals(25_000L, item.amountDueCents)
        assertEquals(45_000L, item.currentAmountCents)
        assertEquals("2026-11-30", item.dueDate)
        // The bill has not been paid, so its next cycle must not be pushed forward.
        assertNull(item.lastPaidDate)
        assertEquals(30_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `two parts finish the payment and move the repeat on`() {
        val repo = repository()
        repo.addItem(rent)
        repo.setBalances(mapOf(Account.BANK to 50_000L))

        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))
        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 25_000L), today))

        val item = repo.state.value.items.single()
        assertEquals(0L, item.paidTowardCents)
        // Nov 30 is the last day of its month, so the next monthly date stays on the month end.
        assertEquals("2026-12-31", item.dueDate)
        assertEquals(1, item.repeatPaid)
        assertEquals("2026-11-24", item.lastPaidDate)
        assertEquals(5_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `the last part settles a one time bill`() {
        val repo = repository()
        repo.addItem(rent.copy(recurrence = Recurrence.ONE_TIME))
        repo.setBalances(mapOf(Account.BANK to 50_000L))

        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))
        assertFalse(repo.state.value.items.single().closed)

        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 25_000L), today))
        assertTrue(repo.state.value.items.single().closed)
    }

    @Test
    fun `paying more than is owed is refused, and so is money an account does not hold`() {
        val repo = repository()
        repo.addItem(rent)
        repo.setBalances(mapOf(Account.BANK to 50_000L))
        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))

        // $25,000 is the rest of the rent: $25,001 would invent money that was never handed over.
        assertFalse(repo.markPaid("rent", mapOf(Account.BANK to 25_001L), today))
        assertEquals(20_000L, repo.state.value.items.single().paidTowardCents)
        assertEquals(30_000L, repo.state.value.balance(Account.BANK))

        repo.setBalances(mapOf(Account.BANK to 100L))
        assertFalse(repo.markPaid("rent", mapOf(Account.BANK to 5_000L), today))
        assertEquals(100L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a part paid bill cannot be skipped past the money already handed over`() {
        val repo = repository()
        repo.addItem(rent)
        repo.setBalances(mapOf(Account.BANK to 50_000L))
        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))

        repo.skipOccurrence("rent")

        val item = repo.state.value.items.single()
        assertEquals("2026-11-30", item.dueDate)
        assertEquals(20_000L, item.paidTowardCents)
        assertEquals(0, item.repeatPaid)
    }

    @Test
    fun `a part payment can be put back`() {
        val repo = repository()
        repo.addItem(rent)
        repo.setBalances(mapOf(Account.BANK to 50_000L))

        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))
        assertEquals("Payment · Rent", repo.moneyUndoLabel())

        assertEquals("Payment · Rent", repo.undoMoneyMove())
        assertEquals(50_000L, repo.state.value.balance(Account.BANK))
        assertEquals(0L, repo.state.value.items.single().paidTowardCents)
    }

    @Test
    fun `a part payment gives back the reservation it spends`() {
        val repo = repository()
        repo.setSetAsideEnabled(true)
        repo.addItem(rent)
        repo.setBalances(mapOf(Account.BANK to 50_000L))
        repo.reserve("rent", 45_000L)
        assertEquals(45_000L, repo.state.value.items.single().setAsideCents)

        assertTrue(repo.markPaid("rent", mapOf(Account.BANK to 20_000L), today))

        val item = repo.state.value.items.single()
        // The reserved money for the part that was paid left with it; the rest is still reserved.
        assertEquals(25_000L, item.setAsideCents)
        assertEquals(20_000L, item.paidTowardCents)
        assertTrue(item.funded)
        assertEquals(30_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `the night spreads only what is left of a part paid bill`() {
        val state = AppState(
            items = listOf(rent.copy(paidTowardCents = 20_000L)),
            settings = Settings(),
        )
        val result = TargetEngine.compute(state, today, LocalTime.of(12, 0))

        val pressure = result.items.single { it.item.id == "rent" }
        assertEquals(25_000L, pressure.remainingCents)
        assertEquals(25_000L, pressure.item.amountDueCents)
    }

    @Test
    fun `the month ahead and the cash flow expect only what is left`() {
        val state = AppState(
            items = listOf(rent.copy(paidTowardCents = 20_000L)),
            balances = mapOf(Account.BANK to 30_000L),
        )
        val horizon = Horizon.read(state, today)
        assertEquals(25_000L, horizon.rows.single().cents)

        val projection = Projection.read(state, horizon, today)
        assertEquals(25_000L, projection.days.single().billsCents)
        assertEquals(5_000L, projection.days.single().balanceCents)
    }

    @Test
    fun `what was paid toward a bill survives a save and reload`() {
        val state = AppState(items = listOf(rent.copy(paidTowardCents = 20_000L)))
        val reloaded = BudgetStore.decode(BudgetStore.encode(state))
        assertEquals(20_000L, reloaded.items.single().paidTowardCents)

        // An older document has no such key: a bill reads as nothing paid rather than refusing to load.
        assertEquals(0L, BudgetStore.decode(BudgetStore.encode(AppState(items = listOf(rent))))
            .items.single().paidTowardCents)
    }
}
