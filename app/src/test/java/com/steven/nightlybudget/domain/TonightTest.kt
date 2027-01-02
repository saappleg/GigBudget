package com.steven.nightlybudget.domain

import com.steven.nightlybudget.reminders.ShadeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * One number, many surfaces. Both bugs reported against the shade were two surfaces disagreeing
 * about the same night, so these pin the agreement rather than either formula on its own.
 */
class TonightTest {

    private val monday = LocalDate.of(2026, 3, 2)

    private fun state(
        balances: Map<Account, Long> = mapOf(Account.UBER to 2_829L),
        pending: Map<Account, Long> = emptyMap(),
        pendingEnabled: Boolean = false,
    ) = AppState(
        balances = balances,
        pending = pending,
        items = listOf(
            BudgetItem("rent", "Rental", 40_000L, Dates.key(monday.plusDays(1)), Recurrence.ONE_TIME),
        ),
        settings = Settings(
            drivingDays = setOf(DayOfWeek.MONDAY),
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            shiftMinutes = 720,
            pendingEnabled = pendingEnabled,
        ),
    )

    @Test
    fun `the number is the target minus the money already on hand`() {
        val number = Tonight.of(state(), monday)
        assertEquals(40_000L, number.targetCents)
        assertEquals(2_829L, number.coveredCents)
        assertEquals(37_171L, number.remainingCents)
        assertEquals(number.targetCents - number.coveredCents, number.remainingCents)
    }

    @Test
    fun `the shade quotes the one number`() {
        val number = Tonight.of(state(), monday)
        val shade = ShadeText.of(state(), monday)
        assertEquals(number.title, shade.title)
        assertEquals(number.detail, shade.body)
        assertEquals(number.split, shade.subtext)
        assertTrue(shade.title.contains(Money.format(number.remainingCents)))
    }

    @Test
    fun `the pace card cannot disagree with the shade any more`() {
        val number = Tonight.of(state(), monday)
        // The pace is fed what is covered so far, so its own "remaining" is the shade's figure.
        val pace = Pace.compute(
            targetCents = number.targetCents,
            earnedCents = number.coveredCents,
            startHour = 18,
            shiftMinutes = 720,
            // At the start of the shift both hourly figures are the same whole-shift average.
            now = LocalTime.of(18, 0),
            earlyHourCutoff = 4,
        )
        assertEquals(number.remainingCents, pace.remainingCents)
        assertEquals(number.perHourCents, pace.neededPerHourCents)
    }

    @Test
    fun `covered money makes tonight covered on every surface`() {
        val rich = state(balances = mapOf(Account.UBER to 90_000L))
        val number = Tonight.of(rich, monday)
        assertEquals(0L, number.remainingCents)
        assertTrue(number.covered)
        assertEquals("Tonight is covered", ShadeText.of(rich, monday).title)
    }

    @Test
    fun `the home target advances to the next scheduled night and spends tonight coverage once`() {
        val document = AppState(
            balances = mapOf(Account.UBER to 15_000L),
            shifts = listOf(
                Shift(id = "tonight", date = Dates.key(monday), uberCents = 15_000L),
            ),
            settings = Settings(
                drivingDays = setOf(DayOfWeek.MONDAY),
                gasAllowanceCents = 10_000L,
                foodAllowanceCents = 0L,
            ),
        )

        val current = Tonight.of(document, monday)
        val displayed = Tonight.display(document, monday)

        assertEquals(10_000L, current.targetCents)
        assertEquals(0L, current.remainingCents)
        assertEquals(monday.plusDays(7), displayed.targetDate)
        assertEquals(10_000L, displayed.targetCents)
        assertEquals(5_000L, displayed.coveredCents)
        assertEquals(5_000L, displayed.remainingCents)
        assertEquals(15_000L, current.coveredCents + displayed.coveredCents)
        assertEquals(15_000L, displayed.earnedCents)
        assertEquals("$50.00 to go for ${Dates.short(monday.plusDays(7))}", displayed.title)
        assertTrue(displayed.detail.contains("$50.00 of $100.00 covered"))
        assertTrue(displayed.detail.contains("$150.00 earned tonight"))
    }

    @Test
    fun `an incomplete current target stays focused on tonight`() {
        val document = AppState(
            balances = mapOf(Account.UBER to 9_999L),
            settings = Settings(
                drivingDays = setOf(DayOfWeek.MONDAY),
                gasAllowanceCents = 10_000L,
                foodAllowanceCents = 0L,
            ),
        )

        val displayed = Tonight.display(document, monday)

        assertEquals(monday, displayed.targetDate)
        assertEquals(1L, displayed.remainingCents)
        assertEquals("$0.01 to go tonight", displayed.title)
    }

    @Test
    fun `the home stays on the overdue bill until it is marked paid`() {
        val document = AppState(
            balances = mapOf(Account.CASH to 8_000L),
            items = listOf(
                BudgetItem("late", "Late bill", 4_200L, Dates.key(monday.minusDays(2))),
                BudgetItem("future", "Future bill", 6_000L, Dates.key(monday.plusDays(2))),
            ),
            settings = Settings(
                drivingDays = DayOfWeek.entries.toSet(),
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
            ),
        )
        val now = monday.atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val current = Tonight.of(document, monday, now = now)
        val displayed = Tonight.display(document, monday, now = now)

        assertEquals(7_200L, current.targetCents)
        assertEquals(0L, current.remainingCents)
        assertEquals(monday, displayed.targetDate)
        assertEquals(7_200L, displayed.targetCents)
        assertEquals(7_200L, displayed.coveredCents)
        assertEquals(0L, displayed.remainingCents)
        assertFalse(document.items.first().closed)

        val paid = document.copy(
            balances = mapOf(Account.CASH to 3_800L),
            items = listOf(document.items.first().copy(closed = true), document.items[1]),
        )
        assertEquals(monday.plusDays(1), Tonight.display(paid, monday, now = now).targetDate)
    }

    @Test
    fun `pending money only counts when it is switched on`() {
        val off = state(pending = mapOf(Account.UBER to 1_000L), pendingEnabled = false)
        val on = state(pending = mapOf(Account.UBER to 1_000L), pendingEnabled = true)
        assertEquals(0L, off.pendingTotal())
        assertEquals(2_829L, off.unassigned())
        assertEquals(1_000L, on.pendingTotal())
        assertEquals(1_829L, on.unassigned())
        assertEquals(1_000L, Tonight.of(on, monday).pendingCents)
        assertFalse(Tonight.of(off, monday).pendingCents > 0L)
    }

    @Test
    fun `a bill with a due time reads as due at that time`() {
        val item = BudgetItem(
            "car",
            "Car payment",
            30_000L,
            Dates.key(monday.plusDays(1)),
            dueTime = "21:30",
        )
        assertEquals("Tue, Mar 3 at 9:30 PM", item.dueLabel)
        assertEquals(LocalTime.of(21, 30), item.dueClock)
        val eleven = monday.plusDays(1).atTime(23, 0)
        val eight = monday.plusDays(1).atTime(20, 0)
        assertTrue(item.lateSince(eleven) != null)
        assertFalse(item.lateSince(eight) != null)
    }
}
