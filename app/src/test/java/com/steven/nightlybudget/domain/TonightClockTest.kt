package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The per-hour figure is a promise about the hours that are left. It used to divide the night by its
 * whole planned length, so an hour into a twelve-hour shift it still asked for another twelve hours'
 * earning and never moved. These hold it to the clock.
 */
class TonightClockTest {

    private val monday = LocalDate.of(2026, 3, 2)
    private val now = 1_772_000_000_000L

    private fun state(
        startedAt: Long? = null,
        breakMillis: Long = 0L,
    ) = AppState(
        balances = mapOf(Account.UBER to 2_829L),
        items = listOf(
            BudgetItem("rent", "Rental", 40_000L, Dates.key(monday.plusDays(1)), Recurrence.ONE_TIME),
        ),
        settings = Settings(
            drivingDays = setOf(DayOfWeek.MONDAY),
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            shiftMinutes = 720,
        ),
        activeShiftStartedAt = startedAt,
        activeBreakMillis = breakMillis,
    )

    private fun hours(value: Long) = value * 3_600_000L

    @Test
    fun `an hour into a twelve-hour night the rate covers the eleven hours left`() {
        val number = Tonight.of(state(startedAt = now - hours(1)), monday, now = now)

        // $371.71 still to earn over 660 minutes, not over 720.
        assertEquals(60, number.workedMinutes)
        assertEquals(660, number.leftMinutes)
        assertEquals("11h left", number.leftLabel)
        assertEquals(37_171L * 60L / 660L, number.perHourCents)
        assertTrue(number.detail, number.detail.contains("11h left"))
    }

    @Test
    fun `the figure moves as the night does`() {
        val start = now - hours(1)
        val early = Tonight.of(state(startedAt = start), monday, now = now)
        val later = Tonight.of(state(startedAt = start), monday, now = now + hours(5))

        assertEquals(660, early.leftMinutes)
        assertEquals(360, later.leftMinutes)
        assertTrue(
            "${early.perHourCents} should ask for more than ${later.perHourCents}",
            early.perHourCents < later.perHourCents,
        )
    }

    @Test
    fun `breaks are not hours on the road`() {
        // Two hours on the wall, one of them parked: one hour worked, eleven left.
        val number = Tonight.of(
            state(startedAt = now - hours(2), breakMillis = hours(1)),
            monday,
            now = now,
        )

        assertEquals(60, number.workedMinutes)
        assertEquals(660, number.leftMinutes)
    }

    @Test
    fun `a night with no clock still reads over the whole shift`() {
        val number = Tonight.of(state(), monday, now = now)

        assertEquals(0, number.workedMinutes)
        assertEquals(720, number.leftMinutes)
        assertEquals("12h", number.leftLabel)
        assertEquals(37_171L * 60L / 720L, number.perHourCents)
        assertTrue(number.detail, number.detail.contains("over 12h"))
    }

    @Test
    fun `a clock past the planned shift stops promising a rate`() {
        val number = Tonight.of(state(startedAt = now - hours(13)), monday, now = now)

        assertEquals(720, number.workedMinutes)
        assertEquals(0, number.leftMinutes)
        assertEquals(0L, number.perHourCents)
        assertTrue(number.detail, number.detail.contains("past the planned 12h"))
    }
}
