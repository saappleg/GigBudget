package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The reminder is the only place the app can say a bill's date out loud. Everything else is a
 * number: the night, the week, the month ahead. A due date that passes while the nightly number
 * quietly catches the shortfall up is the one way a bill gets missed without any figure looking wrong.
 */
class BillsTest {

    private val today = LocalDate.of(2026, 11, 24)

    private fun bill(id: String, name: String, cents: Long, due: String?) =
        BudgetItem(id, name, cents, due)

    @Test
    fun `the nearest date wins and an overdue bill comes first`() {
        val state = AppState(
            items = listOf(
                bill("phone", "Phone", 8_000L, "2026-11-30"),
                bill("rent", "Rent", 45_000L, "2026-11-22"),
                bill("net", "Internet", 9_000L, "2026-11-25"),
            ),
        )

        val due = Bills.nextDue(state, today)!!

        assertEquals("Rent", due.item.name)
        assertTrue(due.overdue)
        assertEquals(-2L, due.days)
        assertEquals("Rent was due 2 days ago · $450.00", due.line)
    }

    @Test
    fun `today and tomorrow are said in words`() {
        val state = AppState(
            items = listOf(
                bill("a", "Water", 3_000L, "2026-11-25"),
                bill("b", "Power", 12_000L, "2026-11-24"),
            ),
        )

        assertEquals("Power is due today · $120.00", Bills.nextDue(state, today)!!.line)
        assertEquals(
            "Water is due tomorrow · $30.00",
            Bills.nextDue(state.copy(items = state.items.filter { it.id != "b" }), today)!!.line,
        )
    }

    @Test
    fun `a paused settled or undated bill is not announced`() {
        val state = AppState(
            items = listOf(
                bill("rent", "Rent", 45_000L, "2026-11-20").copy(paused = true),
                bill("ins", "Insurance", 20_000L, "2026-11-21").copy(closed = true),
                bill("reg", "Registration", 7_000L, null),
            ),
        )

        assertNull(Bills.nextDue(state, today))
    }

    @Test
    fun `a bill further out than the notice window waits`() {
        val state = AppState(items = listOf(bill("rent", "Rent", 45_000L, "2026-11-30")))

        assertNull(Bills.nextDue(state, today))
        // Inside the window it is named by date rather than in words.
        assertEquals(
            "Rent is due Thu, Nov 26 · $450.00",
            Bills.nextDue(state.copy(items = listOf(bill("rent", "Rent", 45_000L, "2026-11-26"))), today)!!.line,
        )
    }
}
