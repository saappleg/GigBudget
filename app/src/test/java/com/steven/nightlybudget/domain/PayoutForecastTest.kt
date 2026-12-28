package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PayoutForecastTest {

    private val today = LocalDate.of(2026, 12, 23)

    private fun state(
        pending: Map<Account, Long> = emptyMap(),
        payouts: List<Payout> = emptyList(),
        timings: Map<Account, PayoutTiming> = mapOf(Account.UBER to PayoutTiming.WEEKLY),
        enabled: Set<Account> = setOf(Account.UBER, Account.LYFT),
        payoutDay: java.time.DayOfWeek = java.time.DayOfWeek.MONDAY,
    ) = AppState(
        pending = pending,
        payouts = payouts,
        settings = Settings(
            payoutDay = payoutDay,
            payoutTimings = timings,
            enabledPlatforms = enabled,
        ),
    )

    @Test
    fun payoutDayItselfCountsAsTheNextDeposit() {
        assertEquals(today, PayoutForecast.nextPayoutDate(today, today.dayOfWeek))
        assertEquals(today.plusDays(1), PayoutForecast.nextPayoutDate(today, today.plusDays(1).dayOfWeek))
        assertEquals(today.plusDays(6), PayoutForecast.nextPayoutDate(today, today.minusDays(1).dayOfWeek))
    }

    @Test
    fun weeklyPendingGetsTheNextPayoutDate() {
        val forecast = PayoutForecast.read(
            state(pending = mapOf(Account.UBER to 42_500L)),
            today,
        )
        val uber = forecast.lines.first { it.platform == Account.UBER }
        assertFalse(uber.instant)
        assertEquals(42_500L, uber.pendingCents)
        assertEquals(PayoutForecast.nextPayoutDate(today, java.time.DayOfWeek.MONDAY), uber.expectedDate)
        assertTrue(forecast.hasEstimate)
        assertEquals(42_500L, forecast.totalPendingCents)
    }

    @Test
    fun instantPlatformHasNoEstimateAndIsNotInTheTotal() {
        val forecast = PayoutForecast.read(
            state(
                pending = mapOf(Account.UBER to 30_000L, Account.LYFT to 99_000L),
                timings = mapOf(Account.UBER to PayoutTiming.WEEKLY, Account.LYFT to PayoutTiming.INSTANT),
            ),
            today,
        )
        val lyft = forecast.lines.first { it.platform == Account.LYFT }
        assertTrue(lyft.instant)
        assertNull(lyft.expectedDate)
        assertEquals(0L, lyft.pendingCents)
        assertEquals(listOf(lyft), forecast.instantLines)
        assertEquals(listOf(Account.UBER), forecast.pendingLines.map { it.platform })
        assertEquals(30_000L, forecast.totalPendingCents)
    }

    @Test
    fun historyIsContextOnlyAndNeverAddedToTheEstimate() {
        val payouts = listOf(
            Payout("a", Dates.key(today.minusDays(2)), Account.UBER, 50_000L),
            Payout("b", Dates.key(today.minusDays(9)), Account.UBER, 30_000L),
            Payout("c", Dates.key(today.minusDays(16)), Account.UBER, 45_000L),
            Payout("d", Dates.key(today.minusDays(23)), Account.UBER, 35_000L),
            // Older than four weeks: outside the context window.
            Payout("old", Dates.key(today.minusDays(40)), Account.UBER, 90_000L),
            // A payout dated after today has not landed yet.
            Payout("future", Dates.key(today.plusDays(3)), Account.UBER, 70_000L),
            // Another app's payout is not this app's context.
            Payout("lyft", Dates.key(today.minusDays(2)), Account.LYFT, 12_000L),
        )
        val forecast = PayoutForecast.read(
            state(pending = mapOf(Account.UBER to 40_000L), payouts = payouts),
            today,
        )
        val uber = forecast.lines.first { it.platform == Account.UBER }
        assertEquals(40_000L, uber.typicalCents)
        assertEquals(30_000L, uber.lowCents)
        assertEquals(50_000L, uber.highCents)
        assertEquals(4, uber.historyCount)
        assertEquals(0L, uber.versusTypicalCents)
        assertEquals(40_000L, forecast.totalPendingCents)
        assertTrue(forecast.hasHistory)
    }

    @Test
    fun onlyTheLatestFourPayoutsAreRead() {
        val payouts = (1..6).map { week ->
            Payout("p$week", Dates.key(today.minusDays(week.toLong())), Account.UBER, week * 10_000L)
        }
        val forecast = PayoutForecast.read(state(payouts = payouts), today)
        val uber = forecast.lines.first { it.platform == Account.UBER }
        assertEquals(4, uber.historyCount)
        // Latest four are 1, 2, 3 and 4 days old: 10k, 20k, 30k, 40k.
        assertEquals(25_000L, uber.typicalCents)
        assertEquals(10_000L, uber.lowCents)
        assertEquals(40_000L, uber.highCents)
        assertFalse(uber.hasPending)
        assertNull(uber.versusTypicalCents)
    }

    @Test
    fun noPendingStillShowsHistoryButNoEstimate() {
        val forecast = PayoutForecast.read(
            state(payouts = listOf(Payout("a", Dates.key(today.minusDays(3)), Account.UBER, 61_000L))),
            today,
        )
        assertFalse(forecast.hasEstimate)
        assertEquals(0L, forecast.totalPendingCents)
        assertTrue(forecast.pendingLines.isEmpty())
        val uber = forecast.lines.first { it.platform == Account.UBER }
        assertEquals(61_000L, uber.typicalCents)
        assertEquals(1, uber.historyCount)
    }

    @Test
    fun emptyWhenNoPlatformIsEnabled() {
        val forecast = PayoutForecast.read(state(enabled = emptySet()), today)
        assertTrue(forecast.isEmpty)
        assertFalse(forecast.hasEstimate)
        assertFalse(forecast.hasHistory)
        assertEquals(0L, forecast.totalPendingCents)
    }

    @Test
    fun totalAddsOnlyWeeklyPending() {
        val forecast = PayoutForecast.read(
            state(
                pending = mapOf(Account.UBER to 25_000L, Account.LYFT to 10_000L),
                timings = mapOf(Account.UBER to PayoutTiming.WEEKLY, Account.LYFT to PayoutTiming.WEEKLY),
                enabled = setOf(Account.UBER, Account.LYFT),
            ),
            today,
        )
        assertEquals(35_000L, forecast.totalPendingCents)
        assertEquals(2, forecast.pendingLines.size)
    }
}
