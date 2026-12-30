package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A dashboard photo offers one odometer figure and never mistakes speed or the clock for one. */
class OdometerScannerTest {
    @Test
    fun `an ODO line wins over the other numbers on the dash`() {
        val text = "62 mph\n72°F\n10:42\nTRIP 1234.5\nODO 148,230.5 mi"
        assertEquals(1_482_305, OdometerScanner.tenths(text))
    }

    @Test
    fun `without a label the largest mileage figure is offered`() {
        val text = "62\n72°F\n10:42\nTRIP 1234.5\n148230 mi\n"
        assertEquals(1_482_300, OdometerScanner.tenths(text))
    }

    @Test
    fun `speed clock and temperature alone give no reading`() {
        assertNull(OdometerScanner.tenths("62 mph\n72°F\n10:42\n"))
        assertNull(OdometerScanner.tenths(""))
        // A four-digit number like a clock year is still mileage-sized, so the driver checks it.
        assertEquals(20_260, OdometerScanner.tenths("2026"))
    }
}
