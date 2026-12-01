package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clock behind the Weeks card: start hours at their real rate, and money by the hour. */
class HoursTest {

    private fun night(
        startHour: Int,
        minutes: Int,
        cents: Long,
        fares: List<FareEntry> = emptyList(),
    ) = Shift(
        id = "s-$startHour-$minutes-$cents",
        date = "2026-11-24",
        uberCents = cents,
        minutes = minutes,
        startMinute = startHour * 60,
        fares = fares,
    )

    @Test
    fun `nights group by their start hour and pay that hour's rate`() {
        val reading = Hours.read(
            listOf(
                night(18, 300, 10_000),
                night(18, 300, 12_000),
                night(22, 240, 8_000),
                night(22, 240, 6_000),
            ),
        )
        val six = reading.bands.first { it.hour == 18 }
        val ten = reading.bands.first { it.hour == 22 }
        assertEquals(2, six.nights)
        assertEquals(600, six.minutes)
        assertEquals(2_200L, six.perHourCents)
        assertEquals(1_750L, ten.perHourCents)
        assertEquals(18, reading.bestBand?.hour)
        assertEquals(22, reading.worstBand?.hour)
    }

    @Test
    fun `a night without a start time is left out of the bands`() {
        val reading = Hours.read(
            listOf(Shift(id = "a", date = "2026-11-24", uberCents = 5_000, minutes = 300)),
        )
        assertTrue(reading.bands.isEmpty())
        assertFalse(reading.hasBands)
    }

    @Test
    fun `a night without hours is left out too`() {
        val reading = Hours.read(
            listOf(Shift(id = "a", date = "2026-11-24", uberCents = 5_000, startMinute = 20 * 60)),
        )
        assertTrue(reading.bands.isEmpty())
    }

    @Test
    fun `timed fares land in the clock hour they were earned`() {
        val reading = Hours.read(
            listOf(
                Shift(
                    id = "a",
                    date = "2026-11-24",
                    uberCents = 9_000,
                    minutes = 300,
                    fares = listOf(
                        FareEntry("f1", 23 * 60 + 10, Account.UBER, 6_000),
                        FareEntry("f2", 23 * 60 + 50, Account.UBER, 3_000),
                    ),
                ),
            ),
        )
        assertEquals(23, reading.peakFareHour?.hour)
        assertEquals(9_000L, reading.peakFareHour?.cents)
        assertEquals(2, reading.timedFares)
        assertEquals(0, reading.untimedFares)
    }

    @Test
    fun `a fare without a time is counted as untimed rather than guessed at`() {
        val reading = Hours.read(
            listOf(
                Shift(
                    id = "a",
                    date = "2026-11-24",
                    uberCents = 2_000,
                    fares = listOf(FareEntry("f1", -1, Account.UBER, 2_000)),
                ),
            ),
        )
        assertEquals(1, reading.untimedFares)
        assertTrue(reading.fareHours.isEmpty())
    }

    @Test
    fun `the night is ordered evening first and the small hours last`() {
        val hours = listOf(23, 0, 17, 1, 18)
        assertEquals(listOf(17, 18, 23, 0, 1), hours.sortedBy { Hours.order(it) })
    }

    @Test
    fun `hour labels read the way a driver says them`() {
        assertEquals("9 PM", Hours.label(21))
        assertEquals("12 AM", Hours.label(0))
        assertEquals("10 PM – 1 AM", Hours.rangeLabel(22, 1))
    }
}
