package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveOfferFloorTest {
    private val started = 1_000_000L
    private val minute = 60_000L

    /** A running five-hour session that began at [started], with the driver's saved $22/hr floor. */
    private fun running(
        endAt: Long = started + 300 * minute,
        minutes: Int = 300,
        bankedBreak: Long = 0L,
        breakStartedAt: Long? = null,
        minPerHourCents: Long = 2_200L,
    ): AppState = AppState(
        activeShiftStartedAt = started,
        activeShiftSessionId = "session",
        activeShiftEndAtMillis = endAt,
        activeShiftMinutes = minutes,
        activeBreakMillis = bankedBreak,
        activeBreakStartedAt = breakStartedAt,
        settings = Settings(minPerHourCents = minPerHourCents),
    )

    @Test
    fun `a stopped clock has no live floor`() {
        val state = AppState(settings = Settings(minPerHourCents = 2_200L))

        assertNull(LiveOfferFloor.read(state, remainingCents = 9_300L, nowMillis = started))
    }

    @Test
    fun `a covered target has no live floor`() {
        val state = running()
        val now = started + 120 * minute

        assertNull(LiveOfferFloor.read(state, remainingCents = 0L, nowMillis = now))
        assertNull(LiveOfferFloor.read(state, remainingCents = -500L, nowMillis = now))
    }

    @Test
    fun `a running shift divides what is left by the working time left`() {
        val now = started + 120 * minute
        val floor = LiveOfferFloor.read(running(), remainingCents = 9_300L, nowMillis = now)!!

        assertEquals(9_300L, floor.remainingCents)
        assertEquals(180, floor.minutesLeft)
        // $93 over the 3 hours left is $31/hr.
        assertEquals(3_100L, floor.perHourCents)
        assertEquals("Live floor $31.00/hr · $93.00 left ÷ 3h 00m left", floor.label)
    }

    @Test
    fun `the floor rounds up so the night never lands short`() {
        val now = started + 120 * minute
        val remaining = 10_000L
        val floor = LiveOfferFloor.read(running(), remainingCents = remaining, nowMillis = now)!!

        // $100 over 180 minutes is 3333.33 cents an hour; the floor asks for 3334.
        assertEquals(3_334L, floor.perHourCents)
        assertEquals(180, floor.minutesLeft)
        assertTrue(floor.perHourCents * floor.minutesLeft >= remaining * 60L)
    }

    @Test
    fun `no floor once the real end or the planned shift is reached`() {
        val endAt = started + 300 * minute
        // One minute before the stored end there is still one working minute to read.
        assertEquals(
            1,
            LiveOfferFloor.read(running(), remainingCents = 9_300L, nowMillis = endAt - minute)?.minutesLeft,
        )
        assertNull(LiveOfferFloor.read(running(), remainingCents = 9_300L, nowMillis = endAt))
        assertNull(LiveOfferFloor.read(running(), remainingCents = 9_300L, nowMillis = endAt + minute))
        // A clock that stored no end still stops at its planned length.
        val noEnd = running(endAt = 0L, minutes = 60)
        assertNull(LiveOfferFloor.read(noEnd, remainingCents = 9_300L, nowMillis = started + 60 * minute))
    }

    @Test
    fun `breaks are not working time, so parked minutes stay in the hours left`() {
        val now = started + 120 * minute
        // Two hours on the wall with 30 of them banked as a break: 90 worked, 210 left.
        val banked = LiveOfferFloor.read(
            running(bankedBreak = 30 * minute),
            remainingCents = 9_300L,
            nowMillis = now,
        )!!
        assertEquals(210, banked.minutesLeft)
        assertEquals((9_300L * 60L + 209L) / 210L, banked.perHourCents)

        // A break still running is removed while it runs: 15 of the 120 minutes parked.
        val onBreak = LiveOfferFloor.read(
            running(breakStartedAt = now - 15 * minute),
            remainingCents = 9_300L,
            nowMillis = now,
        )!!
        assertEquals(195, onBreak.minutesLeft)
        assertTrue(onBreak.minutesLeft > 180)
    }

    @Test
    fun `a running session without a stored length falls back to the shift window`() {
        // A clock started without a stored duration or end reads the Settings window (5 hours).
        val state = AppState(
            activeShiftStartedAt = started,
            settings = Settings(shiftMinutes = 300, minPerHourCents = 2_200L),
        )
        val floor = LiveOfferFloor.read(state, remainingCents = 9_300L, nowMillis = started + 120 * minute)!!

        assertEquals(180, floor.minutesLeft)
        assertEquals(3_100L, floor.perHourCents)
    }

    @Test
    fun `the saved floor is compared above, at and below the live figure`() {
        val now = started + 120 * minute

        val above = LiveOfferFloor.read(running(minPerHourCents = 2_500L), 9_300L, now)!!
        assertEquals(true, above.atOrAboveSavedFloor)
        assertEquals("Above your $25.00/hr saved floor", above.savedFloorLabel)

        val at = LiveOfferFloor.read(running(minPerHourCents = 3_100L), 9_300L, now)!!
        assertEquals(true, at.atOrAboveSavedFloor)
        assertEquals("Matches your $31.00/hr saved floor", at.savedFloorLabel)

        val below = LiveOfferFloor.read(running(minPerHourCents = 4_000L), 9_300L, now)!!
        assertEquals(false, below.atOrAboveSavedFloor)
        assertEquals("Below your $40.00/hr saved floor", below.savedFloorLabel)

        val off = LiveOfferFloor.read(running(minPerHourCents = 0L), 9_300L, now)!!
        assertNull(off.atOrAboveSavedFloor)
        assertNull(off.savedFloorLabel)
        // The live figure still reads without a saved floor to compare it with.
        assertEquals("Live floor $31.00/hr · $93.00 left ÷ 3h 00m left", off.label)
    }
}
