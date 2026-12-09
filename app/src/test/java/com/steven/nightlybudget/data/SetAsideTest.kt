package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Recurrence
import com.steven.nightlybudget.domain.SetAside
import com.steven.nightlybudget.domain.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Money that leaves an account has to leave the envelopes too. A reservation for money that is gone
 * reads as a bill already covered, which makes the nightly number short by exactly the amount that
 * disappeared — and the shortfall shows up at the end of the week as a bill that cannot be paid.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SetAsideTest {

    private fun rent(setAsideCents: Long = 0L, dueDate: String? = "2026-11-30") = BudgetItem(
        id = "rent",
        name = "Rent",
        amountCents = 45_000L,
        dueDate = dueDate,
        recurrence = Recurrence.MONTHLY,
        setAsideCents = setAsideCents,
    )

    private fun phone(setAsideCents: Long = 0L) = BudgetItem(
        id = "phone",
        name = "Phone",
        amountCents = 40_000L,
        dueDate = "2027-01-15",
        recurrence = Recurrence.MONTHLY,
        setAsideCents = setAsideCents,
    )

    private fun state(
        bank: Long,
        items: List<BudgetItem>,
        pending: Map<Account, Long> = emptyMap(),
        backupBalanceOwed: Map<Account, Long> = emptyMap(),
        setAsideEnabled: Boolean = true,
        pendingEnabled: Boolean = false,
    ) = AppState(
        balances = mapOf(Account.BANK to bank),
        items = items,
        settings = Settings(setAsideEnabled = setAsideEnabled, pendingEnabled = pendingEnabled),
        pending = pending,
        backupBalanceOwed = backupBalanceOwed,
    )

    @Test
    fun `a hold left on a settled bill is released by the next fit`() {
        // A bill skipped past its last payment used to close with its envelope still on it. A closed
        // bill is not counted as reserved, so that money read as unassigned and could be held a
        // second time while never leaving the bank — the same hole pausing a bill had.
        val settled = rent(setAsideCents = 20_000L).copy(closed = true)

        val fitted = SetAside.fit(state(bank = 50_000L, items = listOf(settled)))

        assertEquals(0L, fitted.items.single().setAsideCents)
        assertEquals(50_000L, fitted.unassigned())
    }

    @Test
    fun `money taken out of an account comes out of what was set aside`() {
        val repo = BudgetRepository(RuntimeEnvironment.getApplication())
        repo.addItem(rent())
        repo.setSetAsideEnabled(true)
        repo.setBalances(mapOf(Account.BANK to 15_000L))
        repo.reserve("rent", 10_000L)
        assertEquals(10_000L, repo.state.value.items.single().setAsideCents)

        // $80 leaves the account, and the balance is typed down to what is really there.
        repo.setBalance(Account.BANK, 8_000L)

        val after = repo.state.value
        assertEquals(8_000L, after.items.single().setAsideCents)
        assertEquals(0L, after.unassigned())
        // The $20 no longer reserved is owed again, so the week still asks for it.
        assertEquals(37_000L, after.remainingFor(after.items.single()))
    }

    @Test
    fun `the bill due furthest out gives way first`() {
        val fitted = SetAside.fit(
            state(bank = 70_000L, items = listOf(rent(60_000L), phone(40_000L))),
        )

        // $100 was claimed against $70 in the bank, so $30 comes off the bill that is months away.
        assertEquals(60_000L, fitted.items.first { it.id == "rent" }.setAsideCents)
        assertEquals(10_000L, fitted.items.first { it.id == "phone" }.setAsideCents)
        assertEquals(70_000L, fitted.reservedForItems())
    }

    @Test
    fun `a bill with no money behind it is owed again`() {
        val fitted = SetAside.fit(state(bank = 0L, items = listOf(rent(45_000L))))

        assertEquals(0L, fitted.items.single().setAsideCents)
        assertEquals(45_000L, fitted.remainingFor(fitted.items.single()))
    }

    @Test
    fun `money that has not landed cannot back an envelope`() {
        val fitted = SetAside.fit(
            state(
                bank = 20_000L,
                items = listOf(rent(10_000L)),
                pending = mapOf(Account.UBER to 15_000L),
                pendingEnabled = true,
            ),
        )

        // Only $50 of the $200 is really available; the rest is still on its way from Uber.
        assertEquals(5_000L, fitted.items.single().setAsideCents)
    }

    @Test
    fun `borrowed backup funds cannot back an envelope`() {
        val fitted = SetAside.fit(
            state(
                bank = 10_000L,
                items = listOf(rent(setAsideCents = 8_000L)),
                backupBalanceOwed = mapOf(Account.UBER to 4_000L),
            ),
        )

        assertEquals(6_000L, fitted.items.single().setAsideCents)
        assertEquals(0L, fitted.unassigned())
    }

    @Test
    fun `set-aside switched off is left alone`() {
        val untouched = state(bank = 0L, items = listOf(rent(45_000L)), setAsideEnabled = false)

        assertEquals(untouched, SetAside.fit(untouched))
    }
}
