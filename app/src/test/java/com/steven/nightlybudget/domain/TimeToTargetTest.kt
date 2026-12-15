package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeToTargetTest {
    @Test
    fun estimateUsesAvailableFaresAndExcludesBreakTime() {
        val started = 1_000_000L
        val now = started + 60L * 60_000L
        val state = activeState(
            startedAt = started,
            endAt = started + 4L * 60 * 60_000L,
            minutes = 240,
            breakMillis = 15L * 60_000L,
        ).copy(
            activity = listOf(
                MoneyActivity(
                    id = "fare",
                    recordedAtMillis = started + 20_000L,
                    description = "Uber · $50.00 fare",
                    changes = mapOf(Account.UBER to 5_000L),
                ),
            ),
        )

        val reading = TimeToTarget.read(state, remainingCents = 10_000L, nowMillis = now)

        assertEquals(6_666L, reading?.observedPerHourCents)
        assertEquals(90, reading?.minutesToTarget)
        assertEquals(now + 90L * 60_000L, reading?.estimatedAtMillis)
        assertEquals(0L, reading?.estimatedShortfallAtShiftEndCents)
    }

    @Test
    fun suppressesEstimateWithTooLittleDataOrAnActiveBreak() {
        val started = 1_000_000L
        val fare = MoneyActivity(
            id = "fare",
            recordedAtMillis = started + 10_000L,
            description = "Lyft · $20.00 fare",
            changes = mapOf(Account.LYFT to 2_000L),
        )
        val state = activeState(started, started + 3L * 60 * 60_000L, 180)
            .copy(activity = listOf(fare))

        assertNull(TimeToTarget.read(state, 5_000L, started + 20L * 60_000L))
        assertNull(
            TimeToTarget.read(
                state.copy(activeBreakStartedAt = started + 45L * 60_000L),
                5_000L,
                started + 60L * 60_000L,
            ),
        )
    }

    @Test
    fun suppressesEstimateWhenTheOnlyPayoutIsUnavailable() {
        val started = 1_000_000L
        val state = activeState(started, started + 4L * 60 * 60_000L, 240).copy(
            settings = Settings(payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY)),
            pending = mapOf(Account.UBER to 5_000L),
            activity = listOf(
                MoneyActivity(
                    id = "fare",
                    recordedAtMillis = started + 1L,
                    description = "Uber · $50.00 fare",
                    changes = mapOf(Account.UBER to 5_000L),
                ),
            ),
        )

        assertNull(TimeToTarget.read(state, 5_000L, started + 60L * 60_000L))
    }

    @Test
    fun reportsEstimatedShortfallWhenTargetWouldFallAfterShiftEnd() {
        val started = 1_000_000L
        val now = started + 2L * 60 * 60_000L
        val state = activeState(started, started + 3L * 60 * 60_000L, 180).copy(
            activity = listOf(
                MoneyActivity(
                    id = "fare",
                    recordedAtMillis = started + 1L,
                    description = "Uber · $10.00 fare",
                    changes = mapOf(Account.UBER to 1_000L),
                ),
            ),
        )

        val reading = TimeToTarget.read(state, remainingCents = 5_000L, nowMillis = now)

        assertEquals(600, reading?.minutesToTarget)
        assertEquals(60, reading?.minutesUntilShiftEnd)
        assertEquals(4_500L, reading?.estimatedShortfallAtShiftEndCents)
    }

    private fun activeState(
        startedAt: Long,
        endAt: Long,
        minutes: Int,
        breakMillis: Long = 0L,
    ): AppState = AppState(
        settings = Settings(payoutTimings = Account.GIGS.associateWith { PayoutTiming.INSTANT }),
        activeShiftStartedAt = startedAt,
        activeShiftSessionId = "session",
        activeShiftEndAtMillis = endAt,
        activeShiftMinutes = minutes,
        activeBreakMillis = breakMillis,
    )
}
