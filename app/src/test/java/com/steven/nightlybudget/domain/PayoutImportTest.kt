package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PayoutImportTest {

    @Test
    fun readsIsoDateUsDateAndNamedDate() {
        assertEquals(LocalDate.of(2026, 12, 22), PayoutImport.parseDate("2026-12-22 Uber payout"))
        assertEquals(LocalDate.of(2026, 12, 22), PayoutImport.parseDate("12/22/2026 Lyft payout"))
        assertEquals(LocalDate.of(2026, 12, 2), PayoutImport.parseDate("Dec 2, 2026 Uber payout"))
        assertEquals(LocalDate.of(2026, 12, 22), PayoutImport.parseDate("December 22 2026"))
        assertNull(PayoutImport.parseDate("no date here"))
        assertNull(PayoutImport.parseDate("13/40/2026 impossible"))
        assertNull(PayoutImport.parseDate("2026-02-30 impossible"))
    }

    @Test
    fun readsPlatformDateAndAmountFromALine() {
        val result = PayoutImport.parse("2026-12-22 Uber $812.40")
        assertEquals(1, result.rows.size)
        val row = result.rows.single()
        assertEquals(LocalDate.of(2026, 12, 22), row.date)
        assertEquals(Account.UBER, row.platform)
        assertEquals(81_240L, row.cents)
        assertEquals("2026-12-22 Uber $812.40", row.line)
        assertEquals(0, result.skippedLines)
    }

    @Test
    fun readsUsDateCommaAmountAndLyft() {
        val result = PayoutImport.parse("12/22/2026  Lyft  Weekly payout  $1,234.56")
        val row = result.rows.single()
        assertEquals(LocalDate.of(2026, 12, 22), row.date)
        assertEquals(Account.LYFT, row.platform)
        assertEquals(123_456L, row.cents)
    }

    @Test
    fun usesTheSingleNamedAppForLinesWithoutAnApp() {
        val text = """
            Uber weekly statement
            12/15/2026  $812.40
            12/22/2026  $930.10
        """.trimIndent()
        val result = PayoutImport.parse(text, fallbackPlatform = Account.LYFT)
        assertEquals(2, result.rows.size)
        assertTrue(result.rows.all { it.platform == Account.UBER })
        assertEquals(1, result.skippedLines) // the header line
    }

    @Test
    fun usesFallbackWhenTheLineAndTextNameNoApp() {
        val result = PayoutImport.parse("12/22/2026 payout \$500.00", fallbackPlatform = Account.LYFT)
        assertEquals(Account.LYFT, result.rows.single().platform)
    }

    @Test
    fun usesFallbackWhenTextNamesSeveralApps() {
        val text = """
            Uber and Lyft payouts
            12/22/2026  $500.00
            12/22/2026 Lyft $300.00
        """.trimIndent()
        val result = PayoutImport.parse(text, fallbackPlatform = Account.UBER)
        assertEquals(2, result.rows.size)
        assertEquals(Account.UBER, result.rows[0].platform)
        assertEquals(Account.LYFT, result.rows[1].platform)
    }

    @Test
    fun readsBareDecimalAmountWhenNoDollarSignIsPresent() {
        val result = PayoutImport.parse("12/22/2026 Uber 812.40")
        assertEquals(81_240L, result.rows.single().cents)
    }

    @Test
    fun takesTheLastPositiveAmountOnTheLine() {
        val result = PayoutImport.parse("12/22/2026 Uber Gross \$1,000.00 Fee \$0.00 Net \$950.00")
        assertEquals(95_000L, result.rows.single().cents)
    }

    @Test
    fun skipsHeadersTotalsBadDatesAndDeductions() {
        val text = """
            Payout summary
            Total: $5,000.00
            13/40/2026 Uber $50.00
            12/22/2026 Uber adjustment -$12.00
            12/22/2026 Uber fee (-$2.00)
            12/22/2026 Uber $25.00
        """.trimIndent()
        val result = PayoutImport.parse(text)
        assertEquals(1, result.rows.size)
        assertEquals(2_500L, result.rows.single().cents)
        assertEquals(5, result.skippedLines)
    }

    @Test
    fun blankLinesAreNotCountedAsSkipped() {
        val result = PayoutImport.parse("\n\n2026-12-22 Uber \$10.00\n\n")
        assertEquals(1, result.rows.size)
        assertEquals(0, result.skippedLines)
        assertFalse(result.isEmpty)
    }

    @Test
    fun emptyTextGivesNoRows() {
        val result = PayoutImport.parse("   ")
        assertTrue(result.isEmpty)
        assertEquals(0, result.skippedLines)
    }

    @Test
    fun convertsRowsToValidPayoutsWithUniqueIds() {
        val rows = PayoutImport.parse(
            "12/15/2026 Uber \$500.00\n12/22/2026 Lyft \$300.50",
        ).rows
        val payouts = PayoutImportReading(rows = rows).toPayouts()
        assertEquals(2, payouts.size)
        assertTrue(payouts.all { it.valid })
        assertTrue(payouts.all { it.day != null })
        assertEquals(payouts.size, payouts.map { it.id }.toSet().size)
        assertEquals(Dates.key(LocalDate.of(2026, 12, 22)), payouts[1].date)
        assertEquals(30_050L, payouts[1].cents)
    }
}
