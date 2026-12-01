package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Compare
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Food used to need the shift dialog, and that dialog replaces the night it is opened for. These hold
 * the path that does not: the cost lands on the night that is already there, its earnings survive,
 * and a night with nothing logged keeps a cost-only row that no night count reads as work.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FoodLogTest {

    private fun repository() = BudgetRepository(RuntimeEnvironment.getApplication())

    private val night: LocalDate = LocalDate.of(2026, 3, 2)
    private val key = Dates.key(night)

    private fun loggedNight(earnings: Long = 25_000L, minutes: Int = 300) = Shift(
        id = "night",
        date = key,
        uberCents = earnings,
        minutes = minutes,
    )

    @Test
    fun `food lands on the night already logged and leaves its earnings alone`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L))
        repo.logShift(loggedNight())

        repo.logFood(1_250L, Account.BANK, night)

        val row = repo.state.value.shifts.single()
        assertEquals(25_000L, row.uberCents)
        assertEquals(300, row.minutes)
        assertEquals(1_250L, row.foodCents)
        // $100 banked, $25 of it earned on the night, plus $125 of food: $8.75 is left.
        assertEquals(8_750L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `two meals on one night add up instead of replacing each other`() {
        val repo = repository()
        repo.logShift(loggedNight())

        repo.logFood(800L, Account.BANK, night)
        repo.logFood(450L, Account.BANK, night)

        val row = repo.state.value.shifts.single()
        assertEquals(1_250L, row.foodCents)
        assertEquals(25_000L, row.uberCents)
    }

    @Test
    fun `food with no night logged is a cost, not a night worked`() {
        val repo = repository()
        repo.logFood(900L, Account.BANK, night)
        val state = repo.state.value

        val row = state.shifts.single()
        assertEquals(900L, row.foodCents)
        assertEquals(0L, row.earningsCents)
        assertTrue(row.costOnly)

        // Nothing worked in the week, and the week still counts the cost.
        assertEquals(0, Stats.compute(state, night).weeks.sumOf { it.nights })
        assertEquals(0, Compare.weeks(state, night).current.nights)
        assertEquals(900L, Stats.compute(state, night).foodCents)
        assertEquals(900L, Compare.weeks(state, night).current.foodCents)
    }

    @Test
    fun `the money leaves the account it was paid from`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.CASH to 5_000L, Account.BANK to 10_000L))

        repo.logFood(1_200L, Account.CASH, night)

        assertEquals(3_800L, repo.state.value.balance(Account.CASH))
        assertEquals(10_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `logging the night afterwards keeps the food already recorded`() {
        val repo = repository()
        repo.logFood(900L, Account.BANK, night)

        repo.logShift(Shift(id = "later", date = key, uberCents = 12_000L))

        val row = repo.state.value.shifts.single()
        assertEquals(12_000L, row.uberCents)
        assertEquals(900L, row.foodCents)
    }

    @Test
    fun `a second meal from another account comes out of that account`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L, Account.CASH to 5_000L))

        repo.logFood(800L, Account.BANK, night)
        repo.logFood(450L, Account.CASH, night)

        val state = repo.state.value
        assertEquals(1_250L, state.shifts.single().foodCents)
        assertEquals(9_200L, state.balance(Account.BANK))
        assertEquals(4_550L, state.balance(Account.CASH))
        // The week's food and the money that left the accounts are the same figure.
        assertEquals(1_250L, 15_000L - state.totalBalance())
    }

    @Test
    fun `the accounts a night's meals came from survive a reload`() {
        val repo = repository()
        repo.setBalances(mapOf(Account.BANK to 10_000L, Account.CASH to 5_000L))
        repo.logFood(800L, Account.BANK, night)
        repo.logFood(450L, Account.CASH, night)

        val reloaded = BudgetStore.decode(BudgetStore.encode(repo.state.value))

        assertEquals(repo.state.value.balances, reloaded.balances)
        assertEquals(1_250L, reloaded.shifts.single().foodCents)
        assertEquals(
            listOf(Account.BANK to 800L, Account.CASH to 450L),
            reloaded.shifts.single().foodCharges,
        )
    }

    @Test
    fun `a night that brings its own food is not given the food twice`() {
        val repo = repository()
        repo.logFood(900L, Account.BANK, night)

        repo.logShift(Shift(id = "later", date = key, uberCents = 12_000L, foodCents = 500L))

        assertEquals(500L, repo.state.value.shifts.single().foodCents)
    }
}
