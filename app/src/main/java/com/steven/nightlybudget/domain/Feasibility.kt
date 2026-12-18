package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * The rest of the week in hours.
 *
 * The pace card judges tonight and the week strip shows each night's money, but neither says the one
 * thing that decides a bad week in advance: how many hours the nights that are left have to be. A
 * week that needs 41 hours with 18 planned is already lost on Tuesday, and no amount of good pace
 * tonight changes that.
 *
 * The rate is the driver's own observed one — earnings over hours actually logged — so the reading
 * gets sharper as the log fills. With too little history it says nothing rather than inventing a
 * number from a policy floor.
 */
data class FeasibilityReading(
    /** What the remaining nights still have to earn, after money already in hand. */
    val needCents: Long,
    /** The rate this is measured at: what the last weeks actually paid per hour driven. */
    val hourlyCents: Long,
    /** Hours the remaining money asks for at that rate, rounded up: a part hour still gets driven. */
    val neededMinutes: Int,
    /** Hours the remaining nights are planned to run, at the shift length in the plan. */
    val plannedMinutes: Int,
    val nightsLeft: Int,
) {
    /** Positive when the planned nights are enough, negative when the week is already short. */
    val spareMinutes: Int get() = plannedMinutes - neededMinutes
    val short: Boolean get() = spareMinutes < 0
}

object Feasibility {
    /** Two hours of logged driving is the least that can say what an hour pays. */
    private const val MIN_EVIDENCE_MINUTES = 120

    fun read(
        state: AppState,
        target: TargetResult,
        today: LocalDate = target.today,
    ): FeasibilityReading? {
        val (evidence, hourly) = Coach.observedPerHour(state, today)
        if (evidence < MIN_EVIDENCE_MINUTES || hourly <= 0L) return null
        val nights = target.week.filter { it.isNight && !it.date.isBefore(today) }
        if (nights.isEmpty()) return null
        // Money already in hand is not hours to drive, so only the uncovered part is turned into
        // hours — the same figure the nightly number asks for.
        val need = nights.sumOf { (it.totalCents - it.coveredCents).coerceAtLeast(0L) }
        if (need <= 0L) return null
        val minutes = ((need * 60L + hourly - 1L) / hourly).toInt()
        val planned = nights.sumOf { ShiftClock.plannedMinutes(state, it.date) }
        return FeasibilityReading(
            needCents = need,
            hourlyCents = hourly,
            neededMinutes = minutes,
            plannedMinutes = planned,
            nightsLeft = nights.size,
        )
    }

    /** "46h 45m", "10h", "45m" — whole minutes, never a decimal hour. */
    fun duration(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        val hours = safe / 60
        val rest = safe % 60
        return when {
            hours == 0 -> "${rest}m"
            rest == 0 -> "${hours}h"
            else -> "${hours}h ${rest}m"
        }
    }
}
