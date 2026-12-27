package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * A night off, priced before it is taken.
 *
 * Taking a night off is not a skip: nothing is lost, the week's bills simply have one fewer night
 * under them. The only honest way to say what that costs is to ask the engine that builds the nightly
 * number to build it again with that date planned off, which is what this does. Nothing is written.
 */
data class NightOffReading(
    val date: LocalDate,
    val isNight: Boolean,
    val baselineTonightCents: Long,
    val withoutTonightCents: Long,
    val baselineWeekCents: Long,
    val withoutWeekCents: Long,
    val baselineNightsLeft: Int,
    val withoutNightsLeft: Int,
    val baselinePerNightCents: Long,
    val withoutPerNightCents: Long,
) {
    /** What the other nights pick up, per night. */
    val extraPerNightCents: Long
        get() = (withoutPerNightCents - baselinePerNightCents).coerceAtLeast(0L)

    /** The week as a whole asks for this much more when the night is gone. */
    val extraWeekCents: Long get() = (withoutWeekCents - baselineWeekCents).coerceAtLeast(0L)

    /** True when the night is already not a night, so taking it off changes nothing. */
    val alreadyOff: Boolean get() = !isNight

    /**
     * The night can be taken without the week asking for more than it already did: the bills were
     * already spread over enough nights, or the night carried nothing.
     */
    val costsNothing: Boolean get() = isNight && extraWeekCents == 0L && extraPerNightCents == 0L
}

object NightOff {
    /**
     * [now] is fixed at midday so the answer does not change with the clock: a bill due tonight at
     * 9:30 PM is not late at midday, and a simulation should not quietly become a different one at 10.
     */
    fun read(
        state: AppState,
        today: LocalDate,
        date: LocalDate,
        now: LocalTime = LocalTime.NOON,
        actualNow: LocalDateTime = LocalDateTime.of(today, now),
    ): NightOffReading = readRange(state, today, date, date, now, actualNow)

    /**
     * The same reading for a range of nights, both ends included, taken as one decision. Dates are
     * capped at 400, the same limit the saved time-off range uses, so a mistyped year stays cheap.
     */
    fun readRange(
        state: AppState,
        today: LocalDate,
        from: LocalDate,
        to: LocalDate,
        now: LocalTime = LocalTime.NOON,
        actualNow: LocalDateTime = LocalDateTime.of(today, now),
    ): NightOffReading {
        val start = if (to.isBefore(from)) to else from
        val end = if (to.isBefore(from)) from else to
        val dates = generateSequence(start) { it.plusDays(1) }
            .take(400)
            .takeWhile { !it.isAfter(end) }
            .toList()
        val base = TargetEngine.compute(state, today, now, actualNow)
        val off = state.copy(timeOff = state.timeOff + dates.map { Dates.key(it) })
        val without = TargetEngine.compute(off, today, now, actualNow)
        return NightOffReading(
            date = start,
            isNight = dates.any { Schedule.isNight(state, it) },
            baselineTonightCents = base.totalCents,
            withoutTonightCents = without.totalCents,
            baselineWeekCents = base.weekSummary.targetCents,
            withoutWeekCents = without.weekSummary.targetCents,
            baselineNightsLeft = base.weekSummary.nightsLeft,
            withoutNightsLeft = without.weekSummary.nightsLeft,
            baselinePerNightCents = perNight(base),
            withoutPerNightCents = perNight(without),
        )
    }

    /** The week's remaining ask over the nights it has to land on, rounded up. */
    private fun perNight(target: TargetResult): Long {
        val nights = target.weekSummary.nightsLeft
        if (nights <= 0) return 0L
        return (target.weekSummary.targetCents + nights - 1) / nights
    }
}
