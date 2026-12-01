package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * Which nights count as driving nights.
 *
 * The weekly pattern is the plan, but a week is rarely the plan: a driver takes a Sunday because a
 * concert is in town and rests a Tuesday because the car is in the shop. Both are one date, not a
 * change to every future week, so they live here beside the pattern instead of rewriting it. A date
 * the driver explicitly skipped always wins, even over a date they added, because the later decision
 * is the one they meant. A date planned off in advance is not a night for the same reason, and it is
 * kept apart from a skip so the week it was planned off does not become the next week's debt.
 */
object Schedule {
    fun isNight(state: AppState, date: LocalDate): Boolean {
        val key = Dates.key(date)
        if (key in state.skipped || key in state.timeOff) return false
        return date.dayOfWeek in state.settings.drivingDays || key in state.drivenAnyway
    }

    /** Nights from [from] (inclusive) to [until] (exclusive). */
    fun nightsBetween(state: AppState, from: LocalDate, until: LocalDate): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        var cursor = from
        while (cursor.isBefore(until)) {
            if (isNight(state, cursor)) out += cursor
            cursor = cursor.plusDays(1)
        }
        return out
    }

    /** Nights from [from] through [through], both ends included. */
    fun nightsThrough(state: AppState, from: LocalDate, through: LocalDate): List<LocalDate> =
        nightsBetween(state, from, through.plusDays(1))

    /** The next night on or after [from], or null when the pattern has no night at all. */
    fun nextNight(state: AppState, from: LocalDate, horizonDays: Int = 400): LocalDate? {
        var cursor = from
        repeat(horizonDays) {
            if (isNight(state, cursor)) return cursor
            cursor = cursor.plusDays(1)
        }
        return null
    }
}
