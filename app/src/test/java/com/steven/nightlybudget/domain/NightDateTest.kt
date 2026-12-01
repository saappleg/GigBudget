package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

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
}
