package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** Each platform read on its own, with hours only where they can be attributed. */
class PlatformStatsTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun night(id: String, daysAgo: Long, uber: Long, lyft: Long, minutes: Int) = Shift(
        id = id,
        date = Dates.key(today.minusDays(daysAgo)),
        uberCents = uber,
        lyftCents = lyft,
        minutes = minutes,
    )

    private fun offer(id: String, platform: Account, accepted: Boolean) = Offer(
        id = id,
        date = Dates.key(today),
        platform = platform,
        payoutCents = 900L,
        milesTenths = 50,
        minutes = 15,
        accepted = accepted,
    )

    private val state = AppState(
        shifts = listOf(
            night("a", 0, uber = 6_000L, lyft = 0L, minutes = 60),
            night("b", 1, uber = 0L, lyft = 4_000L, minutes = 30),
            night("c", 2, uber = 2_000L, lyft = 2_000L, minutes = 60),
        ),
        offers = listOf(
            offer("1", Account.UBER, accepted = true),
            offer("2", Account.UBER, accepted = false),
            offer("3", Account.LYFT, accepted = true),
        ),
        settings = Settings(payoutDay = DayOfWeek.TUESDAY),
    )

    private val insights = Stats.compute(state, today)
    private val uber = insights.platforms.first { it.platform == Account.UBER }
    private val lyft = insights.platforms.first { it.platform == Account.LYFT }

    @Test
    fun `each platform's takings are its own`() {
        assertEquals(8_000L, uber.earnedCents)
        assertEquals(6_000L, lyft.earnedCents)
        assertEquals(14_000L, insights.uberCents + insights.lyftCents)
    }

    @Test
    fun `hours come only from nights that platform had to itself`() {
        assertEquals(60, uber.minutes)
        assertEquals(30, lyft.minutes)
        // The mixed night's hour belongs to neither rate.
        assertEquals(8_000L, uber.perHourCents)
        assertEquals(12_000L, lyft.perHourCents)
    }

    @Test
    fun `a per-night figure divides by nights that earned there`() {
        assertEquals(2, uber.nights)
        assertEquals(4_000L, uber.perNightCents)
        assertEquals(3_000L, lyft.perNightCents)
    }

    @Test
    fun `acceptance counts the offers logged in the window`() {
        assertEquals(2, uber.offers)
        assertEquals(50, uber.acceptancePercent)
        assertEquals(1, lyft.offers)
        assertEquals(100, lyft.acceptancePercent)
    }

    @Test
    fun `a platform with nothing logged has no rate and no acceptance`() {
        val empty = Stats.compute(state.copy(shifts = emptyList(), offers = emptyList()), today)
            .platforms.first { it.platform == Account.UBER }
        assertTrue(empty.isEmpty)
        assertFalse(empty.hasHours)
        assertEquals(0L, empty.perHourCents)
        assertNull(empty.acceptancePercent)
    }
}
