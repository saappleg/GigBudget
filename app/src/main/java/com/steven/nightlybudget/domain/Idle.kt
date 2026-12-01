package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One night read as time on the clock against time actually on a trip. */
data class IdleNight(
    val date: LocalDate,
    val onlineMinutes: Int,
    val tripMinutes: Int,
    val earnedCents: Long,
) {
    val idleMinutes: Int get() = (onlineMinutes - tripMinutes).coerceAtLeast(0)
}

/**
 * What the waiting cost.
 *
 * A night has two hourly rates and the app has only ever shown one: what the hours paid, and what
 * the hours *on a trip* paid. The gap between them is the price of sitting in a car with the app on
 * — the dead time between pings that no screen ever charged for. Over a month it is often the
 * largest single number a driver could change, because it is changed by when and where they wait,
 * not by driving harder.
 *
 * Only nights that carry both their hours and their offers can be read, and a night whose accepted
 * offers add up to more minutes than the clock ran is left out rather than clamped: that is an
 * incomplete log, not a 100% engaged night.
 */
data class IdleReading(
    val weeks: Int,
    val nights: List<IdleNight>,
    /** Nights skipped because the offers claimed more minutes than the clock ran. */
    val unmeasurableNights: Int,
) {
    val onlineMinutes: Int get() = nights.sumOf { it.onlineMinutes }
    val tripMinutes: Int get() = nights.sumOf { it.tripMinutes }
    val earnedCents: Long get() = nights.sumOf { it.earnedCents }
    val idleMinutes: Int get() = (onlineMinutes - tripMinutes).coerceAtLeast(0)

    /** Share of the time on the clock that was on a trip. */
    val engagedShare: Float
        get() = if (onlineMinutes <= 0) 0f else (tripMinutes.toFloat() / onlineMinutes).coerceIn(0f, 1f)

    val onlinePerHourCents: Long
        get() = if (onlineMinutes <= 0) 0L else earnedCents * 60L / onlineMinutes

    val tripPerHourCents: Long
        get() = if (tripMinutes <= 0) 0L else earnedCents * 60L / tripMinutes

    /** What an hour of waiting dilutes the night by: the trip rate less the online rate. */
    val waitingPerHourCents: Long get() = (tripPerHourCents - onlinePerHourCents).coerceAtLeast(0L)

    val hasReading: Boolean get() = nights.isNotEmpty() && onlineMinutes > 0 && tripMinutes > 0
    val measurableNights: Int get() = nights.size

    /** "12h 30m" of time that paid nothing, or null when there is none to name. */
    val idleLabel: String?
        get() = when {
            idleMinutes <= 0 -> null
            idleMinutes < 60 -> "${idleMinutes}m"
            else -> "${idleMinutes / 60}h ${(idleMinutes % 60).toString().padStart(2, '0')}m"
        }
}

object Idle {
    const val DEFAULT_WEEKS = 4

    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): IdleReading {
        val span = weeks.coerceIn(1, 26)
        val start = Dates.payWeekStart(today, state.settings.payoutDay)
            .minusWeeks((span - 1).toLong())
        val end = start.plusWeeks(span.toLong()).minusDays(1)
        // Offers are stored against the night they came in, which is the same key a shift carries.
        val acceptedByDate = state.offers.filter { it.accepted }.groupBy { it.date }
        var unmeasurable = 0
        val nights = state.shifts.mapNotNull { shift ->
            val date = Dates.parse(shift.date) ?: return@mapNotNull null
            if (date.isBefore(start) || date.isAfter(end)) return@mapNotNull null
            if (shift.minutes <= 0) return@mapNotNull null
            val trips = acceptedByDate[shift.date].orEmpty().sumOf { it.minutes }
            // No offers logged that night means the waiting cannot be separated from the work.
            if (trips <= 0) return@mapNotNull null
            if (trips > shift.minutes) {
                unmeasurable++
                return@mapNotNull null
            }
            IdleNight(
                date = date,
                onlineMinutes = shift.minutes,
                tripMinutes = trips,
                earnedCents = shift.earningsCents,
            )
        }.sortedBy { it.date }
        return IdleReading(weeks = span, nights = nights, unmeasurableNights = unmeasurable)
    }
}
