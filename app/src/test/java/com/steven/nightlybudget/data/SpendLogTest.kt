package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Everything spent has to be a row, not a balance typed by hand. A toll, a car wash or a phone
 * top-up written straight into a balance left the money unexplained, and with set-aside on it quietly
 * took the same amount out of a bill's envelope.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpendLogTest {

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    @Test
    fun `a spend comes out of the account it came from`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.UBER to 6_000L, Account.BANK to 10_000L))

        repo.logSpend("Toll", 1_500L, Account.UBER)

        val row = repo.state.value.shifts.single()
        assertEquals(1_500L, row.otherCents)
        assertEquals(Account.UBER, row.otherItems.single().account)
        assertEquals("Toll", row.otherItems.single().label)
        assertEquals(4_500L, repo.state.value.balance(Account.UBER))
        assertEquals(10_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a spend on a night already logged keeps its takings and hours`() {
        val repo = repository()
        repo.quickLog(Account.UBER, 8_000L)
        val before = repo.state.value.shifts.single()

        repo.logSpend("Parking", 900L, Account.UBER)

        val after = repo.state.value.shifts.single()
        assertEquals(before.id, after.id)
        assertEquals(8_000L, after.uberCents)
        assertEquals(0L, after.foodCents)
        assertEquals(900L, after.otherCents)
        assertEquals(7_100L, repo.state.value.balance(Account.UBER))
    }

    @Test
    fun `a spend with no night logged is a cost alone`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.CASH to 2_000L))

        repo.logSpend("Car wash", 1_200L, Account.CASH)

        val row = repo.state.value.shifts.single()
        assertTrue(row.costOnly)
        assertEquals(0L, row.earningsCents)
        assertEquals(800L, repo.state.value.balance(Account.CASH))
    }

    @Test
    fun `every spend on one night adds up in its own row`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 5_000L))

        repo.logSpend("Toll", 300L, Account.BANK)
        repo.logSpend("Parking", 200L, Account.BANK)

        val row = repo.state.value.shifts.single()
        assertEquals(500L, row.otherCents)
        assertEquals(listOf("Toll", "Parking"), row.otherItems.map { it.label })
        assertEquals(4_500L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `deleting a spend puts the money back`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 5_000L))
        repo.logSpend("Wash", 1_200L, Account.BANK)

        repo.deleteShift(repo.state.value.shifts.single().id)

        assertEquals(5_000L, repo.state.value.balance(Account.BANK))
        assertTrue(repo.state.value.shifts.isEmpty())
    }

    @Test
    fun `the account a spend came from survives a save`() {
        val context = RuntimeEnvironment.getApplication()
        val repo = BudgetRepository(context)
        repo.setBalances(mapOf(Account.CASH to 4_000L))
        repo.logSpend("Toll", 700L, Account.CASH)

        val reloaded = BudgetStore.load(context)

        assertEquals(Account.CASH, reloaded.shifts.single().otherItems.single().account)
        assertEquals(3_300L, reloaded.balance(Account.CASH))
    }
}
