package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * What the driver planned to spend on a night against what the nights actually cost.
 *
 * The gas and food allowances feed the target arithmetic and were never checked against reality, so
 * a plan of $30 a night could run at $45 for months without a single screen saying so. Only nights
 * that were worked are counted, because a rest day costs nothing to drive and would flatter the
 * average. Tolls and parking are counted on the actual side only: they were never part of the plan.
 */
data class AllowanceReading(
    val weeks: Int,
    val nights: Int,
    val plannedGasCents: Long,
    val plannedFoodCents: Long,
    val actualGasCents: Long,
    val actualFoodCents: Long,
    val actualOtherCents: Long,
) {
    val plannedCents: Long get() = plannedGasCents + plannedFoodCents
    val actualCents: Long get() = actualGasCents + actualFoodCents + actualOtherCents
    val plannedPerNightCents: Long get() = if (nights <= 0) 0L else plannedCents / nights
    val actualPerNightCents: Long get() = if (nights <= 0) 0L else actualCents / nights
    val overCents: Long get() = actualCents - plannedCents
    val overPerNightCents: Long get() = actualPerNightCents - plannedPerNightCents
    val hasReading: Boolean get() = nights > 0
    val over: Boolean get() = overCents > 0L
}

object Allowances {
    /** How far back the comparison reaches: a month is long enough to show a habit, short enough to act on. */
    const val DEFAULT_WEEKS = 4

    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): AllowanceReading {
        val span = weeks.coerceIn(1, 52)
        val start = Dates.payWeekStart(today, state.settings.payoutDay).minusWeeks((span - 1).toLong())
        val end = start.plusWeeks(span.toLong()).minusDays(1)
        val worked = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            !date.isBefore(start) && !date.isAfter(end) && shift.earningsCents > 0L
        }
        // Spending is counted on every night in the window, not only the ones that earned: a night
        // out that paid nothing still cost money, and leaving it out would understate the habit the
        // card exists to show. The plan, by contrast, is only for nights that were worked.
        val inWindow = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            !date.isBefore(start) && !date.isAfter(end)
        }
        val food = inWindow.sumOf { it.foodCents }
        val other = inWindow.sumOf { it.otherCents }
        val nights = worked.size
        return AllowanceReading(
            weeks = span,
            nights = nights,
            plannedGasCents = state.settings.gasAllowanceCents * nights,
            plannedFoodCents = state.settings.foodAllowanceCents * nights,
            actualGasCents = state.spentGasBetween(start, end),
            actualFoodCents = food,
            actualOtherCents = other,
        )
    }
}
