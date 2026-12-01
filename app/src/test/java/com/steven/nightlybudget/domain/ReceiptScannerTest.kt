package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The receipt parser: only lines that name themselves are trusted. */
class ReceiptScannerTest {

    @Test
    fun `a combined pump line gives gallons and the price per gallon`() {
        val receipt = ReceiptScanner.parse(
            """
            SHELL   STATION 4421
            8.312 GAL @ ${'$'}3.499/GAL
            SUBTOTAL   ${'$'}27.00
            TOTAL      ${'$'}29.09
            """.trimIndent(),
        )
        assertEquals(8_312, receipt.gallonsThousandths)
        assertEquals(2_909L, receipt.costCents)
        assertEquals(350L, receipt.pricePerGallonCents)
        assertTrue(receipt.usable)
    }

    @Test
    fun `subtotal is not the bill`() {
        val receipt = ReceiptScanner.parse("GALLONS 8.312\nSUBTOTAL 27.00\nTOTAL 29.09")
        assertEquals(2_909L, receipt.costCents)
    }

    @Test
    fun `a total alone is still worth filling in`() {
        val receipt = ReceiptScanner.parse("TOTAL ${'$'}41.80")
        assertEquals(4_180L, receipt.costCents)
        assertFalse(receipt.hasGallons)
        assertFalse(receipt.usable)
    }

    @Test
    fun `the odometer is read as tenths of a mile`() {
        val receipt = ReceiptScanner.parse("ODO 148230.5\nTOTAL 29.09")
        assertEquals(1_482_305, receipt.odometerTenths)
        assertTrue(receipt.hasOdometer)
    }

    @Test
    fun `gallons and a price fill in the total`() {
        val receipt = ReceiptScanner.parse("GALLONS 10.000\nPRICE/GAL ${'$'}3.00")
        assertEquals(10_000, receipt.gallonsThousandths)
        assertEquals(300L, receipt.pricePerGallonCents)
        assertEquals(3_000L, receipt.costCents)
    }

    @Test
    fun `a total and a price fill in the gallons`() {
        val receipt = ReceiptScanner.parse("TOTAL 30.00\nPRICE/GAL 3.00")
        assertEquals(10_000, receipt.gallonsThousandths)
    }

    @Test
    fun `text with no fill-up figures reads as empty`() {
        val receipt = ReceiptScanner.parse("Thank you for stopping by\nHave a nice day")
        assertTrue(receipt.isEmpty)
    }

    @Test
    fun `an impossible total is refused rather than saved`() {
        // A receipt that prints a card number on the TOTAL line must not become a $12,345.67 tank.
        val receipt = ReceiptScanner.parse("TOTAL 12345.67")
        assertEquals(0L, receipt.costCents)
    }
}
