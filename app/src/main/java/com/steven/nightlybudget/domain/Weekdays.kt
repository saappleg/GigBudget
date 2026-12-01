package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate

/** One weekday's nights, read in the two units the work is actually sold in. */
data class DayRate(
    val day: DayOfWeek,
    val nights: Int,
    val earnedCents: Long,
    val milesTenths: Int,
    val minutes: Int,
) {
    val perMileCents: Long get() = if (milesTenths <= 0) 0L else earnedCents * 10L / milesTenths
    val perHourCents: Long get() = if (minutes <= 0) 0L else earnedCents * 60L / minutes
    val perNightCents: Long get() = if (nights <= 0) 0L else earnedCents / nights
    val hasMiles: Boolean get() = milesTenths > 0 && earnedCents > 0L
    val hasHours: Boolean get() = minutes > 0 && earnedCents > 0L
    val label: String get() = day.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
}

/**
 * Which night of the week actually pays.
 *
 * The plan already ranks the nights ahead by what a weekday usually brings in, and the coach
 * forecasts a night in dollars. Dollars alone flatter the long Saturday: a night that grosses $260
 * over 210 miles is worse work than a Tuesday that grosses $150 over 90, and only the per-mile and
 * per-hour rates say so. This reads every logged night by its weekday in those two units, so the
 * night to protect and the night to drop are both measurements.
 *
 * Only weekdays with logged nights appear, and a weekday with no miles is left out of the per-mile
 * ranking rather than counted as zero.
 */
data class WeekdayReading(val weeks: Int, val rows: List<DayRate>) {
    val rated: List<DayRate> get() = rows.filter { it.hasMiles }
    val hasReading: Boolean get() = rated.size >= 2
    val best: DayRate? get() = rated.maxByOrNull { it.perMileCents }
    val worst: DayRate? get() = rated.minByOrNull { it.perMileCents }

    /** What the best night pays a mile more than the worst, which is the choice in one figure. */
    val spreadCents: Long
        get() {
            val high = best ?: return 0L
            val low = worst ?: return 0L
            return (high.perMileCents - low.perMileCents).coerceAtLeast(0L)
        }

    val hasHourReading: Boolean get() = rows.count { it.hasHours } >= 2
    val bestPerHourCents: Long get() = rows.filter { it.hasHours }.maxOfOrNull { it.perHourCents } ?: 0L
}

object Weekdays {
    const val DEFAULT_WEEKS = 8

    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): WeekdayReading {
        val span = weeks.coerceIn(2, 52)
        val start = Dates.payWeekStart(today, state.settings.payoutDay)
            .minusWeeks((span - 1).toLong())
        val end = start.plusWeeks(span.toLong()).minusDays(1)
        val inWindow = state.shifts.mapNotNull { shift ->
            val date = Dates.parse(shift.date) ?: return@mapNotNull null
            if (date.isBefore(start) || date.isAfter(end)) return@mapNotNull null
            date to shift
        }
        val rows = DayOfWeek.entries.map { day ->
            val nights = inWindow.filter { (date, _) -> date.dayOfWeek == day }.map { it.second }
            DayRate(
                day = day,
                nights = nights.count { it.earningsCents > 0L },
                earnedCents = nights.sumOf { it.earningsCents },
                milesTenths = nights.sumOf { it.milesTenths },
                minutes = nights.sumOf { it.minutes },
            )
        }
        return WeekdayReading(weeks = span, rows = rows)
    }
}
