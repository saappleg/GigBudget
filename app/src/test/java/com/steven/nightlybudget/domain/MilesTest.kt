package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Paid miles against everything driven: the share has to be honest about what it cannot see. */
class MilesTest {

    private fun shift(id: String, miles: Int) = Shift(id = id, date = "2026-11-22", milesTenths = miles)

    private fun offer(id: String, miles: Int, accepted: Boolean = true) =
        Offer(id = id, date = "2026-11-22", payoutCents = 800L, milesTenths = miles, accepted = accepted)

    @Test
    fun `accepted offer miles are the paid part and the rest is deadhead`() {
        val split = Mileage.split(
            shifts = listOf(shift("a", 2_000)),
            offers = listOf(offer("1", 700), offer("2", 500)),
        )
        assertEquals(2_000, split.loggedTenths)
        assertEquals(1_200, split.paidTenths)
        assertEquals(800, split.deadheadTenths)
        assertEquals(0.6f, split.paidShare, 0.001f)
        assertFalse(split.offersExceedLog)
    }

    @Test
    fun `declined offers are not paid miles`() {
        val split = Mileage.split(
            shifts = listOf(shift("a", 1_000)),
            offers = listOf(offer("1", 400), offer("2", 900, accepted = false)),
        )
        assertEquals(400, split.paidTenths)
        assertEquals(1, split.acceptedOffers)
    }

    @Test
    fun `no accepted offers means no reading rather than a zero share`() {
        val split = Mileage.split(
            shifts = listOf(shift("a", 1_000)),
            offers = listOf(offer("1", 400, accepted = false)),
        )
        assertFalse(split.hasReading)
        assertEquals(0.0f, split.paidShare, 0.0001f)
    }

    @Test
    fun `offers that add up to more than the logged miles are flagged`() {
        val split = Mileage.split(
            shifts = listOf(shift("a", 500)),
            offers = listOf(offer("1", 800)),
        )
        assertTrue(split.offersExceedLog)
        // The share can never claim more than the miles driven.
        assertEquals(500, split.paidTenths)
        assertEquals(0, split.deadheadTenths)
        assertEquals(1.0f, split.paidShare, 0.0001f)
    }
}
