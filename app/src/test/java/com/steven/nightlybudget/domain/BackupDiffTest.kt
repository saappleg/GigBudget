package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A backup is a decision, and the diff is what makes it one. */
class BackupDiffTest {

    private fun bill(id: String) = BudgetItem(id = id, name = id, amountCents = 1_000L)

    private fun night(date: String) = Shift(id = date, date = date, uberCents = 5_000L)

    private val current = AppState(
        items = listOf(bill("rent"), bill("phone")),
        shifts = listOf(night("2026-11-01"), night("2026-11-02")),
        balances = mapOf(Account.BANK to 10_000L),
    )

    @Test
    fun `a file with one new bill and one fewer night is described exactly`() {
        val incoming = AppState(
            items = listOf(bill("phone"), bill("insurance")),
            shifts = listOf(night("2026-11-02"), night("2026-11-03")),
            balances = mapOf(Account.BANK to 14_000L),
        )

        val diff = BackupDiff.between(current, incoming)

        assertEquals(1, diff.billsAdded)
        assertEquals(1, diff.billsRemoved)
        assertEquals(1, diff.nightsAdded)
        assertEquals(1, diff.nightsRemoved)
        assertEquals(2, diff.billsAfter)
        assertEquals(2, diff.nightsAfter)
        assertEquals(4_000L, diff.balanceDeltaCents)
        assertTrue(diff.losesAnything)
        assertTrue(diff.changesAnything)
    }

    @Test
    fun `the same document is no change at all`() {
        val diff = BackupDiff.between(current, current.copy())

        assertFalse(diff.changesAnything)
        assertFalse(diff.losesAnything)
        assertEquals(0L, diff.balanceDeltaCents)
    }

    @Test
    fun `a file that only adds says nothing was lost`() {
        val incoming = current.copy(
            items = current.items + bill("insurance"),
            balances = mapOf(Account.BANK to 25_000L),
        )

        val diff = BackupDiff.between(current, incoming)

        assertFalse(diff.losesAnything)
        assertEquals(1, diff.billsAdded)
        assertEquals(15_000L, diff.balanceDeltaCents)
    }
}
