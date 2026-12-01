package com.steven.nightlybudget.domain

/**
 * One night, one row.
 *
 * A night can be saved from the shift dialog, imported from an earnings screenshot, or topped up a
 * fare at a time from the shade. Every one of those writes has to land on the same row: two rows for
 * one date move a platform balance twice and count the night twice in the week, so the merge lives
 * here rather than being repeated by each caller. The newest figures replace the night they belong
 * to, and the row keeps its id so an edit of the same night stays the same shift everywhere.
 */
object Shifts {
    /** The merged list plus the row the incoming shift replaced, which the caller must back out. */
    data class Merged(val shifts: List<Shift>, val replaced: Shift?)

    fun upsert(shifts: List<Shift>, shift: Shift): Merged {
        // The row is already here: an edit replaces it where it sits instead of adding a copy.
        val sameRow = shifts.firstOrNull { it.id == shift.id }
        if (sameRow != null) {
            return Merged(
                shifts.map { if (it.id == shift.id) shift else it }.sortedByDescending { it.date },
                null,
            )
        }
        val existing = shifts.firstOrNull { it.date == shift.date }
            ?: return Merged((shifts + shift).sortedByDescending { it.date }, null)
        val updated = shift.copy(id = existing.id)
        return Merged(
            shifts = shifts.map { if (it.id == existing.id) updated else it }
                .sortedByDescending { it.date },
            replaced = existing,
        )
    }
}
