package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reconciliation is the check that keeps the app's balances honest. */
class ReconcileTest {

    private val state = AppState(
        balances = mapOf(
            Account.CASH to 5_000L,
            Account.BANK to 20_000L,
            Account.UBER to 10_000L,
            Account.LYFT to 0L,
        ),
    )

    @Test
    fun anAccountThatChangedIsReportedWithItsDifference() {
        val drift = Reconcile.drift(state, mapOf(Account.UBER to 12_500L))
        val uber = drift.first { it.account == Account.UBER }
        assertEquals(2_500L, uber.deltaCents)
        assertTrue(uber.moved)
        assertFalse(drift.first { it.account == Account.BANK }.moved)
    }

    @Test
    fun theNetDifferenceAddsUpAcrossAccounts() {
        val actual = mapOf(
            Account.CASH to 5_500L,
            Account.BANK to 19_000L,
        )
        assertEquals(500L - 1_000L, Reconcile.totalDelta(state, actual))
    }

    @Test
    fun aMissingAccountFallsBackToWhatTheAppAlreadyHas() {
        val drift = Reconcile.drift(state, mapOf(Account.CASH to 6_000L))
        assertEquals(state.balance(Account.BANK), drift.first { it.account == Account.BANK }.actualCents)
        assertFalse(Reconcile.needsAttention(state, mapOf(Account.CASH to 5_000L)))
    }
}
