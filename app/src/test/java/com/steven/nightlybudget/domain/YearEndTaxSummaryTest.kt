package com.steven.nightlybudget.domain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class YearEndTaxSummaryTest {
    @Before
    fun useEnglish() {
        DomainText.setLocale(Locale.US)
    }

    @After
    fun restoreEnglish() {
        DomainText.setLocale(Locale.US)
    }

    private fun state() = AppState(
        settings = Settings(taxPercent = 20),
        shifts = listOf(
            Shift("q1", "2026-02-01", uberCents = 100_000L, uberTipsCents = 5_000L, milesTenths = 1_000),
            Shift("q4", "2026-11-20", lyftCents = 50_000L, milesTenths = 500),
            Shift("old", "2025-12-31", uberCents = 999_000L),
        ),
        fillUps = listOf(FillUp("f1", "2026-03-01", gallonsThousandths = 8_000, costCents = 4_000L)),
        carCosts = listOf(
            CarCost("c1", "2026-11-02", "Tyres", 20_000L, CarCostKind.TYRES),
            CarCost("c2", "2026-05-02", "Brakes", 30_000L, CarCostKind.REPAIR),
        ),
    )

    @Test
    fun `the year summary adds the four quarters and leaves other years out`() {
        val summary = YearEndTaxSummaryBuilder.build(state(), 2026)

        assertEquals(2026, summary.year)
        assertEquals(4, summary.quarters.size)
        assertEquals(2, summary.nights)
        assertEquals(155_000L, summary.grossCents)
        assertEquals(5_000L, summary.tipsCents)
        assertEquals(1_500, summary.milesTenths)
        assertEquals("150.0 mi", summary.milesLabel)
        assertEquals(4_000L, summary.gasCents)
        assertEquals(50_000L, summary.carCostsCents)
        assertEquals(
            listOf(
                CarKindTotal(CarCostKind.REPAIR, 30_000L),
                CarKindTotal(CarCostKind.TYRES, 20_000L),
            ),
            summary.carCostsByKind,
        )
        assertEquals(31_000L, summary.setAsideCents)
        assertEquals(105_000L, summary.platformGross[Account.UBER])
        assertEquals(50_000L, summary.platformGross[Account.LYFT])
        assertTrue(summary.hasData)
    }

    @Test
    fun `the text names the year, totals and quarter rows`() {
        val text = YearEndTaxSummaryBuilder.text(YearEndTaxSummaryBuilder.build(state(), 2026))

        assertTrue(text.contains("Gig Budget · year-end tax summary"))
        assertTrue(text.contains("Tax year 2026"))
        assertTrue(text.contains("Total earnings    $1,550.00"))
        assertTrue(text.contains("Business miles    150.0 mi"))
        assertTrue(text.lines().any { it.trim().startsWith("Repair") && it.endsWith("$300.00") })
        assertTrue(text.lines().any { it.trim().startsWith("Tyres") && it.endsWith("$200.00") })
        assertTrue(text.contains("Q1 2026"))
        assertTrue(text.contains("Q4 2026"))
        assertFalse(text.contains("2025"))
        assertTrue(text.contains("No mileage rate, deduction or tax bracket is worked out here."))
    }

    @Test
    fun `an empty year says so`() {
        val summary = YearEndTaxSummaryBuilder.build(AppState(), 2026)
        val text = YearEndTaxSummaryBuilder.text(summary)

        assertFalse(summary.hasData)
        assertTrue(text.contains("No nights, fill-ups or car costs are logged for 2026."))
        assertTrue(text.contains("It is not a tax return."))
    }
}
