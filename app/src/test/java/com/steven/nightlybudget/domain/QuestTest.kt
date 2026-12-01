package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A quest's only job is to answer "what is the next ride worth?". */
class QuestTest {

    @Test
    fun theBonusIsSplitAcrossTheRidesThatAreLeft() {
        val quest = Quest(id = "q", title = "Weekend", ridesTarget = 10, ridesDone = 6, bonusCents = 2_000L)
        assertEquals(4, quest.remainingRides)
        assertEquals(500L, quest.perRideBonusCents)
        assertFalse(quest.done)
    }

    @Test
    fun aFinishedQuestReportsItselfDoneAndStopsDividing() {
        val quest = Quest(id = "q", title = "Weekend", ridesTarget = 3, ridesDone = 3, bonusCents = 900L)
        assertTrue(quest.done)
        assertEquals(0L, quest.perRideBonusCents)
    }

    @Test
    fun progressBeyondTheTargetDoesNotGoNegative() {
        val quest = Quest(id = "q", title = "Weekend", ridesTarget = 3, ridesDone = 9, bonusCents = 900L)
        assertEquals(0, quest.remainingRides)
    }
}
