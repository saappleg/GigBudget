package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One pay week of work reduced to the two rates the market pays in. */
data class RateWeek(
    val start: LocalDate,
    val end: LocalDate,
    val earnedCents: Long,
    val milesTenths: Int,
    val minutes: Int,
    val nights: Int,
) {
    val perMileCents: Long get() = if (milesTenths <= 0) 0L else earnedCents * 10L / milesTenths
    val perHourCents: Long get() = if (minutes <= 0) 0L else earnedCents * 60L / minutes
    val hasMiles: Boolean get() = milesTenths > 0 && earnedCents > 0L
    val hasHours: Boolean get() = minutes > 0 && earnedCents > 0L
    val isEmpty: Boolean get() = nights == 0 && earnedCents <= 0L
    val label: String get() = "${Dates.short(start)} – ${Dates.short(end)}"
}

/**
 * Whether the work is paying less than it used to.
 *
 * The app has always said what a night paid. What it could not say is whether that number is
 * getting worse: a rate that slides a few cents a mile is invisible week to week and obvious over
 * six, and it is the difference between the same effort earning the same money and the same effort
 * earning less. This reads the pay weeks in the same window the rest of the app uses and compares
 * the latest week with the weeks before it, in dollars a mile and dollars an hour.
 *
 * A week with no miles is left out of the per-mile figure rather than counted as zero, and a slide
 * is only reported when there are at least two weeks with miles behind it.
 */
data class RateTrendReading(val weeks: List<RateWeek>) {
    val readable: List<RateWeek> get() = weeks.filter { it.hasMiles }
    val hasReading: Boolean get() = readable.size >= 2
    val latest: RateWeek? get() = readable.lastOrNull()

    /** Every readable week before the latest, weighted by its own miles. */
    private val earlier: List<RateWeek> get() = readable.dropLast(1)

    private val earlierMilesTenths: Int get() = earlier.sumOf { it.milesTenths }
    private val earlierEarnedCents: Long get() = earlier.sumOf { it.earnedCents }

    val earlierPerMileCents: Long
        get() = if (earlierMilesTenths <= 0) 0L else earlierEarnedCents * 10L / earlierMilesTenths

    /** Latest week's per-mile rate less the rate of the weeks before it. Negative is a slide. */
    val slideCents: Long get() = (latest?.perMileCents ?: 0L) - earlierPerMileCents
    val falling: Boolean get() = hasReading && slideCents < 0L

    /** What the slide is worth over the latest week's own mileage, so it is money and not a ratio. */
    val weeklyImpactCents: Long
        get() {
            val last = latest ?: return 0L
            if (slideCents >= 0L) return 0L
            return (-slideCents) * last.milesTenths / 10L
        }

    val changePercent: Int
        get() = if (earlierPerMileCents <= 0L) 0 else ((slideCents * 100L) / earlierPerMileCents).toInt()

    private val hourlyWeeks: List<RateWeek> get() = weeks.filter { it.hasHours }
    val hasHourReading: Boolean get() = hourlyWeeks.size >= 2
    val latestPerHourCents: Long get() = hourlyWeeks.lastOrNull()?.perHourCents ?: 0L

    val earlierPerHourCents: Long
        get() {
            val earlierHours = hourlyWeeks.dropLast(1)
            val minutes = earlierHours.sumOf { it.minutes }
            if (minutes <= 0) return 0L
            return earlierHours.sumOf { it.earnedCents } * 60L / minutes
        }

    val hourSlideCents: Long
        get() = if (!hasHourReading) 0L else latestPerHourCents - earlierPerHourCents
}

object RateTrend {
    const val DEFAULT_WEEKS = 6

    /** The last [weeks] pay weeks, oldest first, including the one today falls in. */
    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): RateTrendReading {
        val span = weeks.coerceIn(2, 26)
        val payoutDay = state.settings.payoutDay
        val currentStart = Dates.payWeekStart(today, payoutDay)
        val starts = (span - 1 downTo 0).map { currentStart.minusWeeks(it.toLong()) }
        val buckets = starts.associateWith { mutableListOf<Shift>() }
        state.shifts.forEach { shift ->
            val date = Dates.parse(shift.date) ?: return@forEach
            buckets[Dates.payWeekStart(date, payoutDay)]?.add(shift)
        }
        val rows = starts.map { start ->
            val nights = buckets[start].orEmpty()
            RateWeek(
                start = start,
                end = start.plusDays(6),
                earnedCents = nights.sumOf { it.earningsCents },
                milesTenths = nights.sumOf { it.milesTenths },
                minutes = nights.sumOf { it.minutes },
                nights = nights.count { it.earningsCents > 0L },
            )
        }
        return RateTrendReading(rows)
    }
}
