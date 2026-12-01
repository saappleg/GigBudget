package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FuelTest {

    private fun fill(
        id: String = "f",
        date: String = "2026-03-02",
        odometer: Int = 1_482_300,
        gallons: Int = 10_500,
        cost: Long = 3_780L,
    ) = FillUp(id, date, odometer, gallons, cost)

    @Test
    fun `the log totals gasoline and money without reading mileage`() {
        val fills = listOf(
            fill("a", date = "2026-02-24", gallons = 12_000, cost = 3_600L),
            fill("b", date = "2026-03-02", gallons = 10_000, cost = 3_200L),
            fill("c", date = "2026-03-09", gallons = 10_000, cost = 3_300L),
        )

        val summary = Fuel.summary(fills)

        assertEquals(3, summary.fills)
        assertEquals(32_000L, summary.gallonsThousandths) // 32.000 gallons
        assertEquals(10_100L, summary.spentCents)
        assertEquals(315L, summary.pricePerGallonCents) // $3.15 a gallon
        assertFalse(summary.hasGallons.not())
    }

    @Test
    fun `a single fill-up is a complete log entry`() {
        val summary = Fuel.summary(listOf(fill("a")))

        assertEquals(1, summary.fills)
        assertEquals(10_500L, summary.gallonsThousandths)
        assertEquals(3_780L, summary.spentCents)
        assertEquals(360L, summary.pricePerGallonCents) // $3.60 a gallon
    }

    @Test
    fun `fill-ups without gallons still count as money but not as volume`() {
        val summary = Fuel.summary(listOf(fill("a", gallons = 0, cost = 2_000L), fill("b")))

        assertEquals(2, summary.fills)
        assertEquals(10_500L, summary.gallonsThousandths)
        assertEquals(5_780L, summary.spentCents)
        assertEquals(360L, summary.pricePerGallonCents) // only the measured fill sets the rate
    }

    @Test
    fun `only pump receipts inside the range count`() {
        val fills = listOf(
            fill("old", date = "2026-02-20", cost = 3_000L),
            fill("in", date = "2026-03-02", cost = 4_000L),
        )
        val start = LocalDate.of(2026, 3, 2)

        assertEquals(4_000L, Fuel.spentBetween(fills, start, start.plusDays(6)))
        assertEquals(0L, Fuel.spentBetween(fills, start.minusDays(30), start.minusDays(20)))
    }

    @Test
    fun `gallons keep three decimals exactly as the pump printed them`() {
        assertEquals(8_312, Fuel.parseGallons("8.312"))
        assertEquals(8_310, Fuel.parseGallons("8.31"))
        assertEquals(10_550, Fuel.parseGallons("10.55"))
        assertEquals(12_000, Fuel.parseGallons("12"))
        assertEquals(12_000, Fuel.parseGallons("12.0"))
        assertEquals(123_456, Fuel.parseGallons("123.456"))
        assertEquals(8_312, Fuel.parseGallons(" 8.312 "))
        assertNull(Fuel.parseGallons("8.3124"))
        assertNull(Fuel.parseGallons("abc"))
        assertNull(Fuel.parseGallons(""))
    }

    @Test
    fun `gallons print without trailing zeros but keep every real digit`() {
        assertEquals("8.312", Fuel.gallonsText(8_312))
        assertEquals("8.31", Fuel.gallonsText(8_310))
        assertEquals("8.005", Fuel.gallonsText(8_005))
        assertEquals("12", Fuel.gallonsText(12_000))
        assertEquals("0", Fuel.gallonsText(0))
    }

    @Test
    fun `a fill-up reads back at its own price per gallon`() {
        // 8.312 gallons for $30.00 is $3.609 a gallon, which the receipt itself proves.
        assertEquals(360L, fill(gallons = 8_312, cost = 3_000L).pricePerGallonCents)
    }

    @Test
    fun `pump readings stay in integers`() {
        assertEquals(1_482_305, Fuel.parseOdometer("148230.5"))
        assertEquals(1_482_300, Fuel.parseOdometer("148,230"))
        assertNull(Fuel.parseOdometer(""))
        assertNull(Fuel.parseOdometer("148230.55"))

        assertEquals("8.312", Fuel.gallonsText(8_312))
        assertEquals("148230.5", Fuel.odometerText(1_482_305))
    }

    @Test
    fun `a fill-up is gas money for its own night`() {
        val state = AppState(
            shifts = listOf(Shift(id = "s", date = "2026-03-02", gasCents = 500L)),
            fillUps = listOf(fill("p", date = "2026-03-02", cost = 4_500L)),
        )

        // A receipt and a gas figure on the same night describe the same money, so the receipt wins
        // and the day is not spent twice. Without a receipt the shift figure still counts.
        assertEquals(4_500L, state.spentGasOn("2026-03-02"))
        assertEquals(0L, state.spentGasOn("2026-03-03"))
        assertEquals(500L, AppState(shifts = state.shifts).spentGasOn("2026-03-02"))
    }
}
