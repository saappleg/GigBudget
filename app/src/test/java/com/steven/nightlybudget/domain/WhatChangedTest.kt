package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WhatChangedTest {
    private val sunday = LocalDate.of(2026, 12, 13)
    private val monday = sunday.plusDays(1)

    @Test
    fun cutoffMoveNamesBothBudgetDatesAndTargetDates() {
        val before = TargetReadingSnapshot(sunday, sunday, 20_000L, 10L)
        val after = TargetReadingSnapshot(monday, monday, 28_400L, 10L)

        val explanation = WhatChanged.explain(before, after, latestActivity = null)

        assertTrue(explanation!!.contains("Sun, Dec 13"))
        assertTrue(explanation.contains("Mon, Dec 14"))
        assertTrue(explanation.contains("selected cutoff"))
    }

    @Test
    fun recentRecordedMovementCanBeNamed() {
        val before = TargetReadingSnapshot(sunday, sunday, 20_000L, 10L)
        val after = before.copy(remainingCents = 15_000L, lastActivityAtMillis = 20L)
        val activity = MoneyActivity(
            id = "fare",
            recordedAtMillis = 20L,
            description = "Uber · $50.00 fare",
            changes = mapOf(Account.UBER to 5_000L),
        )

        assertTrue(WhatChanged.explain(before, after, activity)!!.contains(activity.description))
    }

    @Test
    fun itemActivityIsNotBlamedWhenItsAmountDoesNotExplainTheTargetChange() {
        val before = TargetReadingSnapshot(sunday, sunday, 20_000L, 10L)
        val after = before.copy(remainingCents = 15_000L)
        val activity = MoneyActivity(
            id = "bill-payment",
            recordedAtMillis = 20L,
            description = "Paid $20.00 toward rent",
            changes = mapOf(Account.BANK to -2_000L),
            itemId = "rent",
        )

        val explanation = WhatChanged.explain(before, after, activity)!!

        assertTrue(explanation.contains("no single recorded activity"))
        assertTrue(!explanation.contains(activity.description))
    }

    @Test
    fun doesNotGuessWhenNoActivityExplainsTheAmountChange() {
        val before = TargetReadingSnapshot(sunday, sunday, 20_000L, 10L)
        val after = before.copy(remainingCents = 28_400L)

        assertTrue(WhatChanged.explain(before, after, latestActivity = null)!!.contains("no single recorded activity"))
    }

    @Test
    fun unchangedReadingHasNoChangeMessage() {
        val snapshot = TargetReadingSnapshot(sunday, sunday, 20_000L, 10L)

        assertNull(WhatChanged.explain(snapshot, snapshot, latestActivity = null))
    }
}
