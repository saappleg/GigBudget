package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * One gig app's next scheduled deposit.
 *
 * [pendingCents] is the only estimate: it is money already earned and not paid out yet. The landed
 * payouts below it are context (what this app usually sends), never added to the estimate — that
 * would count the same earnings twice. An [instant] line has no scheduled deposit at all.
 */
data class PlatformForecast(
    val platform: Account,
    val pendingCents: Long,
    val expectedDate: LocalDate?,
    val instant: Boolean = false,
    val historyCount: Int = 0,
    val typicalCents: Long? = null,
    val lowCents: Long? = null,
    val highCents: Long? = null,
) {
    val hasPending: Boolean get() = pendingCents > 0L
    val hasHistory: Boolean get() = historyCount > 0 && typicalCents != null

    /** Pending minus the usual payout; positive means more is waiting than usual. */
    val versusTypicalCents: Long?
        get() = if (instant || !hasPending) null else typicalCents?.let { pendingCents - it }
}

/** Every enabled app's expected next payout, plus the total still owed by weekly apps. */
data class PayoutForecastReading(
    val lines: List<PlatformForecast> = emptyList(),
    val totalPendingCents: Long = 0L,
) {
    val weeklyLines: List<PlatformForecast> get() = lines.filter { !it.instant }
    val instantLines: List<PlatformForecast> get() = lines.filter { it.instant }
    val pendingLines: List<PlatformForecast> get() = weeklyLines.filter { it.hasPending }
    val hasEstimate: Boolean get() = totalPendingCents > 0L
    val hasHistory: Boolean get() = weeklyLines.any { it.hasHistory }
    val isEmpty: Boolean get() = lines.isEmpty()

    /** All weekly platforms share the driver's payout day, so the earliest date is the next one. */
    val expectedDate: LocalDate? get() = weeklyLines.mapNotNull { it.expectedDate }.minOrNull()
}

/**
 * When the next weekly payout lands and how much is waiting for it.
 *
 * Payout cutoffs differ per platform, so this never promises an exact figure: it reads the pending
 * amount the driver already has on the books, the driver's payout weekday, and the last four landed
 * payouts for the same app as the range to compare against.
 */
object PayoutForecast {
    /** How many landed payouts give the usual-payout context. */
    const val HISTORY_COUNT = 4

    /** Context looks no further back than four pay weeks. */
    private const val HISTORY_DAYS = 28L

    /** The next payout weekday on or after [today]; the payout day itself counts as next. */
    fun nextPayoutDate(today: LocalDate, payoutDay: DayOfWeek): LocalDate =
        today.with(TemporalAdjusters.nextOrSame(payoutDay))

    fun read(state: AppState, today: LocalDate): PayoutForecastReading {
        val date = nextPayoutDate(today, state.settings.payoutDay)
        val lines = state.platforms().map { platform ->
            if (state.payoutTiming(platform) != PayoutTiming.WEEKLY) {
                PlatformForecast(
                    platform = platform,
                    pendingCents = 0L,
                    expectedDate = null,
                    instant = true,
                )
            } else {
                val recent = recentPayouts(state, platform, today)
                PlatformForecast(
                    platform = platform,
                    pendingCents = state.pendingBalance(platform).coerceAtLeast(0L),
                    expectedDate = date,
                    instant = false,
                    historyCount = recent.size,
                    typicalCents = if (recent.isEmpty()) null else recent.sumOf { it.cents } / recent.size,
                    lowCents = recent.minOfOrNull { it.cents },
                    highCents = recent.maxOfOrNull { it.cents },
                )
            }
        }
        return PayoutForecastReading(
            lines = lines,
            totalPendingCents = lines.filter { !it.instant }.sumOf { it.pendingCents },
        )
    }

    /** Landed payouts for one app inside the last four weeks, newest first, at most four. */
    private fun recentPayouts(state: AppState, platform: Account, today: LocalDate): List<Payout> {
        val earliest = today.minusDays(HISTORY_DAYS)
        return state.payouts
            .filter { payout ->
                payout.platform == platform &&
                    payout.valid &&
                    payout.day?.let { !it.isBefore(earliest) && !it.isAfter(today) } == true
            }
            .sortedByDescending { it.date }
            .take(HISTORY_COUNT)
    }
}
