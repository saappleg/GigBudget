package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one-tap amounts in the card's pad are read from fares already saved, so they have to be the
 * driver's own numbers, newest first, on the platform that was tapped — and nothing at all when the
 * app has never had a fare typed into it.
 */
class FarePicksTest {

    private fun state(vararg shifts: Shift): AppState = Blank.state().copy(shifts = shifts.toList())

    private fun shift(
        date: String,
        vararg fares: FareEntry,
        uberCents: Long = 0L,
    ) = Shift(id = date, date = date, uberCents = uberCents, fares = fares.toList())

    private fun fare(cents: Long, tip: Long = 0L, platform: Account = Account.UBER) = FareEntry(
        id = "$platform-$cents-$tip",
        platform = platform,
        cents = cents,
        tipCents = tip,
    )

    @Test
    fun `the last fares come first and never repeat`() {
        val picks = FarePicks.fares(
            state(
                shift("2026-03-01", fare(650L), fare(1_200L)),
                shift("2026-03-02", fare(1_200L), fare(875L)),
            ),
            Account.UBER,
        )

        assertEquals(listOf(875L, 1_200L, 650L), picks)
    }

    @Test
    fun `only the platform that was tapped is offered`() {
        val picks = FarePicks.fares(
            state(shift("2026-03-02", fare(650L), fare(900L, platform = Account.LYFT))),
            Account.LYFT,
        )

        assertEquals(listOf(900L), picks)
    }

    @Test
    fun `tips are read from the tips actually left`() {
        val picks = FarePicks.tips(
            state(
                shift("2026-03-02", fare(650L, tip = 200L), fare(900L), fare(1_200L, tip = 300L)),
            ),
            Account.UBER,
        )

        assertEquals(listOf(300L, 200L), picks)
    }

    @Test
    fun `a night logged from a screenshot offers no amounts`() {
        val picks = FarePicks.fares(
            state(shift("2026-03-02", uberCents = 24_000L)),
            Account.UBER,
        )

        assertTrue(picks.isEmpty())
    }

    @Test
    fun `three is enough to choose from`() {
        val picks = FarePicks.fares(
            state(shift("2026-03-02", fare(500L), fare(600L), fare(700L), fare(800L))),
            Account.UBER,
        )

        assertEquals(3, picks.size)
        assertEquals(listOf(800L, 700L, 600L), picks)
    }
}
