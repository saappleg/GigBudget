package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class VehicleTest {

    // A Tuesday, with Monday as the payout day, so "today" and "yesterday" share one pay week and a
    // night nine days back does not.
    private val today = LocalDate.of(2026, 11, 24)

    private fun state(
        electric: Boolean = false,
        kwhRate: Long = 0L,
        milesPerKwh: Int = 30,
        rentalMiles: Int = 0,
        overage: Long = 0L,
        shifts: List<Shift> = emptyList(),
    ) = AppState(
        shifts = shifts,
        settings = Settings(
            payoutDay = DayOfWeek.MONDAY,
            electricVehicle = electric,
            kwhRateCents = kwhRate,
            milesPerKwhTenths = milesPerKwh,
            rentalMilesTenths = rentalMiles,
            rentalOverageCents = overage,
        ),
    )

    private fun night(daysAgo: Long, miles: Int) = Shift(
        id = "s$daysAgo",
        date = Dates.key(today.minusDays(daysAgo)),
        uberCents = 5_000L,
        milesTenths = miles,
    )

    @Test
    fun `a charger rate and an efficiency give an exact cost per mile`() {
        // 30c/kWh at 3.0 mi/kWh is 10c a mile.
        assertEquals(10L, Vehicle.electricPerMileCents(30L, 30))
        // 34c/kWh at 3.4 mi/kWh is still 10c a mile.
        assertEquals(10L, Vehicle.electricPerMileCents(34L, 34))
        assertEquals(0L, Vehicle.electricPerMileCents(0L, 30))
        assertEquals(0L, Vehicle.electricPerMileCents(30L, 0))
    }

    @Test
    fun `an electric car is priced from the charger and a gas car from the pump`() {
        val electric = Vehicle.reading(
            state(electric = true, kwhRate = 30L),
            today,
            gasPerMileCents = 14L,
        )
        assertEquals(10L, electric.energyPerMileCents)
        assertTrue(electric.electric)

        val gas = Vehicle.reading(state(), today, gasPerMileCents = 14L)
        assertEquals(14L, gas.energyPerMileCents)
        assertFalse(gas.electric)
    }

    @Test
    fun `no measured pump figure leaves the gas card blank`() {
        val gas = Vehicle.reading(state(), today, gasPerMileCents = 0L)
        assertFalse(gas.hasEnergy)
    }

    @Test
    fun `rental miles are counted over the payout week only`() {
        val reading = Vehicle.reading(
            state(
                rentalMiles = 1_000, // 100 miles included
                overage = 25L, // 25 cents a mile beyond
                shifts = listOf(
                    night(0, 600),
                    night(1, 700),
                    night(9, 5_000), // the week before, so not counted
                ),
            ),
            today,
        )
        assertTrue(reading.hasRental)
        assertEquals(1_300, reading.rentalUsedTenths)
        assertEquals(300, reading.rentalOverTenths)
        // 30 miles over at 25 cents is $7.50.
        assertEquals(750L, reading.rentalOverageCents)
        assertEquals(0, reading.rentalRemainingTenths)
    }

    @Test
    fun `inside the allowance the overage is zero`() {
        val reading = Vehicle.reading(
            state(rentalMiles = 2_000, overage = 25L, shifts = listOf(night(0, 500))),
            today,
        )
        assertEquals(1_500, reading.rentalRemainingTenths)
        assertEquals(0, reading.rentalOverTenths)
        assertEquals(0L, reading.rentalOverageCents)
        assertEquals(0.25f, reading.rentalUsedShare, 0.001f)
    }

    @Test
    fun `no rental means no rental card`() {
        val reading = Vehicle.reading(state(shifts = listOf(night(0, 500))), today)
        assertFalse(reading.hasRental)
    }
}
