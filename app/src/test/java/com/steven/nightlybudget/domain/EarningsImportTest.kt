package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The earnings screen is the one place a misread costs real money in the wrong account, so the
 * reading rules are pinned here: rows beat totals, and the platform is the driver's choice.
 */
class EarningsImportTest {

    /** Sunday 8 March 2026, so "Mon" is the Monday of that pay week. */
    private val today = LocalDate.of(2026, 3, 8)

    @Test
    fun aWeekSummaryBecomesNightsAndTheTotalIsIgnored() {
        val screen = """
            Earnings
            Week of Mar 2 - Mar 8
            Mon, Mar 2   $131.40
            Tue, Mar 3   $88.10
            Total  $219.50
        """.trimIndent()

        val nights = EarningsImport.parse(screen, today, Account.UBER)

        assertEquals(listOf(LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 3)), nights.map { it.date })
        assertEquals(listOf(13_140L, 8_810L), nights.map { it.cents })
        assertEquals(21_950L, EarningsImport.totalCents(nights))
    }

    @Test
    fun theChosenPlatformWins_overWhateverTheTextMentions() {
        val nights = EarningsImport.parse("Mon  \$84.20", today, Account.LYFT)

        assertEquals(1, nights.size)
        assertEquals(Account.LYFT, nights.single().platform)
        assertEquals(8_420L, nights.single().cents)
    }

    @Test
    fun aCroppedUberFigureIsNotFiledUnderLyftByAccident() {
        // No brand name anywhere: the id is the only thing that decides the column.
        val nights = EarningsImport.parse("Tue  \$45.00", today, Account.UBER)

        assertEquals(Account.UBER, nights.single().platform)
    }

    @Test
    fun emptyTextImportsNothing() {
        assertTrue(EarningsImport.parse("   ", today, Account.UBER).isEmpty())
    }
}
