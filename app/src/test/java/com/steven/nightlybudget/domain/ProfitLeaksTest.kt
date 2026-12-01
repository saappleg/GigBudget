package com.steven.nightlybudget.domain

import com.steven.nightlybudget.data.BudgetStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The three profit leaks 11.2 reads: the empty drive home priced into an offer, the time on the
 * clock that no trip paid for, and whether a mile is paying less than it used to.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfitLeaksTest {

    /** A Thursday: the pay week it belongs to started Monday the 23rd. */
    private val today = LocalDate.of(2026, 11, 26)

    private val policy = Policy(
        minPerMileCents = 100L,
        minPerHourCents = 2_000L,
        maxPickupMinutes = 10,
    )

    private fun offer(
        id: String = "o",
        date: String = "2026-11-24",
        payout: Long = 3_000L,
        miles: Int = 200,
        minutes: Int = 30,
        pickup: Int = 5,
        returnMiles: Int = 0,
        returnMinutes: Int = 0,
        accepted: Boolean = true,
    ) = Offer(
        id = id,
        date = date,
        payoutCents = payout,
        milesTenths = miles,
        minutes = minutes,
        pickupMinutes = pickup,
        accepted = accepted,
        returnMilesTenths = returnMiles,
        returnMinutes = returnMinutes,
    )

    private fun shift(
        id: String,
        date: String,
        minutes: Int = 0,
        miles: Int = 0,
        uber: Long = 0L,
        lyft: Long = 0L,
    ) = Shift(
        id = id,
        date = date,
        minutes = minutes,
        milesTenths = miles,
        uberCents = uber,
        lyftCents = lyft,
    )

    // ---- The drive home ----------------------------------------------------------------------

    @Test
    fun `an offer with no return leg is priced exactly as the ping shows it`() {
        val plain = offer()
        assertFalse(plain.hasReturnLeg)
        assertEquals(plain.perMileCents, plain.realPerMileCents)
        assertEquals(plain.perHourCents, plain.realPerHourCents)
    }

    @Test
    fun `the drive home is priced into every mile and every minute`() {
        val trip = offer(payout = 3_000L, miles = 200, minutes = 30, returnMiles = 200, returnMinutes = 25)
        assertTrue(trip.hasReturnLeg)
        // $30 over 20 miles is $1.50; over the 40 actually driven it is $0.75.
        assertEquals(150L, trip.perMileCents)
        assertEquals(75L, trip.realPerMileCents)
        // $30 over 55 minutes rather than 30.
        assertEquals(3272L, trip.realPerHourCents)
    }

    @Test
    fun `an offer that cleared the floor only on the ping is counted`() {
        val reading = Backhaul.read(
            listOf(offer(payout = 3_000L, miles = 200, returnMiles = 200, returnMinutes = 25)),
            policy,
        )
        assertTrue(reading.hasReading)
        assertEquals(1, reading.fallenBelow)
        assertEquals(150L, reading.paidPerMileCents)
        assertEquals(75L, reading.realPerMileCents)
        assertEquals(75L, reading.lostPerMileCents)
        assertEquals(0.5f, reading.emptyShare, 0.001f)
    }

    @Test
    fun `an offer that still clears with the way back is not counted`() {
        val strong = offer(payout = 12_000L, miles = 200, returnMiles = 50, returnMinutes = 5)
        val reading = Backhaul.read(listOf(strong), policy)
        assertEquals(0, reading.fallenBelow)
        assertTrue(Backhaul.clears(policy, strong))
    }

    @Test
    fun `only offers with a way back are priced in the reading`() {
        val reading = Backhaul.read(
            listOf(offer(id = "plain"), offer(id = "home", returnMiles = 100, returnMinutes = 10)),
            policy,
        )
        assertEquals(1, reading.count)
        assertEquals(100, reading.returnMilesTenths)
        assertEquals(10, reading.returnMinutes)
    }

    @Test
    fun `a return leg with no miles still prices the minutes`() {
        // A trip that ends where the driver works but still costs half an hour of sitting in traffic.
        val reading = Backhaul.read(listOf(offer(returnMinutes = 15)), policy)
        assertEquals(1, reading.count)
        assertEquals(0, reading.returnMilesTenths)
        assertEquals(150L, reading.paidPerMileCents)
        assertEquals(4_000L, reading.realPerHourCents)
    }

    // ---- Time that paid nothing --------------------------------------------------------------

    @Test
    fun `time on the clock against time on a trip`() {
        val state = AppState(
            shifts = listOf(shift("n1", "2026-11-24", minutes = 300, uber = 15_000L)),
            offers = listOf(
                offer(id = "a", minutes = 60),
                offer(id = "b", minutes = 60),
            ),
        )

        val reading = Idle.read(state, today)

        assertTrue(reading.hasReading)
        assertEquals(300, reading.onlineMinutes)
        assertEquals(120, reading.tripMinutes)
        assertEquals(180, reading.idleMinutes)
        assertEquals(0.4f, reading.engagedShare, 0.001f)
        assertEquals(3_000L, reading.onlinePerHourCents)
        assertEquals(7_500L, reading.tripPerHourCents)
        assertEquals(4_500L, reading.waitingPerHourCents)
        assertEquals("3h 00m", reading.idleLabel)
    }

    @Test
    fun `a night whose offers outran the clock is left out rather than clamped`() {
        val state = AppState(
            shifts = listOf(shift("n1", "2026-11-24", minutes = 120)),
            offers = listOf(offer(id = "a", minutes = 200)),
        )

        val reading = Idle.read(state, today)

        assertFalse(reading.hasReading)
        assertEquals(0, reading.nights.size)
        assertEquals(1, reading.unmeasurableNights)
    }

    @Test
    fun `a night with hours but no offers cannot be measured`() {
        val state = AppState(shifts = listOf(shift("n1", "2026-11-24", minutes = 300, uber = 9_000L)))
        assertFalse(Idle.read(state, today).hasReading)
    }

    @Test
    fun `declined offers are not time on a trip`() {
        val state = AppState(
            shifts = listOf(shift("n1", "2026-11-24", minutes = 300, uber = 9_000L)),
            offers = listOf(offer(id = "a", minutes = 60, accepted = false)),
        )
        assertFalse(Idle.read(state, today).hasReading)
    }

    // ---- What a mile pays now ----------------------------------------------------------------

    @Test
    fun `a sliding per mile rate is priced at this week's mileage`() {
        val state = AppState(
            shifts = listOf(
                shift("old", "2026-11-18", miles = 1_000, uber = 20_000L),
                shift("new", "2026-11-24", miles = 1_000, uber = 15_000L),
            ),
        )

        val reading = RateTrend.read(state, today)

        assertTrue(reading.hasReading)
        assertEquals(200L, reading.earlierPerMileCents)
        assertEquals(150L, reading.latest?.perMileCents)
        assertEquals(-50L, reading.slideCents)
        assertTrue(reading.falling)
        assertEquals(-25, reading.changePercent)
        // Fifty cents a mile over a hundred miles.
        assertEquals(5_000L, reading.weeklyImpactCents)
    }

    @Test
    fun `a week with no miles is left out rather than counted as zero`() {
        val state = AppState(
            shifts = listOf(
                shift("a", "2026-11-11", miles = 1_000, uber = 20_000L),
                // Money logged with no miles: it cannot say what a mile paid.
                shift("b", "2026-11-18", uber = 9_000L),
                shift("c", "2026-11-24", miles = 1_000, uber = 18_000L),
            ),
        )

        val reading = RateTrend.read(state, today)

        assertEquals(2, reading.readable.size)
        assertEquals(200L, reading.earlierPerMileCents)
        assertEquals(180L, reading.latest?.perMileCents)
        assertEquals(-20L, reading.slideCents)
    }

    @Test
    fun `the hour rate is only read where the hours are logged`() {
        val state = AppState(
            shifts = listOf(
                shift("a", "2026-11-18", miles = 1_000, minutes = 300, uber = 30_000L),
                shift("b", "2026-11-24", miles = 1_000, minutes = 600, uber = 30_000L),
            ),
        )

        val reading = RateTrend.read(state, today)

        assertTrue(reading.hasHourReading)
        assertEquals(6_000L, reading.earlierPerHourCents)
        assertEquals(3_000L, reading.latestPerHourCents)
        assertEquals(-3_000L, reading.hourSlideCents)
    }

    // ---- The save file -----------------------------------------------------------------------

    @Test
    fun `a return leg survives a save and a reload`() {
        val state = AppState(
            offers = listOf(offer(id = "o1", returnMiles = 84, returnMinutes = 19)),
        )

        val reloaded = BudgetStore.decode(BudgetStore.encode(state))
        val stored = reloaded.offers.single()

        assertEquals(84, stored.returnMilesTenths)
        assertEquals(19, stored.returnMinutes)
        assertTrue(stored.hasReturnLeg)
        // $30 over the 20 driven miles and the 8.4 home: 30000 / 284 tenths is 105c a mile.
        assertEquals(105L, stored.realPerMileCents)
    }

    @Test
    fun `an offer saved before the return leg existed still reads`() {
        // A document from an earlier build has neither field, and must price exactly as it did.
        val state = AppState(offers = listOf(offer(id = "old")))
        val stored = BudgetStore.decode(BudgetStore.encode(state)).offers.single()
        assertEquals(0, stored.returnMilesTenths)
        assertEquals(0, stored.returnMinutes)
        assertFalse(stored.hasReturnLeg)
        assertEquals(stored.perMileCents, stored.realPerMileCents)
    }
}
