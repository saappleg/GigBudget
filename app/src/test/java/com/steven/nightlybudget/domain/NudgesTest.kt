package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class NudgesTest {

    private val monday = LocalDate.of(2026, 3, 2)
    private val tuesday = monday.plusDays(1)

    private fun state(loggedMonday: Boolean = false, skippedMonday: Boolean = false) = AppState(
        shifts = if (!loggedMonday) emptyList() else listOf(
            Shift(id = "m", date = Dates.key(monday), uberCents = 9_000L),
        ),
        skipped = if (skippedMonday) setOf(Dates.key(monday)) else emptySet(),
        settings = Settings(
            drivingDays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
        ),
    )

    @Test
    fun `a scheduled night with nothing logged is offered back`() {
        assertEquals(monday, Nudges.missedNight(state(), tuesday))
    }

    @Test
    fun `a logged night is not asked about`() {
        assertNull(Nudges.missedNight(state(loggedMonday = true), tuesday))
    }

    @Test
    fun `a night the driver already skipped is not asked about`() {
        assertNull(Nudges.missedNight(state(skippedMonday = true), tuesday))
    }

    @Test
    fun `only the last few days are asked about`() {
        val mondaysOnly = AppState(settings = Settings(drivingDays = setOf(DayOfWeek.MONDAY)))
        assertNull(Nudges.missedNight(mondaysOnly, monday.plusDays(4)))
    }

    @Test
    fun `balances that were never checked ask for one`() {
        val nudge = Nudges.balanceCheck(state(), tuesday)
        assertNotNull(nudge)
        assertNull(nudge!!.daysSince)
    }

    @Test
    fun `a recent check is quiet until a payout is waiting`() {
        val fresh = state().let {
            it.copy(settings = it.settings.copy(lastReconciledMillis = System.currentTimeMillis()))
        }
        assertNull(Nudges.balanceCheck(fresh, tuesday))

        val withPending = fresh.copy(
            pending = mapOf(Account.UBER to 4_200L),
            settings = fresh.settings.copy(pendingEnabled = true),
        )
        val nudge = Nudges.balanceCheck(withPending, tuesday)
        assertNotNull(nudge)
        assertEquals(4_200L, nudge!!.pendingCents)
        // The next Monday after Tuesday the 3rd, which is the payout day in the default settings.
        assertEquals(LocalDate.of(2026, 3, 9), nudge.arrivesOn)
    }

    @Test
    fun `a pump receipt replaces a rough gas figure on the same day`() {
        val state = AppState(
            shifts = listOf(Shift(id = "s", date = Dates.key(monday), gasCents = 1_000L)),
            fillUps = listOf(
                FillUp(
                    id = "f",
                    date = Dates.key(monday),
                    gallonsThousandths = 10_000,
                    costCents = 3_780L,
                ),
            ),
        )
        assertEquals(3_780L, state.spentGasOn(Dates.key(monday)))
        assertEquals(3_780L, state.spentGasBetween(monday, monday.plusDays(6)))
        // A day with no receipt still counts the gas typed into the shift.
        val shiftOnly = AppState(shifts = listOf(Shift(id = "s", date = Dates.key(tuesday), gasCents = 1_000L)))
        assertEquals(1_000L, shiftOnly.spentGasOn(Dates.key(tuesday)))
    }
}
