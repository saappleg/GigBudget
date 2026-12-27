package com.steven.nightlybudget.data

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.BudgetItem
import com.steven.nightlybudget.domain.Recurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The money held for a bill is a label on money that is already in the accounts, so it has to be
 * adjustable both ways: held for a bill that is coming, given back when the week changes, and moved
 * to another bill without any account balance moving at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HeldMoneyTest {

    private fun bill(id: String, name: String, cents: Long, due: String) =
        BudgetItem(id, name, cents, due, Recurrence.MONTHLY)

    private fun repo(): BudgetRepository = BudgetRepository(RuntimeEnvironment.getApplication()).apply {
        setSetAsideEnabled(true)
        addItem(bill("rent", "Rent", 45_000L, "2026-12-01"))
        addItem(bill("phone", "Phone", 40_000L, "2026-12-20"))
        setBalances(mapOf(Account.BANK to 50_000L))
    }

    private fun BudgetRepository.held(id: String) = state.value.items.first { it.id == id }.setAsideCents

    @Test
    fun `part of a hold can be given back`() {
        val repo = repo()
        repo.reserve("rent", 20_000L)
        assertEquals(20_000L, repo.held("rent"))
        assertEquals(30_000L, repo.state.value.unassigned())

        repo.releaseReservation("rent", 12_000L)

        assertEquals(8_000L, repo.held("rent"))
        assertEquals(42_000L, repo.state.value.unassigned())
        // The accounts never move: only the label does.
        assertEquals(50_000L, repo.state.value.balance(Account.BANK))
    }

    @Test
    fun `releasing more than is held leaves nothing and never a negative`() {
        val repo = repo()
        repo.reserve("rent", 10_000L)

        repo.releaseReservation("rent", 99_000L)

        assertEquals(0L, repo.held("rent"))
        assertEquals(50_000L, repo.state.value.unassigned())
    }

    @Test
    fun `the whole hold goes back when no amount is named`() {
        val repo = repo()
        repo.reserve("rent", 10_000L)

        repo.releaseReservation("rent")

        assertEquals(0L, repo.held("rent"))
    }

    @Test
    fun `the other bills keep their money`() {
        val repo = repo()
        repo.reserve("rent", 20_000L)
        repo.reserve("phone", 25_000L)

        repo.releaseReservation("rent", 20_000L)

        assertEquals(0L, repo.held("rent"))
        assertEquals(25_000L, repo.held("phone"))
        assertEquals(25_000L, repo.state.value.reservedForItems())
    }

    @Test
    fun `money released from one bill can be held for another`() {
        val repo = repo()
        repo.reserve("rent", 20_000L)

        repo.releaseReservation("rent", 20_000L)
        repo.reserve("phone", 20_000L)

        assertEquals(20_000L, repo.held("phone"))
        assertEquals(0L, repo.held("rent"))
        assertEquals(30_000L, repo.state.value.unassigned())
    }

    @Test
    fun `a bill can be topped up again after a release`() {
        val repo = repo()
        repo.reserve("rent", 10_000L)
        repo.releaseReservation("rent", 4_000L)

        repo.reserve("rent", 2_000L)

        assertEquals(8_000L, repo.held("rent"))
    }

    @Test
    fun `a paused bill cannot be held for, because its envelope stops counting`() {
        val repo = repo()
        repo.setPaused("rent", true)

        repo.reserve("rent", 10_000L)

        // A paused hold is not reserved, so the money would have read as unassigned and could be
        // held again for another bill. Refusing the hold is what keeps the two from overlapping.
        assertEquals(0L, repo.held("rent"))
        assertEquals(50_000L, repo.state.value.unassigned())
    }

    @Test
    fun `skipping the last payment gives its hold back instead of hiding it`() {
        val repo = BudgetRepository(RuntimeEnvironment.getApplication()).apply {
            setSetAsideEnabled(true)
            addItem(
                BudgetItem(
                    id = "rent",
                    name = "Rent",
                    amountCents = 45_000L,
                    dueDate = "2026-12-01",
                    recurrence = Recurrence.MONTHLY,
                    repeatCount = 1,
                ),
            )
            setBalances(mapOf(Account.BANK to 50_000L))
        }
        repo.reserve("rent", 20_000L)

        repo.skipOccurrence("rent")

        val settled = repo.state.value.items.first { it.id == "rent" }
        assertTrue(settled.closed)
        // Closed without a payment: the settled list says skipped, not paid.
        assertTrue(settled.closedBySkip)
        assertEquals(0L, settled.setAsideCents)
        // The bank still holds the money, and it counts as unassigned again rather than vanishing.
        assertEquals(50_000L, repo.state.value.balance(Account.BANK))
        assertEquals(50_000L, repo.state.value.unassigned())
    }

    @Test
    fun `a bill already fully held cannot be held beyond what is unassigned`() {
        val repo = repo()
        repo.reserve("rent", 45_000L)

        // Only $5.00 is unassigned, so holding more is clamped to that even though the bill is paid
        // off in full later.
        repo.reserve("phone", 40_000L)

        assertEquals(5_000L, repo.held("phone"))
    }
}
