package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** The Weeks list filter: the window follows the payout week, not Monday. */
class NightsTest {

    private val today = LocalDate.of(2026, 11, 24) // a Tuesday
    private val payoutDay = DayOfWeek.TUESDAY

    private fun night(date: LocalDate, uber: Long = 0L, lyft: Long = 0L, tips: Long = 0L) = Shift(
        id = Dates.key(date),
        date = Dates.key(date),
        uberCents = uber,
        lyftCents = lyft,
        uberTipsCents = tips,
    )

    private val thisWeek = night(today, uber = 5_000L)
    private val lastWeek = night(today.minusDays(8), lyft = 4_000L)
    private val older = night(today.minusDays(40), uber = 3_000L)

    private fun filter(range: NightRange, platform: NightPlatform = NightPlatform.ANY) =
        Nights.filter(listOf(thisWeek, lastWeek, older), range, platform, today, payoutDay)

    @Test
    fun `all time keeps every night newest first`() {
        assertEquals(listOf(thisWeek, lastWeek, older), filter(NightRange.ALL))
    }

    @Test
    fun `this week stops at the pay week boundary`() {
        assertEquals(listOf(thisWeek), filter(NightRange.WEEK))
    }

    @Test
    fun `thirty nights drops the oldest night`() {
        assertEquals(listOf(thisWeek, lastWeek), filter(NightRange.MONTH))
    }

    @Test
    fun `a platform filter keeps only nights that earned there`() {
        // The 40-day-old night also earned on Uber; the filter is about the platform, not the date.
        assertEquals(listOf(thisWeek, older), filter(NightRange.ALL, NightPlatform.UBER))
        assertEquals(listOf(lastWeek), filter(NightRange.ALL, NightPlatform.LYFT))
    }

    @Test
    fun `a tip on a platform counts as earning there`() {
        val tipped = night(today.minusDays(1), tips = 300L)
        val listed = Nights.filter(
            listOf(tipped),
            NightRange.ALL,
            NightPlatform.UBER,
            today,
            payoutDay,
        )
        assertEquals(1, listed.size)
    }

    @Test
    fun `the label counts nights and names the platform only`() {
        assertEquals("1 night", Nights.label(NightPlatform.ANY, 1))
        assertEquals("3 nights · Lyft", Nights.label(NightPlatform.LYFT, 3))
    }
}
