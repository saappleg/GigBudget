package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaceFromClockTest {

    @Test
    fun `the pace reads the clock that actually ran`() {
        // Two hours into a five-hour plan, $90 of a $300 night already covered.
        val pace = Pace.fromClock(
            targetCents = 30_000L,
            earnedCents = 9_000L,
            workedMinutes = 120L,
            plannedMinutes = 300,
        )

        assertEquals(PaceStage.DURING, pace.stage)
        assertEquals(180, pace.minutesLeft)
        assertEquals(21_000L, pace.remainingCents)
        // $210 left over three hours is $70/hr.
        assertEquals(7_000L, pace.neededPerHourCents)
        // A flat pace would have $120 by now, so the night is $30 behind.
        assertEquals(12_000L, pace.expectedByNowCents)
        assertEquals(-3_000L, pace.aheadCents)
    }

    @Test
    fun `a late start is measured from the real start, not the planned hour`() {
        // Twenty minutes in: the old reading, taken from the hour in Settings, would have called this
        // night far behind. The clock says otherwise.
        val pace = Pace.fromClock(
            targetCents = 30_000L,
            earnedCents = 2_000L,
            workedMinutes = 20L,
            plannedMinutes = 300,
        )

        assertTrue(pace.onPace)
        assertEquals(280, pace.minutesLeft)
    }

    @Test
    fun `once the plan is spent the night is over`() {
        val pace = Pace.fromClock(
            targetCents = 30_000L,
            earnedCents = 12_000L,
            workedMinutes = 360L,
            plannedMinutes = 300,
        )

        assertEquals(PaceStage.AFTER, pace.stage)
        assertEquals(0, pace.minutesLeft)
        assertEquals(0L, pace.neededPerHourCents)
    }

    @Test
    fun `a shift that has not started is still ahead`() {
        val pace = Pace.fromClock(
            targetCents = 30_000L,
            earnedCents = 0L,
            workedMinutes = 0L,
            plannedMinutes = 300,
        )

        assertEquals(PaceStage.BEFORE, pace.stage)
        assertEquals(300, pace.minutesLeft)
        assertEquals(0L, pace.expectedByNowCents)
    }
}
