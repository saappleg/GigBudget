package com.steven.nightlybudget.domain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** The bill calendar file carries open bill dates only and is valid iCalendar text. */
class BillCalendarTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val now = Instant.parse("2026-11-23T12:00:00Z")

    @Before
    fun useEnglish() {
        DomainText.setLocale(Locale.US)
    }

    @After
    fun restoreEnglish() {
        DomainText.setLocale(Locale.US)
    }

    private fun state(items: List<BudgetItem>) = AppState(items = items)

    @Test
    fun `open bills add their dates and a repeating bill stays inside its count and the year`() {
        val monthly = BudgetItem(
            id = "rent",
            name = "Rent",
            amountCents = 120_000L,
            dueDate = "2026-12-01",
            recurrence = Recurrence.MONTHLY,
            repeatCount = 3,
        )
        val oneTime = BudgetItem("power", "Power", 8_500L, "2026-12-10")
        val farAway = BudgetItem("far", "Far", 1_000L, "2028-01-01")

        val events = BillCalendar.events(state(listOf(monthly, oneTime, farAway)), today)

        assertEquals(
            listOf(
                "rent" to "2026-12-01",
                "power" to "2026-12-10",
                "rent" to "2027-01-01",
                "rent" to "2027-02-01",
            ),
            events.map { it.item.id to Dates.key(it.due) },
        )
        assertTrue(events.none { it.item.id == "far" })
    }

    @Test
    fun `closed paused and paid-up bills add nothing`() {
        val base = BudgetItem("b", "Bill", 8_500L, "2026-12-10")
        val quiet = state(
            listOf(
                base.copy(id = "closed", closed = true),
                base.copy(id = "paused", paused = true),
                base.copy(id = "paid", paidTowardCents = 8_500L),
            ),
        )
        assertTrue(BillCalendar.events(quiet, today).isEmpty())
    }

    @Test
    fun `the calendar file is valid text with escaped names and exclusive end dates`() {
        val bill = BudgetItem("p1", "Power; gas, water", 8_500L, "2026-12-10")

        val ics = BillCalendar.ics(state(listOf(bill)), today, now)

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertEquals(ics.count { it == '\r' }, ics.count { it == '\n' })
        assertTrue(ics.contains("DTSTART;VALUE=DATE:20261210\r\n"))
        assertTrue(ics.contains("DTEND;VALUE=DATE:20261211\r\n"))
        assertTrue(ics.contains("DTSTAMP:20261123T120000Z\r\n"))
        assertTrue(ics.contains("UID:p1-20261210@gigbudget\r\n"))
        assertTrue(ics.contains("SUMMARY:Power\\; gas\\, water due · $85.00\r\n"))
        assertTrue(ics.contains("DESCRIPTION:$85.00 is owed. From Gig Budget.\r\n"))
        assertEquals(1, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertFalse(ics.contains("\n\n"))
    }

    @Test
    fun `a weekly bill covers the whole year inside the file`() {
        val weekly = BudgetItem(
            id = "weekly",
            name = "Weekly",
            amountCents = 5_000L,
            dueDate = "2026-11-24",
            recurrence = Recurrence.WEEKLY,
        )

        val events = BillCalendar.events(state(listOf(weekly)), today)

        assertEquals(53, events.size)
        assertEquals("2027-11-23", Dates.key(events.last().due))
    }

    @Test
    fun `long summary lines fold with a leading space`() {
        val longName = "A".repeat(120)
        val ics = BillCalendar.ics(
            state(listOf(BudgetItem("l", longName, 1_000L, "2026-12-10"))),
            today,
            now,
        )
        val firstSummaryLine = ics.lines().first { it.startsWith("SUMMARY:") }
        assertTrue(firstSummaryLine.length <= 74)
        assertTrue(ics.contains("\r\n "))
    }
}
