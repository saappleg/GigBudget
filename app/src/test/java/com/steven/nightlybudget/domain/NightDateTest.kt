package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** The night the app calls tonight is decided by the cut-off hour, not by midnight. */
class NightDateTest {

    private val night = LocalDate.of(2026, 11, 22)

    @Test
    fun `before the cut-off the night that started yesterday is still tonight`() {
        assertEquals(night, Dates.nightDate(4, night.plusDays(1).atTime(1, 30)))
        assertEquals(night, Dates.nightDate(4, night.plusDays(1).atTime(3, 59)))
    }

    @Test
    fun `at the cut-off the new night starts`() {
        assertEquals(night.plusDays(1), Dates.nightDate(4, night.plusDays(1).atTime(4, 0)))
        assertEquals(night.plusDays(1), Dates.nightDate(4, night.plusDays(1).atTime(21, 30)))
    }

    @Test
    fun `a zero cut-off keeps the calendar date all day`() {
        assertEquals(night, Dates.nightDate(0, night.atTime(0, 0)))
        assertEquals(night, Dates.nightDate(0, night.atTime(23, 59)))
    }

    @Test
    fun `the wall clock decides, so the same minute on either side of six differs`() {
        assertEquals(night, Dates.nightDate(6, LocalDateTime.of(2026, 11, 23, 5, 59)))
        assertEquals(night.plusDays(1), Dates.nightDate(6, LocalDateTime.of(2026, 11, 23, 6, 0)))
    }

    @Test
    fun `a minute precision cutoff changes the budget date at the exact minute`() {
        val cutoff = 4 * 60 + 15
        assertEquals(night, Dates.nightDateAt(cutoff, night.plusDays(1).atTime(4, 14, 59)))
        assertEquals(night.plusDays(1), Dates.nightDateAt(cutoff, night.plusDays(1).atTime(4, 15)))
    }

    @Test
    fun `a repeated fall cutoff advances once at its later local occurrence`() {
        val zone = ZoneId.of("America/New_York")
        val local = LocalDateTime.of(2026, 11, 1, 1, 45)
        val first = ZonedDateTime.ofLocal(local, zone, ZoneOffset.ofHours(-4))
        val second = first.withLaterOffsetAtOverlap()

        assertEquals(LocalDate.of(2026, 10, 31), Dates.nightDateAt(90, first.toInstant().toEpochMilli(), zone))
        assertEquals(LocalDate.of(2026, 11, 1), Dates.nightDateAt(90, second.toInstant().toEpochMilli(), zone))
    }

    @Test
    fun `a cutoff inside the spring gap advances at the first valid local instant`() {
        val zone = ZoneId.of("America/New_York")
        val before = ZonedDateTime.of(2026, 3, 8, 1, 59, 59, 0, zone)
        val boundary = ZonedDateTime.of(2026, 3, 8, 3, 0, 0, 0, zone)

        assertEquals(
            LocalDate.of(2026, 3, 7),
            Dates.nightDateAt(2 * 60 + 30, before.toInstant().toEpochMilli(), zone),
        )
        assertEquals(
            LocalDate.of(2026, 3, 8),
            Dates.nightDateAt(2 * 60 + 30, boundary.toInstant().toEpochMilli(), zone),
        )
    }
}
