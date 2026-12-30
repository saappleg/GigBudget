package com.steven.nightlybudget.domain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** The weekly summary fires at 10:00 on the payout day and adds up the pay week that ended. */
class WeeklyRecapTest {
    private val utc = ZoneId.of("UTC")
    private val monday = LocalDate.of(2026, 11, 23) // payout day

    @Before
    fun useEnglish() {
        DomainText.setLocale(Locale.US)
    }

    @After
    fun restoreEnglish() {
        DomainText.setLocale(Locale.US)
    }

    private fun millis(text: String): Long =
        ZonedDateTime.of(LocalDateTime.parse(text), utc).toInstant().toEpochMilli()

    private fun settings(enabled: Boolean = true) = Settings(
        payoutDay = DayOfWeek.MONDAY,
        weeklyRecapEnabled = enabled,
    )

    @Test
    fun `the summary speaks at ten on the payout day and re-arms for the next one`() {
        val settings = settings()
        assertEquals(
            millis("2026-11-23T10:00:00"),
            WeeklyRecap.next(settings, millis("2026-11-23T09:00:00"), utc),
        )
        assertEquals(
            millis("2026-11-30T10:00:00"),
            WeeklyRecap.next(settings, millis("2026-11-23T11:00:00"), utc),
        )
        assertEquals(
            millis("2026-11-30T10:00:00"),
            WeeklyRecap.next(settings, millis("2026-11-25T08:00:00"), utc),
        )
        assertNull(WeeklyRecap.next(settings(enabled = false), millis("2026-11-23T09:00:00"), utc))
    }

    @Test
    fun `the finished pay week is added up from the logged nights only`() {
        val state = AppState(
            settings = settings(),
            shifts = listOf(
                Shift(
                    "a",
                    "2026-11-16",
                    uberCents = 20_000L,
                    uberTipsCents = 1_000L,
                    minutes = 300,
                    gasCents = 2_500L,
                ),
                Shift(
                    "b",
                    "2026-11-22",
                    lyftCents = 30_000L,
                    minutes = 240,
                    otherCents = 1_000L,
                ),
                // Today is the payout day and belongs to the new week, not the finished one.
                Shift("c", "2026-11-23", uberCents = 99_000L, minutes = 300),
                // The week before last is not part of this summary either.
                Shift("old", "2026-11-15", uberCents = 77_000L, minutes = 300),
            ),
        )

        assertEquals(
            LocalDate.of(2026, 11, 16) to LocalDate.of(2026, 11, 22),
            WeeklyRecap.weekEndingBefore(state.settings, monday),
        )
        val reading = WeeklyRecap.read(state, monday)
        assertEquals(LocalDate.of(2026, 11, 16), reading.start)
        assertEquals(LocalDate.of(2026, 11, 22), reading.end)
        assertEquals(2, reading.nights)
        assertEquals(51_000L, reading.earnedCents)
        assertEquals(540, reading.minutes)
        assertEquals(3_500L, reading.spentCents)
        assertEquals(51_000L * 60L / 540L, reading.perHourCents)
        assertTrue(reading.hasData)
    }

    @Test
    fun `a cost-only row is spending on the week and never a night`() {
        val state = AppState(
            settings = settings(),
            shifts = listOf(
                Shift("meal", "2026-11-20", foodCents = 1_200L),
                Shift("fuel", "2026-11-21", gasCents = 3_000L),
            ),
        )

        val reading = WeeklyRecap.read(state, monday)
        assertFalse(reading.hasData)
        assertEquals(0, reading.nights)
        assertEquals(0L, reading.earnedCents)
        assertEquals(4_200L, reading.spentCents)
    }

    @Test
    fun `a week with no nights reads as empty and a delayed summary keeps the same week`() {
        val state = AppState(settings = settings())
        val reading = WeeklyRecap.read(state, monday)
        assertFalse(reading.hasData)
        assertEquals(0, reading.nights)
        assertEquals(0L, reading.perHourCents)

        val tuesday = LocalDate.of(2026, 11, 24)
        assertEquals(
            WeeklyRecap.weekEndingBefore(state.settings, monday),
            WeeklyRecap.weekEndingBefore(state.settings, tuesday),
        )
    }
}
