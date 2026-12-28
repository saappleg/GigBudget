package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickOfferCheckTest {

    private val policy = Policy(minPerMileCents = 120L, minPerHourCents = 2_200L, maxPickupMinutes = 8)

    private fun offer(
        payoutCents: Long,
        milesTenths: Int,
        minutes: Int,
        pickupMinutes: Int,
        returnMilesTenths: Int = 0,
        returnMinutes: Int = 0,
    ) = Offer(
        id = "o1",
        date = "2026-12-27",
        payoutCents = payoutCents,
        milesTenths = milesTenths,
        minutes = minutes,
        pickupMinutes = pickupMinutes,
        accepted = true,
        returnMilesTenths = returnMilesTenths,
        returnMinutes = returnMinutes,
    )

    @Test
    fun offerAboveEveryThresholdClearsTheFloor() {
        // $10.00 for 5.0 mi in 20 min with a 5 min pickup: $2.00/mi, $30.00/hr.
        val verdict = QuickOfferCheck.evaluate(offer(1_000L, 50, 20, 5), policy)
        assertTrue(verdict.valid)
        assertTrue(verdict.clearsFloor)
        assertEquals(200L, verdict.perMileCents)
        assertEquals(3_000L, verdict.perHourCents)
        assertEquals("Clears your floor — worth taking", verdict.headline)
        assertTrue(verdict.reasons.none { it.startsWith("Below") || it.contains("over the") })
        assertTrue(verdict.reasons.any { it == "Pays $2.00/mi, at or above the $1.20/mi floor." })
        assertTrue(verdict.reasons.any { it == "Pickup 5 min, within the 8 min cap." })
    }

    @Test
    fun belowPerMileFloorSaysTheShortfall() {
        // $5.00 for 5.0 mi in 10 min: $1.00/mi (short by $0.20), $30.00/hr, pickup 3.
        val verdict = QuickOfferCheck.evaluate(offer(500L, 50, 10, 3), policy)
        assertTrue(verdict.valid)
        assertFalse(verdict.clearsFloor)
        assertEquals("Below your floor — decline", verdict.headline)
        assertTrue(verdict.reasons.any {
            it == "Below the $1.20/mi floor by $0.20/mi ($1.00/mi)."
        })
        assertTrue(verdict.reasons.any { it.startsWith("Pays $30.00/hr, at or above") })
    }

    @Test
    fun belowPerHourFloorSaysTheShortfall() {
        // $6.00 for 5.0 mi in 30 min: $1.20/mi (meets), $12.00/hr (short by $10.00).
        val verdict = QuickOfferCheck.evaluate(offer(600L, 50, 30, 4), policy)
        assertFalse(verdict.clearsFloor)
        assertTrue(verdict.reasons.any {
            it == "Below the $22.00/hr floor by $10.00/hr ($12.00/hr)."
        })
        assertTrue(verdict.reasons.any { it.startsWith("Pays $1.20/mi, at or above") })
    }

    @Test
    fun pickupOverTheCapSaysHowManyMinutesOver() {
        // $24.00 for 5.0 mi in 20 min with a 12 min pickup: both rates pass, pickup does not.
        val verdict = QuickOfferCheck.evaluate(offer(2_400L, 50, 20, 12), policy)
        assertFalse(verdict.clearsFloor)
        assertTrue(verdict.reasons.any { it == "Pickup 12 min is 4 min over the 8 min cap." })
    }

    @Test
    fun valuesExactlyOnEveryBoundaryPass() {
        // $12.00 for 10.0 mi in 30 min with an 8 min pickup: $1.20/mi, $24.00/hr, pickup 8.
        val verdict = QuickOfferCheck.evaluate(offer(1_200L, 100, 30, 8), policy)
        assertTrue(verdict.valid)
        assertTrue(verdict.clearsFloor)
        assertEquals(120L, verdict.perMileCents)
        assertEquals(2_400L, verdict.perHourCents)
    }

    @Test
    fun returnLegCanFlipAVerdictThatClearedOnThePing() {
        // $20.00 over 10.0 mi in 20 min clears on its own, but 10 empty miles home do not.
        val verdict = QuickOfferCheck.evaluate(
            offer(2_000L, 100, 20, 4, returnMilesTenths = 100, returnMinutes = 20),
            policy,
        )
        assertFalse(verdict.clearsFloor)
        assertTrue(verdict.hasReturnLeg)
        assertEquals(100L, verdict.realPerMileCents)
        assertEquals(3_000L, verdict.realPerHourCents)
        assertTrue(verdict.reasons.any {
            it == "With the drive home: $1.00/mi · $30.00/hr over every mile and minute."
        })
        assertTrue(verdict.reasons.any { it.startsWith("Below the $1.20/mi floor") })
    }

    @Test
    fun returnLegThatStillClearsKeepsTheVerdict() {
        // Same offer with only 2.0 mi home: $20 over 12 mi is $1.67/mi and $34.29/hr.
        val verdict = QuickOfferCheck.evaluate(
            offer(2_000L, 100, 20, 4, returnMilesTenths = 20, returnMinutes = 15),
            policy,
        )
        assertTrue(verdict.clearsFloor)
        assertEquals(166L, verdict.realPerMileCents)
    }

    @Test
    fun missingNumbersGiveTheNotEnoughVerdict() {
        val verdict = QuickOfferCheck.evaluate(0L, 0, 0, 0, policy)
        assertFalse(verdict.valid)
        assertFalse(verdict.clearsFloor)
        assertEquals("Not enough numbers yet", verdict.headline)
        assertEquals(3, verdict.reasons.size)
        assertTrue(verdict.reasons.contains("Enter the payout."))
        assertTrue(verdict.reasons.contains("Enter the miles."))
        assertTrue(verdict.reasons.contains("Enter the total minutes."))
    }

    @Test
    fun pickupLongerThanTheOfferIsInvalid() {
        val verdict = QuickOfferCheck.evaluate(1_000L, 50, 5, 10, policy)
        assertFalse(verdict.valid)
        assertTrue(verdict.reasons.contains("Pickup time cannot be longer than the whole offer."))
    }

    @Test
    fun invalidOrNullOfferGetsTheMissingNumbersVerdict() {
        assertFalse(QuickOfferCheck.evaluate(null, policy).valid)
        val incomplete = Offer(id = "o2", date = "2026-12-27", payoutCents = 1_000L, milesTenths = 0, minutes = 20)
        val verdict = QuickOfferCheck.evaluate(incomplete, policy)
        assertFalse(verdict.valid)
        assertEquals("Not enough numbers yet", verdict.headline)
    }
}
