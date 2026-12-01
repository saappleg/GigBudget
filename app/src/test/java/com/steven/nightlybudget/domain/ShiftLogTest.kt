package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One night, one row: a second save replaces the night instead of being added beside it. */
class ShiftLogTest {

    private val night = Shift(id = "a", date = "2026-11-22", uberCents = 5_000L)
    private val earlier = Shift(id = "b", date = "2026-11-21", lyftCents = 4_000L)

    @Test
    fun `a second save for the same night replaces the row`() {
        val merged = Shifts.upsert(
            listOf(night, earlier),
            night.copy(id = "new", uberCents = 6_000L),
        )
        assertEquals(2, merged.shifts.size)
        val row = merged.shifts.first { it.date == night.date }
        assertEquals(6_000L, row.uberCents)
        // The row keeps its id, so an edit of the same night stays the same shift everywhere.
        assertEquals("a", row.id)
        assertEquals(night, merged.replaced)
    }

    @Test
    fun `a new night is added and nothing is replaced`() {
        val fresh = Shift(id = "c", date = "2026-11-23", lyftCents = 9_000L)
        val merged = Shifts.upsert(listOf(night, earlier), fresh)
        assertEquals(3, merged.shifts.size)
        assertEquals(fresh, merged.shifts.first())
        assertNull(merged.replaced)
    }

    @Test
    fun `editing a row in place is not a replacement`() {
        val merged = Shifts.upsert(listOf(night), night.copy(uberCents = 1_000L))
        assertEquals(1, merged.shifts.size)
        assertEquals(1_000L, merged.shifts.single().uberCents)
        assertNull(merged.replaced)
    }

    @Test
    fun `rows stay newest first`() {
        val merged = Shifts.upsert(listOf(earlier), night)
        assertEquals(listOf(night.date, earlier.date), merged.shifts.map { it.date })
    }
}
