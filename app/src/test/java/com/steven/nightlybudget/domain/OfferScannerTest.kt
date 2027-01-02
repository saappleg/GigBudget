package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferScannerTest {

    @Test
    fun `reads a typical uber offer card`() {
        val scanned = OfferScanner.parse(
            """
            ${'$'}14.23
            UberX
            4.2 mi • 16 min
            5 min away
            ${'$'}1.05/mi
            """.trimIndent(),
        )

        assertEquals(1_423L, scanned.payoutCents)
        assertEquals(42, scanned.milesTenths)
        assertEquals(16, scanned.minutes)
        assertEquals(5, scanned.pickupMinutes)
        assertEquals(Account.UBER, scanned.platform)
        assertTrue(scanned.complete)
        assertTrue(scanned.missing.isEmpty())
    }

    @Test
    fun `reads a lyft card and keeps the trip distance over the pickup leg`() {
        val scanned = OfferScanner.parse(
            """
            ${'$'}9.50
            Lyft
            3.1 mi • 12 min
            2 min (0.8 mi) away
            """.trimIndent(),
        )

        assertEquals(950L, scanned.payoutCents)
        assertEquals(31, scanned.milesTenths)
        assertEquals(12, scanned.minutes)
        assertEquals(2, scanned.pickupMinutes)
        assertEquals(Account.LYFT, scanned.platform)
    }

    @Test
    fun `reads a single-line card with no pickup leg`() {
        val scanned = OfferScanner.parse("${'$'}18.00 • 7.4 mi • 22 min")

        assertEquals(1_800L, scanned.payoutCents)
        assertEquals(74, scanned.milesTenths)
        assertEquals(22, scanned.minutes)
        assertEquals(0, scanned.pickupMinutes)
    }

    @Test
    fun `per mile and per hour rates never become the payout`() {
        val scanned = OfferScanner.parse(
            """
            ${'$'}12.00
            ${'$'}2.40/mi
            ${'$'}36/hr
            """.trimIndent(),
        )

        assertEquals(1_200L, scanned.payoutCents)
        assertFalse(scanned.hasMinutes)
        assertEquals(listOf("miles", "time"), scanned.missing)
    }

    @Test
    fun `a pickup time alone does not pretend to be the whole trip`() {
        val scanned = OfferScanner.parse("5 min away\nUber")

        assertEquals(5, scanned.pickupMinutes)
        assertEquals(0, scanned.minutes)
        assertFalse(scanned.complete)
        assertEquals(listOf("payout", "miles", "time"), scanned.missing)
    }

    @Test
    fun `text without an offer stays empty instead of guessing`() {
        val scanned = OfferScanner.parse("Screenshot saved to Photos")

        assertEquals(0L, scanned.payoutCents)
        assertEquals(0, scanned.milesTenths)
        assertFalse(scanned.complete)
        assertEquals(OfferScanner.parse(""), scanned)
    }

    @Test
    fun `the reading becomes a new offer draft with the zeros left blank`() {
        val draft = OfferScanner.parse("${'$'}9.50\nLyft\n3.1 mi • 12 min").toOffer("2026-03-02")

        assertEquals("", draft.id)
        assertEquals("2026-03-02", draft.date)
        assertEquals(Account.LYFT, draft.platform)
        assertEquals(950L, draft.payoutCents)
        assertEquals(31, draft.milesTenths)
        assertEquals(12, draft.minutes)
        assertTrue(draft.accepted)
    }
    @Test fun `ambiguous or longer money is never read as a partial payout`() {
        assertEquals(0L, OfferScanner.parse("$1,23.45 20 min 5 mi").payoutCents)
        assertEquals(0L, OfferScanner.parse("$12.345 20 min 5 mi").payoutCents)
        assertEquals(1250L, OfferScanner.parse("$12,50 20 min 5 mi").payoutCents)
    }

}
