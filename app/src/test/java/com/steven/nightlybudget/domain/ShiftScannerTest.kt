package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ShiftScannerTest {

    private val today = LocalDate.of(2026, 3, 2) // Monday

    @Test
    fun `a weekly breakdown becomes one night per row`() {
        val nights = ShiftScanner.parse(
            """
            Uber
            Mon ${'$'}84.20
            Tue ${'$'}92.10
            Wed ${'$'}71.80
            Total ${'$'}248.10
            """.trimIndent(),
            today,
        )

        assertEquals(3, nights.size)
        // Monday is today; Tuesday and Wednesday resolve to the most recent ones.
        assertEquals(LocalDate.of(2026, 2, 24), nights[0].date)
        assertEquals(LocalDate.of(2026, 2, 25), nights[1].date)
        assertEquals(today, nights[2].date)
        assertEquals(8_420L, nights[2].cents)
        assertEquals(9_210L, nights[0].cents)
        assertEquals(Account.UBER, nights[0].platform)
    }

    @Test
    fun `a single weekly total becomes one shift for today`() {
        val nights = ShiftScanner.parse(
            """
            Lyft
            This week
            ${'$'}412.55
            Online 12h 30m
            """.trimIndent(),
            today,
        )

        assertEquals(1, nights.size)
        assertEquals(today, nights.single().date)
        assertEquals(41_255L, nights.single().cents)
        assertEquals(Account.LYFT, nights.single().platform)
    }

    @Test
    fun `a date range header is not turned into a night`() {
        val nights = ShiftScanner.parse(
            """
            Feb 24 - Mar 2
            ${'$'}512.40
            """.trimIndent(),
            today,
        )

        assertEquals(1, nights.size)
        assertEquals(today, nights.single().date)
        assertEquals(51_240L, nights.single().cents)
    }

    @Test
    fun `month and day rows keep their own dates`() {
        val nights = ShiftScanner.parse(
            """
            Mar 1 ${'$'}75.00
            Mar 2 ${'$'}81.25
            """.trimIndent(),
            today,
        )

        assertEquals(2, nights.size)
        assertEquals(LocalDate.of(2026, 3, 1), nights[0].date)
        assertEquals(7_500L, nights[0].cents)
        assertEquals(8_125L, nights[1].cents)
    }

    @Test
    fun `thousands are read as whole dollars`() {
        val nights = ShiftScanner.parse("Earnings ${'$'}1,204.50", today)

        assertEquals(120_450L, nights.single().cents)
    }

    @Test
    fun `a screenshot without an amount imports nothing`() {
        assertTrue(ShiftScanner.parse("Screenshot saved", today).isEmpty())
        assertTrue(ShiftScanner.parse("", today).isEmpty())
    }

    @Test
    fun `a total line does not duplicate the daily rows`() {
        val nights = ShiftScanner.parse(
            """
            Mon ${'$'}40.00
            Tue ${'$'}50.00
            Weekly total ${'$'}90.00
            """.trimIndent(),
            today,
        )

        assertEquals(2, nights.size)
        assertEquals(9_000L, nights.sumOf { it.cents })
    }
    @Test fun `decimal commas are read as cents without truncation`() {
        assertEquals(1250L, ShiftScanner.parse("Mon $12,50", today).single().cents)
        assertTrue(ShiftScanner.parse("Mon $1,23.45", today).isEmpty())
    }

}
