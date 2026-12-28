package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CostPerMileTest {

    private val today = LocalDate.of(2026, 12, 27)

    private fun day(daysAgo: Long): String = Dates.key(today.minusDays(daysAgo))

    private fun state(
        carYearlyCents: Long = 0L,
        carYearlyMilesTenths: Int = 0,
        carCosts: List<CarCost> = emptyList(),
        shifts: List<Shift> = emptyList(),
        fillUps: List<FillUp> = emptyList(),
    ) = AppState(
        carCosts = carCosts,
        shifts = shifts,
        fillUps = fillUps,
        settings = Settings(
            carYearlyCents = carYearlyCents,
            carYearlyMilesTenths = carYearlyMilesTenths,
        ),
    )

    private fun cost(daysAgo: Long, cents: Long, kind: CarCostKind = CarCostKind.REPAIR, id: String = "c$daysAgo") =
        CarCost(id = id, date = day(daysAgo), label = kind.label, cents = cents, kind = kind)

    private fun night(daysAgo: Long, milesTenths: Int, odometerTenths: Int = 0) = Shift(
        id = "s$daysAgo",
        date = day(daysAgo),
        uberCents = 5_000L,
        milesTenths = milesTenths,
        odometerTenths = odometerTenths,
    )

    private fun fill(daysAgo: Long, odometerTenths: Int, costCents: Long = 4_000L, gallons: Int = 1_000) = FillUp(
        id = "f$daysAgo",
        date = day(daysAgo),
        odometerTenths = odometerTenths,
        gallonsThousandths = gallons,
        costCents = costCents,
        fullTank = true,
    )

    @Test
    fun `the settings wear plan alone is an estimate with no measured window`() {
        // $2,400 of yearly upkeep over 30,000 miles is 8c a mile.
        val reading = CostPerMile.read(
            state(carYearlyCents = 240_000L, carYearlyMilesTenths = 300_000),
            today,
        )
        assertTrue(reading.hasEstimate)
        assertFalse(reading.hasMeasured)
        assertTrue(reading.hasReading)
        assertEquals(8L, reading.estimatePerMileCents)
        assertEquals(0L, reading.measuredPerMileCents)
        assertEquals("$0.08/mi", reading.estimateLabel)
        assertEquals("No reading", reading.measuredLabel)
        assertNull(reading.start)
        assertEquals(0, reading.days)
        assertFalse(reading.smallSample)
        assertEquals(MileageSource.NONE, reading.milesSource)
        assertNull(reading.sampleLabel)
    }

    @Test
    fun `with neither a plan nor a ledger there is no reading`() {
        val reading = CostPerMile.read(state(), today)
        assertFalse(reading.hasReading)
        assertFalse(reading.hasEstimate)
        assertFalse(reading.hasMeasured)
    }

    @Test
    fun `logged costs over logged night miles give a rate and flag a small sample`() {
        // $600 in repairs over 500 miles is $1.20 a mile, across 27 days.
        val reading = CostPerMile.read(
            state(
                carCosts = listOf(cost(26, 60_000L)),
                shifts = listOf(night(22, 2_500), night(17, 2_500)),
            ),
            today,
        )
        assertTrue(reading.hasMeasured)
        assertEquals(120L, reading.measuredPerMileCents)
        assertEquals(60_000L, reading.totalCostCents)
        assertEquals(1, reading.costRows)
        assertEquals(5_000, reading.milesTenths)
        assertEquals("500.0 mi", reading.milesLabel)
        assertEquals(27, reading.days)
        assertEquals(today.minusDays(26), reading.start)
        assertEquals(MileageSource.LOGGED_NIGHTS, reading.milesSource)
        assertEquals("500.0 mi over 27 days (logged night miles)", reading.sampleLabel)
        assertTrue(reading.smallSample)
        assertFalse(reading.hasEstimate)
        assertFalse(reading.aboveEstimate)
        assertNull(reading.differencePerMileCents)
    }

    @Test
    fun `a large enough sample is not flagged and reads above the plan`() {
        // $1,000 in repairs over 2,000 miles is 50c a mile, against a planned 8c.
        val reading = CostPerMile.read(
            state(
                carYearlyCents = 240_000L,
                carYearlyMilesTenths = 300_000,
                carCosts = listOf(cost(89, 100_000L)),
                shifts = listOf(night(70, 10_000), night(20, 10_000)),
            ),
            today,
        )
        assertTrue(reading.hasEstimate)
        assertTrue(reading.hasMeasured)
        assertEquals(50L, reading.measuredPerMileCents)
        assertEquals(8L, reading.estimatePerMileCents)
        assertTrue(reading.aboveEstimate)
        assertFalse(reading.belowEstimate)
        assertEquals(42L, reading.differencePerMileCents)
        assertFalse(reading.smallSample)
        assertEquals(90, reading.days)
        assertEquals("2,000.0 mi over 90 days (logged night miles)", reading.sampleLabel)
        assertEquals("$0.50/mi", reading.measuredLabel)
    }

    @Test
    fun `odometer readings measure the miles over the same stretch as the costs`() {
        // The insurance payment predates the first odometer reading, so it is left out: no reading
        // covers the miles it paid for. The service inside the reading span is counted.
        val reading = CostPerMile.read(
            state(
                carCosts = listOf(
                    cost(87, 50_000L, CarCostKind.INSURANCE, "insurance"),
                    cost(42, 20_000L, CarCostKind.SERVICE, "service"),
                    cost(30, 10_000L, CarCostKind.TYRES, "tyres"),
                ),
                // Logged night miles are present too, but the odometer is the better measurement.
                shifts = listOf(night(20, 1_000)),
                fillUps = listOf(
                    fill(78, 1_000_000, costCents = 0L),
                    fill(7, 1_040_000, costCents = 0L),
                ),
            ),
            today,
        )
        assertTrue(reading.hasMeasured)
        assertEquals(MileageSource.ODOMETER, reading.milesSource)
        assertEquals(40_000, reading.milesTenths)
        assertEquals("4,000.0 mi", reading.milesLabel)
        assertEquals(30_000L, reading.totalCostCents)
        assertEquals(2, reading.costRows)
        // $300 over 4,000 miles is 7.5c, rounded down to 7c a mile.
        assertEquals(7L, reading.measuredPerMileCents)
        assertEquals(today.minusDays(78), reading.start)
        // 78 days back through today is 79 days.
        assertEquals(79, reading.days)
        assertEquals(MileageSource.ODOMETER, reading.milesSource)
        assertFalse(reading.smallSample)
        assertEquals("4,000.0 mi over 79 days (odometer readings)", reading.sampleLabel)
    }

    @Test
    fun `fuel is kept out of the measured wear figure and shown separately`() {
        // Two full tanks 50 days apart: the $200 put in for the second tank covers 1,000 miles, so
        // fuel is 20c a mile. It is reported on its own and never added to wear.
        val reading = CostPerMile.read(
            state(
                carYearlyCents = 240_000L,
                carYearlyMilesTenths = 300_000,
                carCosts = listOf(cost(55, 30_000L, CarCostKind.REPAIR)),
                shifts = listOf(night(40, 4_000)),
                fillUps = listOf(
                    fill(60, 1_000_000, costCents = 20_000L, gallons = 5_000),
                    fill(10, 1_010_000, costCents = 20_000L, gallons = 5_000),
                ),
            ),
            today,
        )
        assertTrue(reading.hasMeasured)
        assertEquals(MileageSource.ODOMETER, reading.milesSource)
        assertEquals(10_000, reading.milesTenths)
        // Only the $300 repair is wear. The $400 of fuel is neither in the total nor in the rate.
        assertEquals(30_000L, reading.totalCostCents)
        assertEquals(30L, reading.measuredPerMileCents)
        assertEquals(20L, reading.fuelPerMileCents)
        assertEquals(listOf(CarKindTotal(CarCostKind.REPAIR, 30_000L)), reading.byKind)
        // Logged night miles (400) were not used in place of the odometer span (1,000).
        assertTrue(reading.milesTenths > 4_000)
    }

    @Test
    fun `registration is a yearly fee and stays out of the per-mile comparison`() {
        val reading = CostPerMile.read(
            state(
                carCosts = listOf(cost(50, 80_000L, CarCostKind.REGISTRATION)),
                shifts = listOf(night(30, 10_000)),
            ),
            today,
        )
        assertFalse(reading.hasMeasured)
        assertFalse(reading.hasReading)
        assertEquals(0L, reading.totalCostCents)
        assertEquals(0, reading.costRows)
        assertTrue(reading.byKind.isEmpty())
        assertNull(reading.start)
        assertNull(reading.sampleLabel)
    }

    @Test
    fun `costs without any miles are counted but not turned into a rate`() {
        val reading = CostPerMile.read(
            state(carCosts = listOf(cost(20, 5_000L))),
            today,
        )
        assertFalse(reading.hasMeasured)
        assertEquals(5_000L, reading.totalCostCents)
        assertEquals(0L, reading.measuredPerMileCents)
        assertEquals(0, reading.milesTenths)
        assertEquals(MileageSource.NONE, reading.milesSource)
        assertEquals(today.minusDays(20), reading.start)
        assertEquals(21, reading.days)
        assertTrue(reading.sampleLabel!!.startsWith("0.0 mi over 21 days"))
    }

    @Test
    fun `costs dated after today are ignored`() {
        val reading = CostPerMile.read(
            state(
                carCosts = listOf(
                    cost(10, 20_000L, id = "past"),
                    CarCost("future", day(-5), "Future", 90_000L, CarCostKind.REPAIR),
                ),
                shifts = listOf(night(5, 20_000)),
            ),
            today,
        )
        assertEquals(20_000L, reading.totalCostCents)
        assertEquals(1, reading.costRows)
        assertEquals(10L, reading.measuredPerMileCents)
    }
}
