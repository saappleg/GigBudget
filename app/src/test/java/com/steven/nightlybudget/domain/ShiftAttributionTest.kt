package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ShiftAttributionTest {
    private val newYork = ZoneId.of("America/New_York")

    @Test
    fun `end exactly at cutoff keeps the whole shift on its starting night`() {
        val start = ZonedDateTime.of(2026, 12, 13, 23, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 12, 14, 4, 0, 0, 0, newYork).toInstant().toEpochMilli()

        assertEquals(
            listOf(LocalDate.of(2026, 12, 13)),
            ShiftAttribution.dates(start, end, 4 * 60, newYork),
        )
    }

    @Test
    fun `a shift continuing beyond cutoff is split into its two budget nights`() {
        val start = ZonedDateTime.of(2026, 12, 13, 23, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 12, 14, 5, 0, 0, 0, newYork).toInstant().toEpochMilli()

        assertEquals(
            listOf(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 14)),
            ShiftAttribution.dates(start, end, 4 * 60, newYork),
        )
    }

    @Test
    fun `a shift ending before the cutoff remains on the prior budget night`() {
        val start = ZonedDateTime.of(2026, 12, 13, 22, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 12, 14, 2, 30, 0, 0, newYork).toInstant().toEpochMilli()

        assertEquals(
            listOf(LocalDate.of(2026, 12, 13)),
            ShiftAttribution.dates(start, end, 4 * 60, newYork),
        )
    }

    @Test
    fun `cutoff attribution follows local time through the spring transition`() {
        val start = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, newYork).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, newYork).toInstant().toEpochMilli()

        assertEquals(
            listOf(LocalDate.of(2026, 3, 7), LocalDate.of(2026, 3, 8)),
            ShiftAttribution.dates(start, end, 2 * 60 + 30, newYork),
        )
    }
}
