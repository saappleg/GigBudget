package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * A fare carries its date and clock time, a night carries the window it ran in, and the other costs
 * carry their labels. Each is detail behind the totals, never a second set of totals.
 */
class FareTimeTest {

    private val today = LocalDate.of(2026, 11, 24)

    @Test
    fun `a timed fare is added to the night and kept as detail`() {
        val shift = Shift(id = "a", date = "2026-11-24", uberCents = 5_000, minutes = 300)
        val fare = FareEntry("f", 23 * 60, Account.UBER, 1_500)
        val out = QuickLog.apply(
            shifts = listOf(shift),
            date = "2026-11-24",
            platform = Account.UBER,
            cents = 1_500,
            newId = "new",
            fare = fare,
        )
        assertEquals(6_500L, out.single().uberCents)
        assertEquals(1, out.single().fares.size)
        assertEquals(1_500L, out.single().fares.single().cents)
        assertEquals(23 * 60, out.single().fares.single().atMinute)
    }

    @Test
    fun `a fare on a night with no shift opens that night`() {
        val fare = FareEntry("f", 22 * 60 + 15, Account.LYFT, 2_500)
        val out = QuickLog.apply(
            shifts = emptyList(),
            date = "2026-11-24",
            platform = Account.LYFT,
            cents = 2_500,
            newId = "new",
            fare = fare,
        )
        assertEquals(1, out.size)
        assertEquals(2_500L, out.single().lyftCents)
        assertEquals(1, out.single().fares.size)
        assertEquals(22 * 60 + 15, out.single().fares.single().atMinute)
    }

    @Test
    fun `a window that crosses midnight reads as one night`() {
        val shift = Shift(
            id = "a",
            date = "2026-11-24",
            minutes = 245,
            startMinute = 22 * 60 + 40,
        )
        assertEquals("10:40 PM – 2:45 AM", shift.windowLabel)
        assertEquals(2 * 60 + 45, shift.endMinute)
    }

    @Test
    fun `a night with no start time has no window`() {
        val shift = Shift(id = "a", date = "2026-11-24", minutes = 300)
        assertEquals(null, shift.windowLabel)
        assertEquals(-1, shift.endMinute)
    }

    @Test
    fun `one figure of other costs still reads as a row`() {
        val shift = Shift(id = "a", date = "2026-11-24", otherCents = 1_200)
        assertEquals(listOf(NightCost("Tolls & parking", 1_200)), shift.otherDetail)
    }

    @Test
    fun `itemised costs replace the single figure and add up to it`() {
        val shift = Shift(
            id = "a",
            date = "2026-11-24",
            otherCents = 1_700,
            otherItems = listOf(NightCost("Toll", 1_200), NightCost("Parking", 500)),
        )
        assertEquals(2, shift.otherDetail.size)
        assertEquals(1_700L, shift.otherDetail.sumOf { it.cents })
    }

    @Test
    fun `an earnings screen with a time keeps it on the night`() {
        val scanned = ShiftScanner.parse("Tue, Nov 24  11:42 PM  \$84.20", today)
        assertEquals(1, scanned.size)
        assertEquals(23 * 60 + 42, scanned.single().atMinute)
        val shift = scanned.single().toShift("id")
        assertEquals(8_420L, shift.uberCents)
        assertEquals(1, shift.fares.size)
        assertEquals(23 * 60 + 42, shift.fares.single().atMinute)
    }

    @Test
    fun `a rounded time on a screenshot is still a time`() {
        val scanned = ShiftScanner.parse("Tue 9 PM \$120.00", today)
        assertEquals(1, scanned.size)
        assertEquals(21 * 60, scanned.single().atMinute)
    }

    @Test
    fun `amending a logged night keeps the time from the screenshot`() {
        val existing = Shift(id = "e", date = "2026-11-24", uberCents = 8_000)
        val scanned = ScannedShift(today, Account.UBER, 8_420, 23 * 60 + 42)
        val plan = EarningsImport.plan(listOf(existing), listOf(scanned))
        val amended = plan.amends.single()
        assertEquals(8_420L, amended.uberCents)
        assertEquals(1, amended.fares.size)
        assertEquals(23 * 60 + 42, amended.fares.single().atMinute)
    }

    @Test
    fun `re-importing the same screen does not count the hour twice`() {
        val existing = Shift(
            id = "e",
            date = "2026-11-24",
            uberCents = 8_420,
            fares = listOf(FareEntry("f", 23 * 60 + 42, Account.UBER, 8_420)),
        )
        val scanned = ScannedShift(today, Account.UBER, 8_420, 23 * 60 + 42)
        val plan = EarningsImport.plan(listOf(existing), listOf(scanned))
        val amended = plan.amends.single()
        assertEquals(1, amended.fares.size)
        assertEquals(8_420L, amended.fares.sumOf { it.cents })
    }

    @Test
    fun `the hours reading only counts fares that carry a time`() {
        val shift = Shift(
            id = "a",
            date = "2026-11-24",
            uberCents = 5_000,
            minutes = 240,
            fares = listOf(
                FareEntry("a", 20 * 60, Account.UBER, 3_000),
                FareEntry("b", -1, Account.UBER, 2_000),
            ),
        )
        val reading = Hours.read(listOf(shift))
        assertEquals(1, reading.timedFares)
        assertEquals(1, reading.untimedFares)
        assertTrue(reading.hasFares)
    }
}
