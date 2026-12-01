package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * A goal read against the work behind it: what the nights since it started actually kept, how many
 * of them it took, and how many more the rest would need at that rate.
 *
 * Progress is net — takings less fuel, food and the night's other costs — because money spent at the
 * pump was never available for the goal. Nothing is reserved from the accounts: a goal is a reading
 * of the same nights the rest of the app already counts, not a second envelope.
 */
data class GoalProgress(
    val goal: Goal,
    val savedCents: Long,
    val nights: Int,
    val netCents: Long,
    val perNightCents: Long,
    val remainingCents: Long,
    val daysLeft: Long?,
    val nightsAvailable: Int?,
    val nightsNeeded: Int?,
    /** What the nightly number asks of this goal, once the driver counts it. 0 when it asks nothing. */
    val askPerNightCents: Long,
) {
    val targetCents: Long get() = goal.targetCents
    val done: Boolean get() = goal.targetCents > 0L && savedCents >= goal.targetCents
    val closed: Boolean get() = goal.closed
    val progress: Float get() = Money.percent(savedCents, goal.targetCents)
    val hasRate: Boolean get() = perNightCents > 0L

    /** The date needs more nights than the schedule has before it. Null when there is nothing to judge. */
    val behind: Boolean?
        get() {
            val needed = nightsNeeded ?: return null
            val available = nightsAvailable ?: return null
            return needed > available
        }
}

object Goals {
    fun progress(goal: Goal, state: AppState, today: LocalDate): GoalProgress {
        val start = Dates.parse(goal.startedOn) ?: today
        val end = if (today.isBefore(start)) start else today
        val worked = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            !date.isBefore(start) && !date.isAfter(end) && shift.earningsCents > 0L
        }
        val earned = worked.sumOf { it.earningsCents }
        val spent = state.spentGasBetween(start, end) +
            worked.sumOf { it.foodCents + it.otherCents }
        val net = (earned - spent).coerceAtLeast(0L)
        val saved = minOf(net, goal.targetCents.coerceAtLeast(0L))
        val nights = worked.size
        val perNight = if (nights <= 0) 0L else net / nights
        val remaining = (goal.targetCents - saved).coerceAtLeast(0L)
        val needed = if (perNight > 0L && remaining > 0L) {
            ((remaining + perNight - 1) / perNight).toInt()
        } else {
            null
        }
        val due = goal.due
        val askPerNight = if (due == null || remaining <= 0L) {
            0L
        } else {
            val before = Schedule.nightsBetween(state, today, due).size
            if (before <= 0) 0L else (remaining + before - 1) / before
        }
        val daysLeft = due?.let { ChronoUnit.DAYS.between(today, it) }
        val available = if (due == null || due.isBefore(today)) {
            null
        } else {
            Schedule.nightsThrough(state, today, due).size
        }
        return GoalProgress(
            goal = goal,
            savedCents = saved,
            nights = nights,
            netCents = net,
            perNightCents = perNight,
            remainingCents = remaining,
            daysLeft = daysLeft,
            nightsAvailable = available,
            nightsNeeded = needed,
            askPerNightCents = askPerNight,
        )
    }

    fun all(state: AppState, today: LocalDate): List<GoalProgress> =
        state.goals.map { progress(it, state, today) }
}
