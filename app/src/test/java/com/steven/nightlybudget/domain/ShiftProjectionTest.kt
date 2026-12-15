package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShiftProjectionTest {
    @Test
    fun `replacing a weekly shift updates balances and pending once`() {
        val old = Shift(
            id = "sun",
            date = "2026-12-13",
            uberCents = 20_000L,
            pendingEarnings = mapOf(Account.UBER to 20_000L),
        )
        val state = AppState(
            shifts = listOf(old),
            balances = mapOf(Account.UBER to 20_000L),
            pending = mapOf(Account.UBER to 20_000L),
            settings = Settings(payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY)),
        )
        val corrected = old.copy(uberCents = 30_000L)

        val once = ShiftProjection.log(state, corrected)
        val twice = ShiftProjection.log(once, corrected)

        assertEquals(30_000L, once.balance(Account.UBER))
        assertEquals(30_000L, once.pendingBalance(Account.UBER))
        assertEquals(once, twice)
    }

    @Test
    fun `a cost-only row is carried into close-out without charging it twice`() {
        val costs = Shift(
            id = "costs",
            date = "2026-12-13",
            foodCents = 1_500L,
            foodAccount = Account.BANK,
        )
        val state = AppState(
            shifts = listOf(costs),
            balances = mapOf(Account.BANK to 8_500L),
        )
        val incoming = Shift(id = "shift", date = "2026-12-13", uberCents = 10_000L)

        val result = ShiftProjection.log(state, incoming)

        assertEquals(10_000L, result.balance(Account.UBER))
        assertEquals(8_500L, result.balance(Account.BANK))
        assertEquals(1_500L, result.shifts.single().foodCents)
        assertFalse(result.shifts.single().costOnly)
    }
}
