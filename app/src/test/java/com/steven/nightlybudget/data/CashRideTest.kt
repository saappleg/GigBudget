package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A cash ride is money in a pocket. Uber takes its cut out of the next payout, so logging the cash
 * alone is enough for the balances to balance: the passenger was charged $12.95, handed over $13.00,
 * and the $5.88 Uber is owed never touches the app's Uber balance — it shows up when that payout is
 * reconciled, because the payout is smaller by exactly that much.
 *
 * Uber's own side can still be recorded when the driver wants the hole shown now: $7.07 credited
 * means a $5.88 cut and a 5¢ tip, and the tip is not commissionable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CashRideTest {

    private fun repo() = BudgetRepository(RuntimeEnvironment.getApplication()).apply {
        setBalances(Account.entries.associateWith { 0L })
    }

    private fun BudgetRepository.tonight() = state.value.shifts.single()

    @Test
    fun `logging the cash alone leaves Uber untouched`() {
        val repo = repo()

        repo.logCashRide(cashCents = 1_300L)

        assertEquals(1_300L, repo.state.value.balance(Account.CASH))
        assertEquals(0L, repo.state.value.balance(Account.UBER))
        val night = repo.tonight()
        assertEquals(1_300L, night.earningsCents)
        assertEquals(1_300L, night.cashCollectedCents)
        assertEquals(0L, night.cashRideFeeCents)
        assertTrue(night.cashRides.single().cashOnly)
    }

    @Test
    fun `the whole hand counts as earned when Uber's side is left out`() {
        val repo = repo()

        // Uber's $5.88 comes off the next payout, which is smaller by exactly that when reconciled;
        // the app's Uber balance is not touched in the meantime.
        repo.logCashRide(cashCents = 1_300L)
        repo.logCashRide(cashCents = 800L)

        assertEquals(2_100L, repo.state.value.balance(Account.CASH))
        assertEquals(2_100L, repo.tonight().earningsCents)
        assertEquals(2_100L, repo.state.value.totalBalance())
    }

    @Test
    fun `Uber's side can still be recorded when it is wanted`() {
        val repo = repo()

        repo.logCashRide(cashCents = 1_300L, fareCents = 1_295L, uberCents = 707L)

        assertEquals(1_300L, repo.state.value.balance(Account.CASH))
        assertEquals(-588L, repo.state.value.balance(Account.UBER))
        val night = repo.tonight()
        assertEquals(712L, night.earningsCents)
        assertEquals(588L, night.cashRideFeeCents)
        assertEquals(5L, night.cashRideTipCents)
        assertFalse(night.cashRides.single().cashOnly)
    }

    @Test
    fun `the tip is not part of the cut`() {
        val ride = repo().apply {
            logCashRide(cashCents = 1_300L, fareCents = 1_295L, uberCents = 707L)
        }.tonight().cashRides.single()

        // $12.95 - $7.07, not $13.00 - $7.07: the five cents was a tip, not a fare Uber can take.
        assertEquals(588L, ride.feeCents)
        assertEquals(5L, ride.tipCents)
        assertEquals(1_295L, ride.passengerFareCents)
    }

    @Test
    fun `a card trip brings a recorded cut back up`() {
        val repo = repo()
        repo.logCashRide(cashCents = 1_300L, fareCents = 1_295L, uberCents = 707L)

        repo.quickLog(Account.UBER, cents = 600L)

        assertEquals(12L, repo.state.value.balance(Account.UBER))
    }

    @Test
    fun `both readings survive a save and a load`() {
        val repo = repo()
        repo.logCashRide(cashCents = 1_300L)
        repo.logCashRide(cashCents = 1_300L, fareCents = 1_295L, uberCents = 707L)

        val reloaded = BudgetStore.decode(BudgetStore.encode(repo.state.value))

        val rides = reloaded.shifts.single().cashRides
        assertEquals(2, rides.size)
        assertTrue(rides.first().cashOnly)
        assertEquals(588L, rides.last().feeCents)
    }

    @Test
    fun `deleting the night puts the balances back`() {
        val repo = repo()
        repo.logCashRide(cashCents = 1_300L, fareCents = 1_295L, uberCents = 707L)

        repo.deleteShift(repo.tonight().id)

        assertEquals(0L, repo.state.value.balance(Account.CASH))
        assertEquals(0L, repo.state.value.balance(Account.UBER))
        assertTrue(repo.state.value.shifts.isEmpty())
    }
}
