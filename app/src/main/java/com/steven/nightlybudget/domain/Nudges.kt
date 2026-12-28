package com.steven.nightlybudget.domain

import java.time.temporal.ChronoUnit
import java.time.LocalDate

/** Why the Tonight screen is asking the driver to check their balances. */
data class BalanceNudge(
    /** Days since the balances were last checked against reality; null when they never were. */
    val daysSince: Long?,
    /** Platform money waiting for a payout, which is money the nightly number cannot count. */
    val pendingCents: Long,
    /** The next payout day, when that pending money should arrive. */
    val arrivesOn: LocalDate?,
) {
    /** Pending money exists and its payout day has come and gone: ask about it by name. */
    val payoutOverdue: Boolean
        get() = pendingCents > 0L && arrivesOn != null && !arrivesOn.isAfter(LocalDate.now())
}

/**
 * The two quiet failures that cost the most: balances that have drifted away from reality, and a
 * night the driver actually worked but never logged. Both are cheap to ask about and expensive to
 * leave alone — a missed night is carried into the next week as a gap that was never real.
 */
object Nudges {
    /** A week without a check is long enough for a mistyped payout to skew every target. */
    const val STALE_DAYS = 7

    /** How far back a missing night is still worth asking about. */
    const val MISSED_NIGHT_DAYS = 3

    fun balanceCheck(state: AppState, today: LocalDate = LocalDate.now()): BalanceNudge? {
        val last = state.settings.lastReconciledMillis
        val days = if (last <= 0L) null else {
            val checked = java.time.Instant.ofEpochMilli(last)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
            ChronoUnit.DAYS.between(checked, today).coerceAtLeast(0L)
        }
        val pending = state.pendingTotal()
        val stale = days == null || days >= STALE_DAYS
        if (!stale && pending <= 0L) return null
        return BalanceNudge(
            daysSince = days,
            pendingCents = pending,
            arrivesOn = nextPendingPayoutDay(state, today),
        )
    }

    /**
     * The most recent scheduled night that was not skipped and has nothing logged against it. Only
     * looks back a few days: older than that, the driver has stopped remembering either.
     */
    fun missedNight(state: AppState, today: LocalDate = LocalDate.now()): LocalDate? {
        var cursor = today.minusDays(1)
        repeat(MISSED_NIGHT_DAYS) {
            val key = Dates.key(cursor)
            val scheduled = cursor.dayOfWeek in state.settings.drivingDays
            val skipped = key in state.skipped
            val logged = state.shifts.any { it.date == key && it.earningsCents > 0L }
            if (scheduled && !skipped && !logged) return cursor
            cursor = cursor.minusDays(1)
        }
        return null
    }

    /** The next payout day of [platform] on or after [today], following that app's own day. */
    fun nextPayoutDay(
        state: AppState,
        today: LocalDate = LocalDate.now(),
        platform: Account,
    ): LocalDate = nextDayOfWeek(today, state.settings.payoutDayFor(platform))

    /** The earliest next payout day of any weekly app, falling back to the shared pay-week day. */
    fun nextPayoutDay(state: AppState, today: LocalDate = LocalDate.now()): LocalDate =
        state.gigAccounts()
            .filter { state.payoutTiming(it) == PayoutTiming.WEEKLY }
            .map { nextPayoutDay(state, today, it) }
            .minOrNull()
            ?: nextDayOfWeek(today, state.settings.payoutDay)

    /**
     * The earliest next payout day of a weekly app that still holds pending money. Used by the
     * balance nudge, so an overdue payout is judged on the app that actually owes the money.
     */
    fun nextPendingPayoutDay(state: AppState, today: LocalDate = LocalDate.now()): LocalDate =
        state.gigAccounts()
            .filter { state.payoutTiming(it) == PayoutTiming.WEEKLY && state.pendingBalance(it) > 0L }
            .map { nextPayoutDay(state, today, it) }
            .minOrNull()
            ?: nextPayoutDay(state, today)

    /** The next [day] on or after [today]. */
    fun nextDayOfWeek(today: LocalDate, day: java.time.DayOfWeek): LocalDate {
        var cursor = today
        repeat(7) {
            if (cursor.dayOfWeek == day) return cursor
            cursor = cursor.plusDays(1)
        }
        return today
    }
}
