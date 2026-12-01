package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelMpgTest {

    private fun fill(
        date: String,
        odometerTenths: Int,
        gallonsThousandths: Int,
        costCents: Long,
        fullTank: Boolean,
    ) = FillUp(
        id = "fill-$date",
        date = date,
        odometerTenths = odometerTenths,
        gallonsThousandths = gallonsThousandths,
        costCents = costCents,
        fullTank = fullTank,
    )

    @Test
    fun `two full tanks measure a real miles per gallon`() {
        // 300.0 miles on 10.000 gallons is 30 mpg, and $40 of fuel over 300 miles is 13c a mile.
        val summary = Fuel.summary(
            listOf(
                fill("2026-01-01", 10_000, 10_000, 4_000L, fullTank = true),
                fill("2026-01-10", 13_000, 10_000, 4_000L, fullTank = true),
            ),
        )

        assertTrue(summary.hasMpg)
        assertEquals(30f, summary.mpg, 0.05f)
        assertEquals(13L, summary.costPerMileCents)
    }

    @Test
    fun `one full tank is not a measurement`() {
        val summary = Fuel.summary(
            listOf(fill("2026-01-01", 10_000, 10_000, 4_000L, fullTank = true)),
        )
        assertFalse(summary.hasMpg)
        assertEquals(0f, summary.mpg, 0f)
    }

    @Test
    fun `a partial fill in between refuses the figure instead of guessing`() {
        val summary = Fuel.summary(
            listOf(
                fill("2026-01-01", 10_000, 10_000, 4_000L, fullTank = true),
                fill("2026-01-05", 11_500, 5_000, 2_000L, fullTank = false),
                fill("2026-01-10", 13_000, 10_000, 4_000L, fullTank = true),
            ),
        )
        assertFalse(summary.hasMpg)
    }

    @Test
    fun `fills without an odometer stay a spending log`() {
        val summary = Fuel.summary(
            listOf(
                fill("2026-01-01", 0, 10_000, 4_000L, fullTank = true),
                fill("2026-01-10", 0, 10_000, 4_000L, fullTank = true),
            ),
        )
        assertFalse(summary.hasMpg)
        assertEquals(8_000L, summary.spentCents)
    }
}
