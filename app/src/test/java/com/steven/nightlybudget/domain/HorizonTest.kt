package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The month ahead: every occurrence in date order with a running total. */
class HorizonTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun item(
        id: String,
        name: String,
        cents: Long,
        due: LocalDate,
        recurrence: Recurrence,
        paused: Boolean = false,
    ) = BudgetItem(
        id = id,
        name = name,
        amountCents = cents,
        dueDate = Dates.key(due),
        recurrence = recurrence,
        paused = paused,
    )

    private val weekly = item("w", "Storage", 2_000, today, Recurrence.WEEKLY)
    private val monthly = item("m", "Insurance", 5_000, today.plusDays(3), Recurrence.MONTHLY)

    @Test
    fun `every occurrence in the month is listed with a running total`() {
        val reading = Horizon.read(AppState(items = listOf(weekly, monthly)), today)
        assertEquals(6, reading.rows.size)
        assertEquals(today, reading.rows.first().date)
        assertEquals(2_000L, reading.rows.first().runningCents)
        assertEquals(5_000L, reading.rows[1].cents)
        assertEquals(7_000L, reading.rows[1].runningCents)
        assertEquals(15_000L, reading.totalCents)
        assertEquals(15_000L, reading.rows.last().runningCents)
    }

    @Test
    fun `rows are grouped into seven-day blocks from today`() {
        val reading = Horizon.read(AppState(items = listOf(weekly, monthly)), today)
        assertEquals("The next 7 days", reading.weeks.first().label)
        assertEquals(2, reading.weeks.first().rows.size)
        assertEquals(7_000L, reading.weeks.first().cents)
    }

    @Test
    fun `a paused bill is not in the month`() {
        val paused = item("p", "Gym", 3_000, today.plusDays(1), Recurrence.WEEKLY, paused = true)
        val reading = Horizon.read(AppState(items = listOf(paused)), today)
        assertTrue(reading.isEmpty)
    }

    @Test
    fun `an empty month reads as empty rather than zero`() {
        val reading = Horizon.read(AppState(), today)
        assertTrue(reading.isEmpty)
        assertEquals(0L, reading.totalCents)
    }

    @Test
    fun `the next payment is the first one on the list`() {
        val reading = Horizon.read(AppState(items = listOf(weekly, monthly)), today)
        assertEquals("Storage", reading.next?.name)
        assertEquals(today, reading.next?.date)
    }
}
