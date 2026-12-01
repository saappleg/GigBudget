package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The three tuning readings in 11.3: which weekday pays per mile, what length of trip pays, and
 * whether the floor the driver set is actually above what the car costs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfitTuningTest {

    /** A Thursday; its pay week started Monday the 23rd. */
    private val today = LocalDate.of(2026, 11, 26)

    private fun shift(
        id: String,
        date: String,
        uber: Long = 0L,
        miles: Int = 0,
        minutes: Int = 0,
    ) = Shift(
        id = id,
        date = date,
        uberCents = uber,
        milesTenths = miles,
        minutes = minutes,
    )

    private fun offer(
        id: String = "o",
        payout: Long = 2_000L,
        miles: Int = 100,
        minutes: Int = 15,
        returnMiles: Int = 0,
        returnMinutes: Int = 0,
        accepted: Boolean = true,
    ) = Offer(
        id = id,
        date = "2026-11-24",
        payoutCents = payout,
        milesTenths = miles,
        minutes = minutes,
        pickupMinutes = 3,
        accepted = accepted,
        returnMilesTenths = returnMiles,
        returnMinutes = returnMinutes,
    )

    private val settings = Settings(
        // $2,400 of upkeep over 30,000 miles is 8c a mile of wear.
        carYearlyCents = 240_000L,
        carYearlyMilesTenths = 300_000,
    )

    private val policy = Policy(
        minPerMileCents = 110L,
        minPerHourCents = 2_500L,
        maxPickupMinutes = 10,
    )

    // ---- Which night pays a mile -------------------------------------------------------------

    @Test
    fun `the same gross read per mile separates a short night from a long one`() {
        val state = AppState(
            settings = settings,
            shifts = listOf(
                // Friday 20th: $200 over 100 miles.
                shift("fri", "2026-11-20", uber = 20_000L, miles = 1_000),
                // Tuesday 17th: $150 over 100 miles.
                shift("tue", "2026-11-17", uber = 15_000L, miles = 1_000),
                // Wednesday 18th: $200 over 200 miles — the big gross that pays least.
                shift("wed", "2026-11-18", uber = 20_000L, miles = 2_000),
            ),
        )

        val reading = Weekdays.read(state, today)

        assertTrue(reading.hasReading)
        assertEquals(200L, reading.rows.first { it.day.name == "FRIDAY" }.perMileCents)
        assertEquals(100L, reading.rows.first { it.day.name == "WEDNESDAY" }.perMileCents)
        assertEquals("Fri", reading.best?.label)
        assertEquals("Wed", reading.worst?.label)
        assertEquals(100L, reading.spreadCents)
    }

    @Test
    fun `a night with money but no miles is listed and left out of the per-mile ranking`() {
        val state = AppState(
            settings = settings,
            shifts = listOf(
                shift("fri", "2026-11-20", uber = 20_000L, miles = 1_000),
                shift("tue", "2026-11-17", uber = 15_000L, miles = 1_000),
                // A Sunday logged with takings but no miles: no rate can be read from it.
                shift("sun", "2026-11-22", uber = 30_000L),
            ),
        )

        val reading = Weekdays.read(state, today)

        assertEquals(1, reading.rows.first { it.day.name == "SUNDAY" }.nights)
        assertFalse(reading.rows.first { it.day.name == "SUNDAY" }.hasMiles)
        assertEquals(2, reading.rated.size)
        assertEquals("Fri", reading.best?.label)
    }

    @Test
    fun `a night older than the window is not counted`() {
        val state = AppState(
            settings = settings,
            shifts = listOf(
                shift("fri", "2026-11-20", uber = 20_000L, miles = 1_000),
                // August: outside the eight pay weeks ending today.
                shift("old", "2026-08-14", uber = 90_000L, miles = 1_000),
            ),
        )

        val reading = Weekdays.read(state, today)

        assertEquals(1, reading.rows.first { it.day.name == "FRIDAY" }.nights)
        assertEquals(20_000L, reading.rows.first { it.day.name == "FRIDAY" }.earnedCents)
        assertFalse(reading.hasReading)
    }

    // ---- What length of trip pays ------------------------------------------------------------

    @Test
    fun `trips are grouped by length and priced as they were driven`() {
        val readings = TripMix.read(
            listOf(
                // Short: $8 over 3.4 miles, 12 minutes.
                offer(id = "s", payout = 800L, miles = 34, minutes = 12),
                // Long: $40 over 22 miles, 40 minutes, with 18 miles home.
                offer(id = "l", payout = 4_000L, miles = 220, minutes = 40, returnMiles = 180, returnMinutes = 30),
            ),
        )

        val short = readings.rows.first { it.band == TripBand.SHORT }
        val long = readings.rows.first { it.band == TripBand.LONG }

        assertEquals(1, short.taken)
        assertEquals(235L, short.paidPerMileCents)
        assertEquals(1, long.taken)
        assertEquals(181L, long.paidPerMileCents)
        // $40 over 40 miles actually driven.
        assertEquals(100L, long.realPerMileCents)
        assertEquals(4_000L * 60L / 70L, long.realPerHourCents)
        assertTrue(readings.longPaysWorst)
    }

    @Test
    fun `a declined offer is counted but never priced`() {
        val readings = TripMix.read(
            listOf(
                offer(id = "taken", payout = 2_000L, miles = 100),
                offer(id = "declined", payout = 9_000L, miles = 400, minutes = 60, accepted = false),
            ),
        )

        val long = readings.rows.first { it.band == TripBand.LONG }
        assertEquals(0, long.taken)
        assertEquals(1, long.declined)
        assertFalse(long.hasReading)
        assertEquals(0L, long.payoutCents)
        assertEquals(2, readings.offers)
    }

    @Test
    fun `a long trip that still pays best is not called the worst`() {
        val readings = TripMix.read(
            listOf(
                offer(id = "short", payout = 500L, miles = 40, minutes = 15),
                offer(id = "long", payout = 6_000L, miles = 200, minutes = 30),
            ),
        )
        assertFalse(readings.longPaysWorst)
        assertEquals(TripBand.LONG, readings.best?.band)
    }

    // ---- The floor against the car -----------------------------------------------------------

    @Test
    fun `a floor above the cost of a mile clears the car`() {
        val state = AppState(settings = settings, shifts = listOf(shift("n", "2026-11-20", miles = 1_000, minutes = 300)))
        // 12c of fuel plus 8c of wear.
        val reading = BreakEven.read(state, policy, today, gasPerMileCents = 12L)

        assertEquals(20L, reading.costPerMileCents)
        assertEquals(20L, reading.requiredPerMileCents)
        assertTrue(reading.floorClearsMile)
        // 100 miles in 300 minutes is 20 miles an hour, so an hour of car costs $4.00.
        assertEquals(200, reading.milesPerHourTenths)
        assertEquals(400L, reading.costPerHourCents)
        assertTrue(reading.floorClearsHour)
        assertFalse(reading.belowCost)
        assertEquals(5.5f, reading.mileMultiple, 0.01f)
    }

    @Test
    fun `the tax share is added on top of the cost before the floor is compared`() {
        val state = AppState(
            settings = settings.copy(taxPercent = 25),
            shifts = listOf(shift("n", "2026-11-20", miles = 1_000, minutes = 300)),
        )
        val reading = BreakEven.read(state, policy, today, gasPerMileCents = 12L)

        // 20c has to earn 27c for 7c to be held back and 20c left.
        assertEquals(27L, reading.requiredPerMileCents)
        assertTrue(reading.floorClearsMile)
    }

    @Test
    fun `a floor under the cost of a mile is called out`() {
        val cheap = Policy(minPerMileCents = 15L, minPerHourCents = 500L, maxPickupMinutes = 10)
        val state = AppState(settings = settings, shifts = listOf(shift("n", "2026-11-20", miles = 1_000, minutes = 300)))
        val reading = BreakEven.read(state, cheap, today, gasPerMileCents = 12L)

        assertFalse(reading.floorClearsMile)
        assertTrue(reading.belowCost)
        assertEquals(20L, reading.requiredPerMileCents)
        assertEquals(15L, reading.floorPerMileCents)
    }

    @Test
    fun `an hour floor under the cost of the miles is called out on its own`() {
        // The mile floor is generous but the hour floor is not: the car still loses on a slow hour.
        val skewed = Policy(minPerMileCents = 200L, minPerHourCents = 300L, maxPickupMinutes = 10)
        val state = AppState(settings = settings, shifts = listOf(shift("n", "2026-11-20", miles = 1_000, minutes = 300)))
        val reading = BreakEven.read(state, skewed, today, gasPerMileCents = 12L)

        assertTrue(reading.floorClearsMile)
        assertFalse(reading.floorClearsHour)
        assertTrue(reading.belowCost)
        assertEquals(400L, reading.requiredPerHourCents)
    }

    @Test
    fun `no upkeep figure means no cost and no verdict`() {
        val state = AppState(settings = Settings(), shifts = listOf(shift("n", "2026-11-20", miles = 1_000, minutes = 300)))
        val reading = BreakEven.read(state, policy, today, gasPerMileCents = 0L)

        assertFalse(reading.hasCost)
        assertFalse(reading.hasReading)
        assertFalse(reading.belowCost)
    }

    @Test
    fun `an electric car prices its mile from the charger and ignores the pump`() {
        val electric = Settings(
            carYearlyCents = 240_000L,
            carYearlyMilesTenths = 300_000,
            electricVehicle = true,
            kwhRateCents = 30L,
            milesPerKwhTenths = 30,
        )
        val state = AppState(settings = electric, shifts = listOf(shift("n", "2026-11-20", miles = 1_000, minutes = 300)))
        // 30c a kWh at 3.0 mi/kWh is 10c, plus 8c of wear; the 99c pump figure is ignored.
        val reading = BreakEven.read(state, policy, today, gasPerMileCents = 99L)

        assertTrue(reading.electric)
        assertEquals(18L, reading.costPerMileCents)
    }
}
