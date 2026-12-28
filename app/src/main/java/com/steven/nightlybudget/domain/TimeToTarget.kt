package com.steven.nightlybudget.domain

/** A conservative, shift-local estimate based only on fare and tip entries available to spend. */
data class TimeToTargetReading(
    val observedPerHourCents: Long,
    val minutesToTarget: Int,
    val estimatedAtMillis: Long,
    val minutesUntilShiftEnd: Int,
    val estimatedShortfallAtShiftEndCents: Long,
)

object TimeToTarget {
    private const val MIN_WORKED_MINUTES = 30L

    fun read(
        state: AppState,
        remainingCents: Long,
        nowMillis: Long,
    ): TimeToTargetReading? {
        val startedAt = state.activeShiftStartedAt ?: return null
        val deadline = state.activeShiftEndAtMillis.takeIf { it > nowMillis } ?: return null
        if (remainingCents <= 0L || state.activeBreakStartedAt != null) return null

        // An opted-in pending balance can already be counted by the target engine, but it is not
        // spendable. Suppress the estimate while any weekly payout is unavailable so the estimate
        // never borrows that money's apparent progress.
        val unavailablePending = state.gigAccounts().any { account ->
            state.payoutTiming(account) == PayoutTiming.WEEKLY && state.pendingBalance(account) > 0L
        }
        if (unavailablePending) return null

        val workedMinutes = ShiftClock.workingMinutes(state, nowMillis)
        if (workedMinutes < MIN_WORKED_MINUTES) return null

        val eligibleEarnedCents = state.activity.asSequence()
            .filter { event -> event.recordedAtMillis in startedAt..nowMillis }
            .filter { event ->
                val description = event.description.lowercase()
                "fare" in description || "tip" in description || "cash ride" in description
            }
            .sumOf { event ->
                event.changes.asSequence()
                    .filter { (account, change) ->
                        change > 0L && when {
                            account == Account.CASH -> true
                            account.gig -> state.payoutTiming(account) == PayoutTiming.INSTANT
                            else -> false
                        }
                    }
                    .sumOf { it.value }
            }
        if (eligibleEarnedCents <= 0L) return null

        val observedRate = eligibleEarnedCents * 60L / workedMinutes
        if (observedRate <= 0L) return null
        val minutesToTarget = ((remainingCents * workedMinutes + eligibleEarnedCents - 1L) /
            eligibleEarnedCents)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val minutesUntilEnd = minOf(
            ShiftClock.plannedMinutes(state) - workedMinutes.toInt(),
            ((deadline - nowMillis) / 60_000L).toInt(),
        ).coerceAtLeast(0)
        val projectedAtEnd = observedRate * minutesUntilEnd / 60L
        val shortfall = (remainingCents - projectedAtEnd).coerceAtLeast(0L)

        return TimeToTargetReading(
            observedPerHourCents = observedRate,
            minutesToTarget = minutesToTarget,
            estimatedAtMillis = nowMillis + minutesToTarget * 60_000L,
            minutesUntilShiftEnd = minutesUntilEnd,
            estimatedShortfallAtShiftEndCents = shortfall,
        )
    }
}
