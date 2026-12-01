package com.steven.nightlybudget.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The week statement is the settle-up arithmetic written down, so the sums have to agree. */
class StatementTest {

    private val monday = LocalDate.of(2026, 11, 16)

    private fun shift(date: LocalDate, cents: Long, minutes: Int) = Shift(
        id = Dates.key(date),
        date = Dates.key(date),
        uberCents = cents,
        minutes = minutes,
    )

    private val state = AppState(
        shifts = listOf(
            shift(monday, 15_000L, 300),
            shift(monday.plusDays(1), 21_000L, 360),
            shift(monday.plusDays(7), 9_000L, 120), // next week: must not appear
        ),
    )

    private val close = WeekClose(
        start = monday,
        end = monday.plusDays(6),
        today = monday.plusDays(3),
        targetCents = 40_000L,
        earnedCents = 36_000L,
        spentCents = 6_000L,
        nightsWorked = 2,
        nightsPlanned = 4,
        carryCents = 0L,
        nextWeekCents = 42_000L,
        nextWeekNights = 4,
    )

    private val text = Statement.week(state, close)

    @Test
    fun `the week's own arithmetic is on the page`() {
        assertTrue(text.contains("Asked for"))
        assertTrue(text.contains("$400.00"))
        assertTrue(text.contains("$360.00"))
        assertTrue(text.contains("$300.00")) // net
        assertTrue(text.contains("Short of target  $100.00"))
        assertTrue(text.contains("Next week asks $420.00 over 4 nights."))
    }

    @Test
    fun `only the nights inside the week are listed`() {
        assertTrue(text.contains("Mon, Nov 16"))
        assertTrue(text.contains("Tue, Nov 17"))
        assertTrue(!text.contains("Mon, Nov 23"))
        assertTrue(text.contains("11h 00m"))
        // 36,000 over 660 minutes.
        assertTrue(text.contains("$32.72"))
    }

    @Test
    fun `an empty week still produces a readable statement`() {
        val empty = Statement.week(AppState(), close.copy(earnedCents = 0L, spentCents = 0L, nightsWorked = 0))
        assertTrue(empty.contains("None logged."))
        assertTrue(empty.contains("Gig Budget · week statement"))
    }
}
