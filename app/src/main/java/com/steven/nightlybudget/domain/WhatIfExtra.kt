package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What the driver's own logged hours say an hour pays, and whether there is enough of them to
 * price a change to the plan. While there is too little history the rate stays 0, so no caller can
 * show a rate the driver never earned.
 */
data class WhatIfEvidence(
    /** Minutes on the clock in the last [Coach.HISTORY_DAYS] days. */
    val minutes: Int,
    /** Nights in that window that carried minutes. */
    val nights: Int,
    /** Cents per hour, or 0 while [learning]. */
    val ratePerHourCents: Long,
) {
    val learning: Boolean get() = ratePerHourCents <= 0L

    /** What [extraMinutes] of driving would bring in at the observed rate; 0 while learning. */
    fun earningsFor(extraMinutes: Int): Long =
        if (learning || extraMinutes <= 0) 0L else extraMinutes.toLong() * ratePerHourCents / 60L
}

/** An extra driving night priced by the target engine, nothing saved. */
data class ExtraNightReading(
    val date: LocalDate,
    val baselineWeekTargetCents: Long,
    val withNightWeekTargetCents: Long,
    val baselineWeekMinutes: Int,
    val withNightWeekMinutes: Int,
    val baselineNightsLeft: Int,
    val withNightNightsLeft: Int,
    /** The shift length the added night brings; 0 when the night carries no planned hours. */
    val extraMinutes: Int,
    val evidence: WhatIfEvidence,
    /** What the driver's own rate says those extra minutes bring in; 0 while learning. */
    val expectedExtraCents: Long,
) {
    val weekTargetDeltaCents: Long get() = withNightWeekTargetCents - baselineWeekTargetCents
    val weekMinutesDelta: Int get() = withNightWeekMinutes - baselineWeekMinutes
}

/** An extra hour on each scheduled shift in the seven days ahead, priced the same way. */
data class ExtraHourReading(
    val baselineWeekTargetCents: Long,
    val withHourWeekTargetCents: Long,
    val baselineWeekMinutes: Int,
    val withHourWeekMinutes: Int,
    /** Extra minutes the plan actually gains; a shift already at the 12-hour cap gains none. */
    val extraMinutes: Int,
    /** Scheduled nights whose shift grew by an hour. */
    val nightsExtended: Int,
    val evidence: WhatIfEvidence,
    val expectedExtraCents: Long,
) {
    val weekTargetDeltaCents: Long get() = withHourWeekTargetCents - baselineWeekTargetCents
    val weekMinutesDelta: Int get() = withHourWeekMinutes - baselineWeekMinutes
}

/**
 * The two extra "what if" questions beyond adding a bill: what if I drive one more night, and what
 * if every night ran an hour longer?
 *
 * Both ask the engine that builds the nightly number to build it again with that change, so the
 * answer cannot disagree with the Plan or Tonight tabs. The money the extra time would bring in is
 * read only from the driver's own logged hours, and a driver with too little history gets a
 * learning state instead of an invented rate.
 */
object WhatIfExtra {
    const val ADDED_HOUR_MINUTES = 60

    /** Same bar the Coach uses before an observed hourly rate replaces the plan. */
    const val MIN_EVIDENCE_MINUTES = Coach.OBSERVED_MIN_MINUTES

    /** The driver's own observed hourly rate in the rolling seven-day window, or a learning state. */
    fun evidence(state: AppState, today: LocalDate): WhatIfEvidence {
        val (minutes, rate) = Coach.observedPerHour(state, today)
        val cutoff = today.minusDays(Coach.HISTORY_DAYS)
        val nights = state.shifts.count { shift ->
            val date = Dates.parse(shift.date) ?: return@count false
            shift.minutes > 0 && !date.isBefore(cutoff) && !date.isAfter(today)
        }
        val trusted = minutes >= MIN_EVIDENCE_MINUTES && rate > 0L
        return WhatIfEvidence(
            minutes = minutes,
            nights = nights,
            ratePerHourCents = if (trusted) rate else 0L,
        )
    }

    /**
     * Rest days in the next seven days that can be added with `drivenAnyway`. A usual driving day,
     * a night already added, a skipped night and a planned night off are never offered: adding
     * them would change nothing or fight a later decision the driver already made.
     */
    fun eligibleNights(state: AppState, today: LocalDate): List<LocalDate> =
        (0L..6L).map { today.plusDays(it) }.filter { date ->
            val key = Dates.key(date)
            date.dayOfWeek !in state.settings.drivingDays &&
                key !in state.drivenAnyway &&
                key !in state.skipped &&
                key !in state.timeOff
        }

    /**
     * What working one more night does to the seven days ahead and to the plan. Null when [date]
     * is not one of [eligibleNights]. [now] and [actualNow] match [TargetEngine.compute] so a bill
     * due tonight is read at the real clock time.
     */
    fun extraNight(
        state: AppState,
        today: LocalDate,
        date: LocalDate,
        now: LocalTime = LocalTime.NOON,
        actualNow: LocalDateTime = LocalDateTime.of(today, now),
    ): ExtraNightReading? {
        if (date !in eligibleNights(state, today)) return null
        val base = TargetEngine.compute(state, today, now, actualNow)
        val preview = state.copy(drivenAnyway = state.drivenAnyway + Dates.key(date))
        val after = TargetEngine.compute(preview, today, now, actualNow)
        val baseMinutes = weekMinutes(base, state, today)
        val afterMinutes = weekMinutes(after, preview, today)
        val evidence = evidence(state, today)
        val extraMinutes = (afterMinutes - baseMinutes).coerceAtLeast(0)
        return ExtraNightReading(
            date = date,
            baselineWeekTargetCents = base.nextSeven.targetCents,
            withNightWeekTargetCents = after.nextSeven.targetCents,
            baselineWeekMinutes = baseMinutes,
            withNightWeekMinutes = afterMinutes,
            baselineNightsLeft = base.nextSeven.nightsLeft,
            withNightNightsLeft = after.nextSeven.nightsLeft,
            extraMinutes = extraMinutes,
            evidence = evidence,
            expectedExtraCents = evidence.earningsFor(extraMinutes),
        )
    }

    /**
     * What one more hour on every scheduled shift in the next seven days does to the target and
     * the hours. A shift already at the 12-hour cap keeps its length. A running shift keeps the
     * length it was started with, because the clock already fixed it.
     */
    fun extraHour(
        state: AppState,
        today: LocalDate,
        now: LocalTime = LocalTime.NOON,
        actualNow: LocalDateTime = LocalDateTime.of(today, now),
    ): ExtraHourReading {
        val base = TargetEngine.compute(state, today, now, actualNow)
        val nights = base.week.filter { it.isNight && !it.date.isBefore(today) }
        var windows = state.settings.nightShiftWindows
        var extended = 0
        nights.forEach { night ->
            val window = state.settings.shiftWindowFor(night.date)
            val duration = (window.durationMinutes + ADDED_HOUR_MINUTES)
                .coerceAtMost(Coach.MAX_SHIFT_MINUTES)
            // Nothing to add when the shift is already at the cap, so leave its window alone.
            if (duration <= window.durationMinutes) return@forEach
            val next = ShiftWindow(window.startMinuteOfDay, (window.startMinuteOfDay + duration) % 1_440)
            if (next.valid) {
                windows = windows + (night.date.dayOfWeek to next)
                extended += 1
            }
        }
        val preview = if (extended == 0) state else state.copy(
            settings = state.settings.copy(nightShiftWindows = windows),
        )
        val after = if (extended == 0) base else TargetEngine.compute(preview, today, now, actualNow)
        val baseMinutes = weekMinutes(base, state, today)
        val afterMinutes = weekMinutes(after, preview, today)
        val evidence = evidence(state, today)
        val extraMinutes = (afterMinutes - baseMinutes).coerceAtLeast(0)
        return ExtraHourReading(
            baselineWeekTargetCents = base.nextSeven.targetCents,
            withHourWeekTargetCents = after.nextSeven.targetCents,
            baselineWeekMinutes = baseMinutes,
            withHourWeekMinutes = afterMinutes,
            extraMinutes = extraMinutes,
            nightsExtended = extended,
            evidence = evidence,
            expectedExtraCents = evidence.earningsFor(extraMinutes),
        )
    }

    /** Planned minutes on every night still ahead in the rolling seven-day window. */
    private fun weekMinutes(target: TargetResult, state: AppState, today: LocalDate): Int =
        target.week
            .filter { it.isNight && !it.date.isBefore(today) }
            .sumOf { ShiftClock.plannedMinutes(state, it.date) }
}
