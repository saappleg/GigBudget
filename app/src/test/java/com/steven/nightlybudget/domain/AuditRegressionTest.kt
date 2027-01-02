package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuditRegressionTest {
    private val day = LocalDate.of(2027, 1, 4)
    private val now = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val settings = Settings(drivingDays = DayOfWeek.entries.toSet(), gasAllowanceCents = 0, foodAllowanceCents = 0)
    private val bill = BudgetItem("bill", "Rent", 10_000, day.plusDays(2).toString())
    private fun state(cash: Long) = AppState(settings = settings, items = listOf(bill), balances = mapOf(Account.CASH to cash))

    @Test fun coveredSharesStayAllocatedWhenAdvancing() {
        assertEquals(5_000L, Tonight.display(state(5_000), day, now = now).remainingCents)
        assertEquals(0L, Tonight.display(state(10_000), day, now = now).remainingCents)
    }

    @Test fun weeklyShortfallUsesAllocatedCash() {
        val result = TargetEngine.compute(state(10_000), day)
        assertEquals(0L, result.nextSeven.stillNeededCents)
    }

    @Test fun pendingArrivesOnlyOnce() {
        val weekly = AppState(settings = settings.copy(payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY)))
        val logged = ShiftProjection.log(weekly, Shift(id = "shift", date = day.toString(), uberCents = 10_000))
        val projection = Projection.read(logged, Horizon.read(logged, day), day)
        assertEquals(0L, projection.startCents)
        assertEquals(10_000L, projection.days.last().balanceCents)
        assertEquals(0L, projection.accounts.first { it.account == Account.UBER }.startCents)
    }

    @Test fun futureDailyChargesAreProtected() {
        val daily = state(14_000).copy(items = listOf(bill.copy(amountCents = 2_000, dueDate = day.toString(), recurrence = Recurrence.DAILY)))
        assertEquals(0L, daily.safeToSpend(TargetEngine.compute(daily, day)))
    }

    @Test fun futureDailyBillStartsOnTheLastShiftBeforeItsFirstDueDate() {
        val daily = bill.copy(amountCents = 2_000, dueDate = day.plusDays(3).toString(),
            recurrence = Recurrence.DAILY, repeatCount = 2)
        val result = TargetEngine.compute(state(0).copy(items = listOf(daily)), day)
        assertEquals(listOf(0L, 0L, 2_000L, 2_000L, 0L, 0L, 0L), result.week.map { it.dueCents })
    }

    @Test fun futureDailyBillUsesTheLastScheduledShiftBeforeItStarts() {
        val daily = bill.copy(amountCents = 2_000, dueDate = day.plusDays(3).toString(),
            recurrence = Recurrence.DAILY, repeatCount = 1)
        val state = state(0).copy(items = listOf(daily), skipped = setOf(day.plusDays(2).toString()))
        val result = TargetEngine.compute(state, day)
        assertEquals(listOf(0L, 2_000L, 0L, 0L, 0L, 0L, 0L), result.week.map { it.dueCents })
    }

    @Test fun overdueAndRecurringAmountsRemainVisible() {
        val overdue = state(5_000).copy(items = listOf(bill.copy(dueDate = day.minusDays(1).toString())))
        assertEquals(5_000L, Projection.read(overdue, Horizon.read(overdue, day), day).short?.balanceCents?.let { -it })
        val repeat = state(0).copy(items = listOf(bill.copy(recurrence = Recurrence.WEEKLY, onceAmountCents = 6_000, paidTowardCents = 2_000)))
        assertEquals(listOf(4_000L, 10_000L), Horizon.read(repeat, day).rows.take(2).map { it.cents })
        assertEquals(listOf("Rent due · $40.00", "Rent due · $100.00"), BillCalendar.events(repeat, day).take(2).map { it.summary })
    }

    @Test fun ambiguousMoneyIsNeverSilentlyInflated() {
        assertNull(Money.parseToCents("12,50"))
        assertNull(Money.parseToCents("1,23.45"))
        assertEquals(123_456L, Money.parseToCents("1,234.56"))
    }
}
