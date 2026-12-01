package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class CoachTest {

    private val today = LocalDate.of(2026, 3, 2) // Monday

    private fun state(
        shifts: List<Shift> = emptyList(),
        offers: List<Offer> = emptyList(),
        settings: Settings = Settings(gasAllowanceCents = 0L, foodAllowanceCents = 0L),
    ) = AppState(shifts = shifts, offers = offers, settings = settings.copy(onboarded = true))

    private fun shiftDaysAgo(days: Long, cents: Long) = Shift(
        id = "s-$days",
        date = Dates.key(today.minusDays(days)),
        uberCents = cents,
        lyftCents = 0L,
    )

    private fun offer(
        id: String,
        payout: Long,
        milesTenths: Int,
        minutes: Int,
        pickup: Int,
        accepted: Boolean,
        platform: Account = Account.UBER,
    ) = Offer(
        id = id,
        date = Dates.key(today),
        platform = platform,
        payoutCents = payout,
        milesTenths = milesTenths,
        minutes = minutes,
        pickupMinutes = pickup,
        accepted = accepted,
    )

    @Test
    fun `forecast projects the rest of the pay week from weekday averages`() {
        // Two Mondays at $100 and $120 pull the Monday average to $110, and every unobserved
        // weekday is shrunk to that same average, so six nights project $660.
        val forecast = Coach.forecast(
            state(shifts = listOf(shiftDaysAgo(7, 10_000L), shiftDaysAgo(14, 12_000L))),
            TargetEngine.compute(state(), today),
        )

        assertEquals(2, forecast.nightsLearned)
        assertEquals(6, forecast.remainingNights)
        assertEquals(11_000L, forecast.typicalNightCents)
        assertEquals(66_000L, forecast.expectedWeekCents)
        assertTrue(forecast.lowCents <= forecast.expectedWeekCents)
        assertTrue(forecast.highCents >= forecast.expectedWeekCents)
        assertTrue(forecast.learning)
        assertEquals(2f / 6f, forecast.confidence, 0.001f)
        // Only one weekday has history, so there is nothing to call strongest or thinnest yet.
        assertNull(forecast.strongestDay)
        assertNull(forecast.weakestDay)
    }

    @Test
    fun `a night on a different weekday separates strongest from thinnest`() {
        val forecast = Coach.forecast(
            state(
                shifts = listOf(
                    shiftDaysAgo(1, 8_400L), // Sunday
                    shiftDaysAgo(3, 12_000L), // Friday
                    shiftDaysAgo(8, 9_200L), // Sunday
                    shiftDaysAgo(10, 13_500L), // Friday
                ),
            ),
            TargetEngine.compute(state(), today),
        )

        assertEquals(DayOfWeek.FRIDAY, forecast.strongestDay)
        assertEquals(DayOfWeek.SUNDAY, forecast.weakestDay)
        assertEquals(4, forecast.nightsLearned)
    }

    @Test
    fun `no history projects nothing and says so`() {
        val forecast = Coach.forecast(state(), TargetEngine.compute(state(), today))

        assertEquals(0, forecast.nightsLearned)
        assertEquals(0L, forecast.expectedWeekCents)
        assertEquals(0L, forecast.lowCents)
        assertEquals(0L, forecast.highCents)
        assertEquals(0f, forecast.confidence, 0.001f)
        assertTrue(forecast.learning)
        assertTrue(forecast.basis.startsWith("No nights logged"))
    }

    @Test
    fun `the floor search keeps the best hourly rate that still takes sixty percent`() {
        // Six offers at $30/hr and $3/mi, four at $8/hr that are still $2/mi: only an hourly floor
        // can separate them, so the recommendation has to be the strict end of that band.
        val offers = (1..6).map { offer("good-$it", 3_000L, 100, 60, 4, accepted = true) } +
            (1..4).map { offer("bad-$it", 800L, 40, 60, 6, accepted = false) }
        val settings = Settings(
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            autoAcceptEnabled = false,
            minPerMileCents = 0L,
            minPerHourCents = 0L,
            maxPickupMinutes = 15,
            minAcceptancePercent = 60,
        )
        val advice = Coach.advise(state(offers = offers, settings = settings), TargetEngine.compute(state(), today))

        assertFalse(advice.learning)
        assertEquals(300L, advice.recommended.minPerMileCents)
        assertEquals(3_000L, advice.recommended.minPerHourCents)
        assertEquals(5, advice.recommended.maxPickupMinutes)
        assertEquals(3_000L, advice.recommendedPerHourCents)
        assertEquals(0.6f, advice.recommendedAcceptanceRate, 0.001f)
        // The saved floor accepts everything, junk included: 21,200 cents over ten hours.
        assertEquals(2_120L, advice.currentPerHourCents)
        assertEquals(1f, advice.currentAcceptanceRate, 0.001f)
        assertTrue(advice.reasons.isNotEmpty())
    }

    @Test
    fun `too few offers falls back to the plan instead of pretending to learn`() {
        val offers = listOf(offer("only", 1_500L, 70, 26, 5, accepted = true))
        val advice = Coach.advise(state(offers = offers), TargetEngine.compute(state(), today))

        assertTrue(advice.learning)
        assertEquals(1, advice.offersAnalysed)
        assertTrue(advice.reasons.isNotEmpty())
        assertTrue(advice.reasons.first().contains("7 more offers"))
        assertTrue(advice.recommended.minPerHourCents >= 1_800L)
        assertEquals(0L, advice.recommended.minPerHourCents % 100L)
    }

    @Test
    fun `offer stats weight the hourly rate by the clock time of each offer`() {
        val offers = listOf(
            offer("a", 1_000L, 50, 30, 4, accepted = true), // $20/hr, $2/mi
            offer("b", 1_500L, 50, 30, 4, accepted = true), // $30/hr, $3/mi
            offer("c", 600L, 40, 30, 8, accepted = false), // $12/hr
        )

        val stats = Coach.offerStats(offers)

        assertEquals(3, stats.total)
        assertEquals(2, stats.accepted)
        assertEquals(1, stats.declined)
        assertEquals(2f / 3f, stats.acceptanceRate, 0.001f)
        assertEquals(2_500L, stats.acceptedPerHourCents)
        assertEquals(250L, stats.acceptedPerMileCents)
        assertEquals(1_200L, stats.declinedPerHourCents)
        assertEquals(2_500L, stats.earnedCents)
        assertEquals(140, stats.milesTenths)
    }

    @Test
    fun `a policy rejects any offer under one of its three numbers`() {
        val policy = Policy(minPerMileCents = 120L, minPerHourCents = 2_200L, maxPickupMinutes = 8)
        val clears = offer("ok", 1_300L, 100, 30, 5, accepted = true) // $1.30/mi, $26/hr
        val lowRate = offer("low", 900L, 100, 30, 5, accepted = false) // $0.90/mi, $18/hr
        val slowPickup = offer("slow", 1_600L, 100, 30, 11, accepted = false)

        assertTrue(policy.accepts(clears))
        assertFalse(policy.accepts(lowRate))
        assertFalse(policy.accepts(slowPickup))
    }

    @Test
    fun `a plan that needs more per hour does not raise the floor past the cap`() {
        // A $3,600 catch-up spread over six nights reads as $600 a night, or $120/hr over five
        // hours. The floor stops at the cap instead of rejecting every real offer.
        val rent = BudgetItem(
            id = "rent",
            name = "Rent",
            amountCents = 360_000L,
            dueDate = Dates.key(today.minusDays(1)),
            recurrence = Recurrence.ONE_TIME,
        )
        val base = state().copy(items = listOf(rent))
        val advice = Coach.advise(base, TargetEngine.compute(base, today))

        assertTrue(advice.learning)
        assertEquals(Coach.MAX_HOUR_FLOOR_CENTS, advice.recommended.minPerHourCents)
    }

    @Test
    fun `the hourly floor follows the shift length`() {
        val rent = BudgetItem(
            id = "rent",
            name = "Rent",
            amountCents = 120_000L,
            dueDate = Dates.key(today.plusDays(6)),
            recurrence = Recurrence.ONE_TIME,
        )
        val shortNight = state(settings = Settings(gasAllowanceCents = 0L, foodAllowanceCents = 0L, shiftMinutes = 300))
            .copy(items = listOf(rent))
        val longNight = shortNight.copy(settings = shortNight.settings.copy(shiftMinutes = 600))

        // The same $200 a night is $40/hr over five hours and $20/hr over ten.
        assertEquals(
            4_000L,
            Coach.advise(shortNight, TargetEngine.compute(shortNight, today)).recommended.minPerHourCents,
        )
        assertEquals(
            2_000L,
            Coach.advise(longNight, TargetEngine.compute(longNight, today)).recommended.minPerHourCents,
        )
        assertEquals(300, Coach.forecast(shortNight, TargetEngine.compute(shortNight, today)).shiftMinutes)
        assertEquals(4_000L, Coach.forecast(shortNight, TargetEngine.compute(shortNight, today)).neededPerHourCents)
    }

    @Test
    fun `a short sample cannot report an unusually high hourly rate`() {
        // Eight 15-minute offers at $25 read as $100/hr, but two hours is a thin sample, so the
        // rate is reported back near the floor ceiling instead of at face value.
        val offers = (1..8).map { offer("fast-$it", 2_500L, 80, 15, 4, accepted = true) }
        val advice = Coach.advise(state(offers = offers), TargetEngine.compute(state(), today))

        assertEquals(10_000L, Coach.offerStats(offers).acceptedPerHourCents)
        assertTrue(advice.recommendedPerHourCents < Coach.offerStats(offers).acceptedPerHourCents)
        assertTrue(advice.recommendedPerHourCents <= Coach.MAX_HOUR_FLOOR_CENTS)
        assertEquals(Coach.MAX_HOUR_FLOOR_CENTS, advice.recommended.minPerHourCents)
    }

    @Test
    fun `miles typed by hand become tenths`() {
        assertEquals(74, Coach.parseMilesToTenths("7.4"))
        assertEquals(90, Coach.parseMilesToTenths("9"))
        assertEquals(125, Coach.parseMilesToTenths(" 12.5mi "))
        assertNull(Coach.parseMilesToTenths(""))
        assertNull(Coach.parseMilesToTenths("0"))
        assertNull(Coach.parseMilesToTenths("abc"))
        assertEquals("7.4", Coach.tenthsToMiles(74))
        assertEquals("9.0", Coach.tenthsToMiles(90))
    }
}
