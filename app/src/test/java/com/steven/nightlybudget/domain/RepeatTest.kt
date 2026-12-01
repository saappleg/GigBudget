package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The repeat schedule: a repeating bill has to show the dates it will actually land on, and it has
 * to stop where the driver told it to. These pin both halves, including the payment that follows the
 * one due now, because that is what decides whether a bill keeps asking for money.
 */
class RepeatTest {

    private val monday = LocalDate.of(2026, 3, 2)

    private fun item(
        recurrence: Recurrence = Recurrence.WEEKLY,
        due: LocalDate = monday,
        count: Int? = null,
        until: LocalDate? = null,
        paid: Int = 0,
    ) = BudgetItem(
        id = "w",
        name = "Rental",
        amountCents = 12_000L,
        dueDate = Dates.key(due),
        recurrence = recurrence,
        repeatCount = count,
        repeatUntil = until?.let { Dates.key(it) },
        repeatPaid = paid,
    )

    @Test
    fun `a weekly bill lists the coming weeks instead of one date`() {
        val schedule = Repeat.schedule(item())
        assertEquals(List(Repeat.VISIBLE) { monday.plusWeeks(it.toLong()) }, schedule.map { it.date })
        assertEquals((1..Repeat.VISIBLE).toList(), schedule.map { it.number })
        assertFalse(schedule.any { it.last })
    }

    @Test
    fun `a payment count numbers the dates and ends on the last one`() {
        val schedule = Repeat.schedule(item(count = 4, paid = 1))
        assertEquals(listOf(2, 3, 4), schedule.map { it.number })
        assertEquals(listOf(false, false, true), schedule.map { it.last })
        assertEquals(monday.plusWeeks(2), schedule.last().date)
    }

    @Test
    fun `a count limit reports how many payments are left`() {
        assertEquals(3, Repeat.remaining(item(count = 4, paid = 1)))
        assertEquals(1, Repeat.remaining(item(count = 4, paid = 3)))
        assertNull(Repeat.remaining(item()))
        assertTrue(Repeat.endsWithCurrent(item(count = 1)))
    }

    @Test
    fun `an end date stops the schedule at the last date on or before it`() {
        val schedule = Repeat.schedule(item(until = monday.plusWeeks(2)), limit = 10)
        assertEquals(
            listOf(monday, monday.plusWeeks(1), monday.plusWeeks(2)),
            schedule.map { it.date },
        )
        assertTrue(schedule.last().last)
    }

    @Test
    fun `the next date after a payment respects the count and the end date`() {
        val weekly = item(count = 3)
        assertEquals(monday.plusWeeks(1), Repeat.nextAfter(monday, weekly, paidCount = 1))
        assertNull(Repeat.nextAfter(monday, weekly, paidCount = 3))
        assertNull(
            Repeat.nextAfter(
                monday.plusWeeks(2),
                item(until = monday.plusWeeks(2)),
                paidCount = 3,
            ),
        )
    }

    @Test
    fun `a daily bill with a count of two shows both dates and ends`() {
        val schedule = Repeat.schedule(item(Recurrence.DAILY, count = 2), limit = 5)
        assertEquals(listOf(monday, monday.plusDays(1)), schedule.map { it.date })
        assertTrue(schedule.last().last)
    }

    @Test
    fun `a one-time bill has no repeat schedule`() {
        assertTrue(Repeat.schedule(item(Recurrence.ONE_TIME)).isEmpty())
        assertNull(Repeat.limitText(item(Recurrence.ONE_TIME)))
        assertEquals("Stops after Jun 1, 2026", Repeat.limitText(item(until = LocalDate.of(2026, 6, 1))))
    }
}
