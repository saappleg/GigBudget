package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Re-importing is the common case — a driver scans the week, then scans it again after a correction —
 * so the merge has to amend the night it already has rather than stack a second row on top of it.
 */
class EarningsImportMergeTest {

    private val monday = LocalDate.of(2026, 3, 2)
    private val tuesday = LocalDate.of(2026, 3, 3)

    @Test
    fun aNightAlreadyLoggedIsAmendedAndTheOtherPlatformSurvives() {
        val existing = listOf(
            Shift(id = "monday", date = "2026-03-02", uberCents = 9_000L, gasCents = 1_200L),
        )
        val nights = listOf(ScannedShift(monday, Account.LYFT, 13_140L))

        val plan = EarningsImport.plan(existing, nights)

        assertTrue(plan.additions.isEmpty())
        val amended = plan.amends.single()
        assertEquals("monday", amended.id)
        assertEquals(9_000L, amended.uberCents)
        assertEquals(13_140L, amended.lyftCents)
        assertEquals(1_200L, amended.gasCents)
    }

    @Test
    fun aNightWithNothingLoggedIsAdded() {
        val nights = listOf(ScannedShift(tuesday, Account.UBER, 8_250L))

        val plan = EarningsImport.plan(emptyList(), nights)

        assertTrue(plan.amends.isEmpty())
        assertEquals(8_250L, plan.additions.single().cents)
    }

    @Test
    fun importingTheSameWeekTwiceLeavesOneRowPerNight() {
        val nights = listOf(
            ScannedShift(monday, Account.UBER, 9_000L),
            ScannedShift(tuesday, Account.UBER, 8_250L),
        )
        val first = EarningsImport.plan(emptyList(), nights)
        val afterFirstImport = first.additions.map { it.toShift(id = Dates.key(it.date)) }

        val second = EarningsImport.plan(afterFirstImport, nights)

        assertTrue(second.additions.isEmpty())
        assertEquals(2, second.amends.size)
        assertEquals(17_250L, second.amends.sumOf { it.uberCents })
    }
}
