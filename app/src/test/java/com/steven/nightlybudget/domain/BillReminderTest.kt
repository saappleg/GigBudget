package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The bill reminder speaks at 9:00, three days before a payment, once per payment. */
class BillReminderTest {
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2027, 1, 1)

    private fun millis(text: String): Long =
        ZonedDateTime.of(LocalDateTime.parse(text), utc).toInstant().toEpochMilli()

    private fun bill(
        id: String = "power",
        name: String = "Power",
        cents: Long = 12_000L,
        due: String = "2027-01-10",
        paidTowardCents: Long = 0L,
        closed: Boolean = false,
        paused: Boolean = false,
    ) = BudgetItem(
        id = id,
        name = name,
        amountCents = cents,
        dueDate = due,
        paidTowardCents = paidTowardCents,
        closed = closed,
        paused = paused,
    )

    private fun state(
        items: List<BudgetItem> = listOf(bill()),
        enabled: Boolean = true,
    ) = AppState(
        settings = Settings(billReminderEnabled = enabled),
        items = items,
    )

    @Test
    fun `a bill due in nine days speaks at nine three days before it`() {
        assertEquals(
            millis("2027-01-07T09:00:00"),
            BillReminder.next(state(), millis("2027-01-01T10:00:00"), null, utc),
        )
        // On the reminder morning itself the 9:00 time is still ahead, so it is not pulled early.
        assertEquals(
            millis("2027-01-07T09:00:00"),
            BillReminder.next(state(), millis("2027-01-07T07:00:00"), null, utc),
        )
    }

    @Test
    fun `turning it on inside the window speaks soon and names the gap`() {
        val now = millis("2027-01-08T10:00:00")
        assertEquals(now + BillReminder.SOON_MILLIS, BillReminder.next(state(), now, null, utc))

        val due = BillReminder.dueSoon(state(), LocalDate.of(2027, 1, 8))!!
        assertEquals("Power", due.item.name)
        assertEquals(2L, due.days)
        assertEquals(12_000L, due.amountCents)
        assertEquals("power@2027-01-10", due.key)
    }

    @Test
    fun `a handled payment is not announced twice and the next bill takes its place`() {
        val later = bill(id = "rent", name = "Rent", cents = 50_000L, due = "2027-02-01")
        val state = state(items = listOf(bill(), later))
        val handled = "power@2027-01-10"

        assertNull(BillReminder.dueSoon(state, LocalDate.of(2027, 1, 8), handled))
        assertEquals(
            millis("2027-01-29T09:00:00"),
            BillReminder.next(state, millis("2027-01-08T10:00:00"), handled, utc),
        )
        // The power bill is still unhandled, so it speaks soon while rent waits for its date.
        val now = millis("2027-01-08T10:00:00")
        assertEquals(
            now + BillReminder.SOON_MILLIS,
            BillReminder.next(state, now, "rent@2027-02-01", utc),
        )
    }

    @Test
    fun `paused closed and paid-up bills stay silent and the switch turns it off`() {
        val quiet = state(
            items = listOf(
                bill(id = "paid", paidTowardCents = 12_000L),
                bill(id = "paused", paused = true),
                bill(id = "closed", closed = true),
            ),
        )
        assertNull(BillReminder.dueSoon(quiet, LocalDate.of(2027, 1, 8)))
        assertNull(BillReminder.next(quiet, millis("2027-01-01T10:00:00"), null, utc))

        val off = state(enabled = false)
        assertNull(BillReminder.dueSoon(off, LocalDate.of(2027, 1, 8)))
        assertNull(BillReminder.next(off, millis("2027-01-01T10:00:00"), null, utc))
    }

    @Test
    fun `a part paid bill asks only for what is still owed and overdue dates are skipped`() {
        val part = bill(paidTowardCents = 4_000L)
        val due = BillReminder.dueSoon(state(items = listOf(part)), LocalDate.of(2027, 1, 10))!!
        assertEquals(8_000L, due.amountCents)
        assertEquals(0L, due.days)

        val mixed = state(items = listOf(bill(due = "2026-12-29"), bill(due = "2027-01-10")))
        assertNull(BillReminder.dueSoon(mixed, today))
        assertEquals(
            millis("2027-01-07T09:00:00"),
            BillReminder.next(mixed, millis("2027-01-01T10:00:00"), null, utc),
        )
    }
}
