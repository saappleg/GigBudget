package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fares typed into the notification: parse what a driver types, then add it to tonight. */
class QuickLogTest {

    @Test
    fun plainAndFormattedAmountsBecomeExactCents() {
        assertEquals(600L, QuickLog.parseCents("6"))
        assertEquals(650L, QuickLog.parseCents("6.5"))
        assertEquals(650L, QuickLog.parseCents("$6.50"))
        assertEquals(650L, QuickLog.parseCents("6,50"))
        assertEquals(800L, QuickLog.parseCents(" 8 "))
    }

    @Test
    fun junkAndImplausibleAmountsAreRejected() {
        assertNull(QuickLog.parseCents(null))
        assertNull(QuickLog.parseCents(""))
        assertNull(QuickLog.parseCents("abc"))
        assertNull(QuickLog.parseCents("0"))
        assertNull(QuickLog.parseCents("-6"))
        assertNull(QuickLog.parseCents("2000"))
    }

    @Test
    fun faresAccumulateOnOneShiftInsteadOfCreatingSeveral() {
        val first = QuickLog.apply(emptyList(), "2026-11-21", Account.UBER, 600L, "s1")
        assertEquals(1, first.size)
        assertEquals(600L, first.single().uberCents)

        val second = QuickLog.apply(first, "2026-11-21", Account.UBER, 800L, "s2")
        assertEquals(1, second.size)
        assertEquals(1_400L, second.single().uberCents)
        assertEquals(1_400L, second.single().earningsCents)
    }

    @Test
    fun uberAndLyftStayIndependentOnTheSameNight() {
        var shifts = QuickLog.apply(emptyList(), "2026-11-21", Account.UBER, 600L, "s1")
        shifts = QuickLog.apply(shifts, "2026-11-21", Account.LYFT, 500L, "s2")
        shifts = QuickLog.apply(shifts, "2026-11-21", Account.LYFT, 250L, "s3")

        val tonight = shifts.single()
        assertEquals(600L, tonight.uberCents)
        assertEquals(750L, tonight.lyftCents)
        assertEquals(1_350L, tonight.earningsCents)
    }

    @Test
    fun aNewDayStartsANewShift() {
        val tonight = QuickLog.apply(emptyList(), "2026-11-21", Account.UBER, 600L, "s1")
        val tomorrow = QuickLog.apply(tonight, "2026-11-22", Account.UBER, 900L, "s2")
        assertEquals(2, tomorrow.size)
        assertEquals(1_500L, tomorrow.sumOf { it.earningsCents })
    }

    @Test
    fun aFareAndATipCanBeTypedAsOneEntry() {
        assertEquals(QuickLog.Entry(600L, 200L), QuickLog.entry("6+2"))
        assertEquals(QuickLog.Entry(850L, 0L), QuickLog.entry("$8.50"))
        assertEquals(QuickLog.Entry(0L, 300L), QuickLog.entry("+3"))
        assertNull(QuickLog.entry("+"))
        assertNull(QuickLog.entry("abc+2"))
        assertNull(QuickLog.entry("6+"))
    }

    @Test
    fun tipsAccumulateSeparatelyFromFares() {
        var shifts = QuickLog.apply(emptyList(), "2026-11-21", Account.UBER, 600L, "s1", 200L)
        shifts = QuickLog.apply(shifts, "2026-11-21", Account.UBER, 800L, "s2")
        shifts = QuickLog.apply(shifts, "2026-11-21", Account.LYFT, 0L, "s3", 150L)

        // One night is one shift, so a Lyft tip lands on the same row as the Uber fares.
        val tonight = shifts.single()
        assertEquals(1_400L, tonight.uberCents)
        assertEquals(200L, tonight.uberTipsCents)
        assertEquals(0L, tonight.lyftCents)
        assertEquals(150L, tonight.lyftTipsCents)
        assertEquals(1_750L, tonight.earningsCents)
        assertEquals(350L, tonight.tipsCents)
    }

    @Test
    fun cashIsNotAnEarningPlatform() {
        val shifts = QuickLog.apply(emptyList(), "2026-11-21", Account.CASH, 600L, "s1")
        assertEquals(0, shifts.size)
    }
}
