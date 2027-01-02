package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepAuditTest {
    private val day = LocalDate.of(2027, 1, 4)
    private val zone = ZoneId.of("America/New_York")
    private val now = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val settings = Settings(
        drivingDays = DayOfWeek.entries.toSet(), gasAllowanceCents = 0, foodAllowanceCents = 0,
    )
    private val bill = BudgetItem("rent", "Rent", 10_000, day.minusDays(2).toString())

    @Test fun pendingCannotBeSpentAndAdvancesRemainUsable() {
        val state = AppState(
            settings = settings.copy(payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY)),
            balances = mapOf(Account.UBER to 10_000L, Account.CASH to 2_000L),
            pending = mapOf(Account.UBER to 6_000L),
            backupBalanceOwed = mapOf(Account.UBER to 1_000L),
        )
        assertEquals(4_000L, state.availableIn(Account.UBER))
        assertEquals(2_000L, state.availableIn(Account.CASH))
        assertEquals(0L, state.copy(balances = mapOf(Account.UBER to 500L)).availableIn(Account.UBER))
    }

    @Test fun backupCannotChangeDeviceAccessOrLock() {
        val current = AppState(settings = settings.copy(
            tier = Tier.PRO, unlockedFeatures = setOf(ProFeature.TAX_EXPORT),
            trialEndsAtMillis = 123L, securityLockEnabled = true, autoLockMinutes = 5,
        ))
        val imported = AppState(settings = settings.copy(tier = Tier.FREE))
        val safe = imported.withDeviceAccessFrom(current)
        assertEquals(current.settings.entitlements, safe.settings.entitlements)
        assertTrue(safe.settings.securityLockEnabled)
        assertEquals(5, safe.settings.autoLockMinutes)
        assertEquals(imported.balances, safe.balances)
    }

    @Test fun overdueAndGraceRespectPinsAndPartialPayments() {
        val overdue = bill.copy(paidTowardCents = 2_000, pinnedNight = day.plusDays(3).toString())
        fun calculate(item: BudgetItem) = TargetEngine.compute(
            AppState(settings = settings, items = listOf(item)), day, LocalTime.NOON,
            day.atTime(12, 0), now, zone,
        )
        val late = calculate(overdue)
        assertTrue(late.items.single().catchUp)
        assertEquals(8_000L, late.week.first().dueCents)
        val grace = calculate(overdue.copy(graceDays = 5))
        assertTrue(grace.items.single().inGrace)
        assertFalse(grace.items.single().catchUp)
        assertEquals(8_000L, grace.week.sumOf { it.dueCents })
        assertTrue(grace.week.first().dueCents in 1 until 8_000)
    }

    @Test fun oneRemainingDailyOccurrenceDoesNotReturnTomorrow() {
        val state = AppState(
            settings = settings,
            items = listOf(bill.copy(dueDate = day.toString(), recurrence = Recurrence.DAILY, repeatCount = 1)),
            balances = mapOf(Account.CASH to 10_000L),
        )
        val number = Tonight.display(state, day, now = now)
        assertEquals(0L, number.remainingCents)
        assertTrue(number.plan == null || number.plan!!.totalCents == 0L)
    }

    @Test fun handledRemindersDoNotAlternate() {
        val bills = (1..3).map { bill.copy(id = "bill$it", dueDate = day.toString()) }
        val state = AppState(settings = settings.copy(billReminderEnabled = true), items = bills)
        val first = BillReminder.dueSoonExcluding(state, day, emptySet())!!
        val second = BillReminder.dueSoonExcluding(state, day, setOf(first.key))!!
        val third = BillReminder.dueSoonExcluding(state, day, setOf(first.key, second.key))!!
        assertNull(BillReminder.dueSoonExcluding(state, day, setOf(first.key, second.key, third.key)))
        assertNull(BillReminder.nextExcluding(state, now, setOf(first.key, second.key, third.key), zone))
    }

    @Test fun settingsSearchOpensTheRightControl() {
        val expected = mapOf(
            "tax reminder" to "tax-reminder", "payout reminder" to "payout-reminder",
            "instant fee" to "payout-timing", "clear all" to "demo",
            "driving days" to "shift", "gas allowance" to "shift",
            "restore purchases" to "options", "mileage deduction" to "cost-per-mile",
        )
        expected.forEach { (query, key) ->
            val result = SettingsSearch.find(query).firstOrNull { it.itemKey == key }
            assertTrue("$query has no destination", result != null)
            assertEquals(result!!.sectionKey, SettingsNavigation.sectionForItem(key))
            assertTrue(SettingsDestination.forSection(result.sectionKey) != null)
        }
    }
}
