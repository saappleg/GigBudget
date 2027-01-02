package com.steven.nightlybudget.domain

import com.steven.nightlybudget.data.BudgetRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The length of a night comes from the shift timer, not from the Settings figure. A driver who
 * starts a six-hour night must not be told what a twelve-hour one still needs per hour — and a
 * twelve-hour setting must not keep dividing a night that was started for six.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShiftLengthTest {

    private val monday = LocalDate.of(2026, 3, 2)
    private val now = LocalDateTime.of(monday, LocalTime.of(20, 0))
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun state(startedAt: Long?, plannedMinutes: Int) = AppState(
        balances = mapOf(Account.UBER to 2_829L),
        items = listOf(
            BudgetItem("rent", "Rental", 40_000L, Dates.key(monday.plusDays(1)), Recurrence.ONE_TIME),
        ),
        settings = Settings(
            drivingDays = setOf(DayOfWeek.MONDAY),
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            // The plan says twelve hours; tonight the driver started six.
            shiftMinutes = 720,
        ),
        activeShiftStartedAt = startedAt,
        activeShiftMinutes = plannedMinutes,
    )

    @Test
    fun `a six-hour night is divided into the five hours it has left`() {
        val number = Tonight.of(
            state(startedAt = now - 3_600_000L, plannedMinutes = 360),
            monday,
            now = now,
        )

        assertEquals(360, number.shiftMinutes)
        assertEquals(300, number.leftMinutes)
        assertEquals("5h left", number.leftLabel)
        assertEquals((37_171L * 60L + 299L) / 300L, number.perHourCents)
    }

    @Test
    fun `the plan's figure is used until the clock starts`() {
        val number = Tonight.of(state(startedAt = null, plannedMinutes = 360), monday, now = now)

        // The timer's length belongs to a running clock; a night not yet started reads the plan.
        assertEquals(720, number.shiftMinutes)
        assertEquals("12h", number.leftLabel)
    }

    @Test
    fun `the clock's own length wins over the plan`() {
        val running = state(startedAt = now - 60_000L, plannedMinutes = 360)
        assertEquals(360, ShiftClock.plannedMinutes(running))

        val stopped = running.copy(activeShiftStartedAt = null)
        assertEquals(720, ShiftClock.plannedMinutes(stopped))

        // A clock started before lengths were stored falls back to the plan rather than to nothing.
        assertEquals(720, ShiftClock.plannedMinutes(running.copy(activeShiftMinutes = 0)))
    }

    @Test
    fun `starting a shift keeps the length it was started with`() {
        val repo = BudgetRepository(RuntimeEnvironment.getApplication())

        repo.startShift(minutes = 360)

        assertEquals(360, repo.state.value.activeShiftMinutes)
        assertEquals(360, ShiftClock.plannedMinutes(repo.state.value))
    }

    @Test
    fun `starting a shift with nothing chosen resolves the configured clock end`() {
        val repo = BudgetRepository(RuntimeEnvironment.getApplication())

        repo.startShift()

        val startedAt = requireNotNull(repo.state.value.activeShiftStartedAt)
        val expectedEnd = ShiftSchedule.nextEndAtMillis(startedAt, repo.state.value.settings)
        assertEquals(expectedEnd, repo.state.value.activeShiftEndAtMillis)
        assertEquals(
            ShiftSchedule.minutesUntilEnd(startedAt, expectedEnd),
            repo.state.value.activeShiftMinutes,
        )
    }
}
