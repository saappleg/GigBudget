package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exported file has to stay valid CSV even when a driver writes a comma in a note. */
class CsvExportTest {

    private val state = AppState(
        shifts = listOf(
            Shift(
                id = "s1",
                date = "2026-11-20",
                uberCents = 12_000L,
                lyftCents = 3_000L,
                gasCents = 1_500L,
                milesTenths = 840,
                note = "airport, then home",
            ),
        ),
        fillUps = listOf(
            FillUp(
                id = "f1",
                date = "2026-11-19",
                odometerTenths = 100_000,
                gallonsThousandths = 10_000,
                costCents = 3_999L,
            ),
        ),
    )

    @Test
    fun everyNightAndExpenseAppearsWithCentsUnchanged() {
        val lines = CsvExport.all(state).trim().lines()
        assertEquals("record,date,label,amount_cents,miles_tenths,minutes,note", lines.first())
        assertTrue(lines.any { it.startsWith("shift,2026-11-20,") && it.contains(",15000,") })
        assertTrue(lines.any { it.startsWith("shift_expense,2026-11-20,") && it.contains(",-1500,") })
        assertTrue(lines.any { it.startsWith("fillup,2026-11-19,") && it.contains(",-3999,") })
    }

    @Test
    fun tipsGetTheirOwnRowSoTheyCanBeTotaledSeparately() {
        val tipped = state.copy(
            shifts = state.shifts.map { it.copy(uberTipsCents = 200L, lyftTipsCents = 100L) },
        )
        val line = CsvExport.all(tipped).lines().first { it.startsWith("shift_tip,2026-11-20,") }
        assertTrue(line.contains(",300,"))
    }

    @Test
    fun aCommaInANoteIsQuotedInsteadOfSplittingTheRow() {
        val line = CsvExport.all(state).lines().first { it.startsWith("shift,2026-11-20,") }
        assertTrue(line.endsWith("\"airport, then home\""))
    }
}
