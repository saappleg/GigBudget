package com.steven.nightlybudget.ui

import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.CashRide
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class CloseOutDraftTest {
    @Test
    fun `close out date follows the stopped timer across the cutoff`() {
        val startedAt = LocalDateTime.of(2026, 12, 14, 2, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val state = AppState(
            settings = Settings(nightCutoffHour = 4),
            lastShiftStartedAtMillis = startedAt,
        )

        assertEquals(LocalDate.of(2026, 12, 13), closeOutDate(state))
    }

    @Test
    fun `close out requires every enabled app but explicit zero is complete`() {
        val platforms = listOf(Account.UBER, Account.LYFT)

        assertFalse(earningsAreComplete(platforms, mapOf(Account.UBER to "10.00", Account.LYFT to "")))
        assertFalse(earningsAreComplete(platforms, mapOf(Account.UBER to "10.00", Account.LYFT to "ten")))
        assertTrue(earningsAreComplete(platforms, mapOf(Account.UBER to "10.00", Account.LYFT to "0")))
    }

    @Test
    fun `full form keeps cash rides from an existing quick close out`() {
        val existing = Shift(
            id = "night-id",
            date = "2026-12-13",
            cashRides = listOf(CashRide(id = "cash-ride", cashCents = 1_500L, uberCents = 1_000L)),
        )
        val updated = Shift(id = "new-id", date = existing.date, uberCents = 8_000L)

        val result = preserveShiftCashRides(updated, existing)

        assertEquals(existing.cashRides, result.cashRides)
        assertEquals(8_000L, result.uberCents)
    }

    @Test
    fun `close out skips a cost-only row when finding the existing shift`() {
        val cost = Shift(id = "cost", date = "2026-12-13")
        val worked = Shift(id = "worked", date = "2026-12-13", uberCents = 8_000L)

        assertEquals(worked, closeOutExistingShift(listOf(cost, worked), LocalDate.of(2026, 12, 13)))
    }
}
