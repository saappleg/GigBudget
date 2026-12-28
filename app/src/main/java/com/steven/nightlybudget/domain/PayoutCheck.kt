package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One platform's side of the payout check: what the nights recorded against what landed. */
data class PlatformPayoutReading(
    val platform: Account,
    val earnedCents: Long,
    val paidCents: Long,
    val nights: Int,
    val payouts: Int,
) {
    /** Positive when the app's own record owes more than the bank has seen. */
    val varianceCents: Long get() = earnedCents - paidCents
    val settled: Boolean get() = paidCents > 0L && varianceCents == 0L
    val shortCents: Long get() = varianceCents.coerceAtLeast(0L)
    val overCents: Long get() = (-varianceCents).coerceAtLeast(0L)
    val hasReading: Boolean get() = earnedCents > 0L || paidCents > 0L
}

data class PayoutReading(
    val start: LocalDate,
    val end: LocalDate,
    val weeks: Int,
    val rows: List<PlatformPayoutReading>,
    /** The payout entries themselves, newest first, so they can be corrected or removed. */
    val payouts: List<Payout>,
) {
    val earnedCents: Long get() = rows.sumOf { it.earnedCents }
    val paidCents: Long get() = rows.sumOf { it.paidCents }
    val varianceCents: Long get() = earnedCents - paidCents
    val hasReading: Boolean get() = earnedCents > 0L || paidCents > 0L
    val hasMismatch: Boolean get() = rows.any { it.hasReading && it.varianceCents != 0L }
    val rangeLabel: String get() = "${Dates.short(start)} – ${Dates.short(end)}"
}

/**
 * What the platforms said they paid against what the bank actually took.
 *
 * A logged night and a landed payout are two different events, and the app has only ever known the
 * first. A payout is typed in when it arrives; this reads the two against each other per platform
 * over the pay weeks, so an Uber transfer that came in $18 light is a figure on a screen instead of
 * a feeling at the end of the month. Pending platform money is not touched: this is a check, not a
 * balance.
 */
object PayoutCheck {
    const val DEFAULT_WEEKS = 4

    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): PayoutReading {
        // Every gig app in the budget can send a payout, the built-ins and the driver's own alike;
        // cash and the bank are where the money ends up.
        val platforms = state.gigAccounts()
        val span = weeks.coerceIn(1, 26)
        val currentStart = Dates.payWeekStart(today, state.settings.payoutDay)
        val start = currentStart.minusWeeks(span - 1L)
        val end = currentStart.plusDays(6)
        val inWindow = state.payouts.filter { payout ->
            val day = payout.day ?: return@filter false
            !day.isBefore(start) && !day.isAfter(end)
        }
        val rows = platforms.map { platform ->
            val shifts = state.shifts.filter { shift ->
                val day = Dates.parse(shift.date) ?: return@filter false
                !day.isBefore(start) && !day.isAfter(end) && ownCents(shift, platform) > 0L
            }
            val payouts = inWindow.filter { it.platform == platform }
            PlatformPayoutReading(
                platform = platform,
                earnedCents = shifts.sumOf { ownCents(it, platform) },
                paidCents = payouts.sumOf { it.cents },
                nights = shifts.size,
                payouts = payouts.size,
            )
        }
        return PayoutReading(
            start = start,
            end = end,
            weeks = span,
            rows = rows,
            payouts = inWindow.sortedByDescending { it.date },
        )
    }

    /** Fares and tips on one platform: what that platform's payout should be made of. */
    fun ownCents(shift: Shift, platform: Account): Long =
        shift.earningsFor(platform) + shift.tipsFor(platform)
}
