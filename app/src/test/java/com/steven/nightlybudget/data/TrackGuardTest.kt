package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Feasibility
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.SetAside
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.TargetEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

/**
 * The three ways a budget used to read better than reality: a hold hidden on a paused bill, a trim
 * that happened with no line to explain it, and a spend larger than its account that simply
 * disappeared. Plus the two readings that let a week drift quietly: an undated bill that never
 * reached a night, and no figure for how many hours the rest of the week actually needs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackGuardTest {

    private fun repo() = BudgetRepository(RuntimeEnvironment.getApplication())

    private fun rent(id: String = "rent", name: String = "Rent", due: String = "2026-12-01") =
        BudgetItem(id, name, 45_000L, due, Recurrence.MONTHLY)

    @Test
    fun `pausing a bill gives its hold back and leaves the other bills alone`() {
        val repo = repo()
        repo.setSetAsideEnabled(true)
        repo.addItem(rent())
        repo.addItem(BudgetItem("phone", "Phone", 40_000L, "2026-12-20", Recurrence.MONTHLY))
        repo.setBalances(mapOf(Account.BANK to 50_000L))
        repo.reserve("rent", 20_000L)
        repo.reserve("phone", 25_000L)

        repo.setPaused("rent", true)

        val items = repo.state.value.items.associateBy { it.id }
        assertEquals(0L, items.getValue("rent").setAsideCents)
        assertEquals(25_000L, items.getValue("phone").setAsideCents)
        // The $200 is unassigned again, and the reserved total matches what is really held.
        assertEquals(25_000L, repo.state.value.unassigned())
        assertEquals(25_000L, repo.state.value.reservedForItems())
    }

    @Test
    fun `a paused bill holding money in an older document is released on load`() {
        val stale = AppState(
            items = listOf(rent().copy(paused = true, setAsideCents = 12_000L)),
            balances = mapOf(Account.BANK to 20_000L),
            settings = Settings(setAsideEnabled = true),
        )

        val fitted = SetAside.fit(stale)

        assertEquals(0L, fitted.items.single().setAsideCents)
    }

    @Test
    fun `taking money out of the accounts names the bill it came out of`() {
        val repo = repo()
        repo.setSetAsideEnabled(true)
        repo.addItem(rent())
        repo.setBalances(mapOf(Account.BANK to 20_000L))
        repo.reserve("rent", 20_000L)

        repo.setBalance(Account.BANK, 5_000L)

        val after = repo.state.value
        assertEquals(5_000L, after.items.single().setAsideCents)
        val line = after.activity.first { it.itemId == "rent" }
        assertEquals("rent", line.itemId)
        assertTrue(line.changes.isEmpty())
        assertTrue(line.description.contains("Rent"))
        assertTrue(line.description.contains("150.00"))
        // The trim is a change to the plan, so the one-step undo offers to put it back.
        assertEquals("Set-aside trimmed to the money on hand", repo.moneyUndoLabel())
    }

    @Test
    fun `spending more than an account holds leaves a real overdraft`() {
        val repo = repo()
        repo.setBalances(mapOf(Account.BANK to 2_000L))

        repo.logShift(
            Shift(
                id = "s",
                date = Dates.key(LocalDate.now()),
                uberCents = 1_000L,
                foodCents = 5_000L,
                foodAccount = Account.BANK,
            ),
        )

        assertEquals(-3_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `a held amount can be undone in one step`() {
        val repo = repo()
        repo.addItem(rent())
        repo.setBalances(mapOf(Account.BANK to 20_000L))
        repo.setSetAsideEnabled(true)

        repo.reserve("rent", 8_000L)
        assertEquals("Held $80.00 for Rent", repo.moneyUndoLabel())
        repo.undoMoneyMove()

        assertEquals(0L, repo.state.value.items.single().setAsideCents)
        assertEquals(20_000L, repo.state.value.unassigned())
    }

    @Test
    fun `an undated bill still reaches the nights`() {
        val state = AppState(
            items = listOf(BudgetItem("reg", "Registration", 7_000L, null, Recurrence.ONE_TIME)),
            settings = Settings(gasAllowanceCents = 0L, foodAllowanceCents = 0L),
        )

        val target = TargetEngine.compute(state, LocalDate.of(2026, 11, 23), LocalTime.NOON)

        val pressure = target.items.single { it.item.id == "reg" }
        assertEquals(7_000L, pressure.remainingCents)
        assertTrue(pressure.perNightCents > 0L)
        assertEquals(7_000L, target.week.sumOf { it.dueCents })
    }

    @Test
    fun `the week says how many hours are left to drive`() {
        val today = LocalDate.of(2026, 11, 23)
        val state = AppState(
            items = listOf(
                BudgetItem(
                    "rent",
                    "Rent",
                    30_000L,
                    Dates.key(today.plusDays(5)),
                    Recurrence.ONE_TIME,
                ),
            ),
            shifts = listOf(
                Shift(id = "a", date = Dates.key(today.minusDays(7)), uberCents = 15_000L, minutes = 300),
                Shift(id = "b", date = Dates.key(today.minusDays(8)), uberCents = 15_000L, minutes = 300),
                Shift(id = "c", date = Dates.key(today.minusDays(9)), uberCents = 15_000L, minutes = 300),
            ),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                shiftMinutes = 300,
            ),
        )

        val target = TargetEngine.compute(state, today, LocalTime.NOON)
        val reading = Feasibility.read(state, target, today)!!

        // $450 over 15 hours driven is $30 an hour.
        assertEquals(3_000L, reading.hourlyCents)
        assertEquals(30_000L, reading.needCents)
        assertEquals(600, reading.neededMinutes)
        assertEquals(reading.nightsLeft * 300, reading.plannedMinutes)
        assertFalse(reading.short)
    }

    @Test
    fun `the reading is silent without enough hours to price one`() {
        val today = LocalDate.of(2026, 11, 23)
        val state = AppState(
            items = listOf(BudgetItem("rent", "Rent", 30_000L, Dates.key(today.plusDays(5)))),
            settings = Settings(gasAllowanceCents = 0L, foodAllowanceCents = 0L),
        )

        val target = TargetEngine.compute(state, today, LocalTime.NOON)

        assertEquals(null, Feasibility.read(state, target, today))
    }
}
