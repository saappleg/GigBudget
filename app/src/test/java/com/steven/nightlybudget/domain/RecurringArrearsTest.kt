package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringArrearsTest {
    private val day = LocalDate.of(2026, 3, 2)
    private val zone = ZoneOffset.UTC
    private val now = day.atTime(12, 0)
    private val millis = now.toInstant(zone).toEpochMilli()

    private fun state(item: BudgetItem, reserve: Boolean = false) = AppState(
        items = listOf(item),
        settings = Settings(
            drivingDays = DayOfWeek.entries.toSet(),
            gasAllowanceCents = 0,
            foodAllowanceCents = 0,
            setAsideEnabled = reserve,
        ),
    )

    private fun plan(state: AppState) =
        TargetEngine.compute(state, day, now.toLocalTime(), now, millis, zone)

    private fun weekly(due: LocalDate, count: Int? = null) = BudgetItem(
        id = "weekly",
        name = "Weekly charge",
        amountCents = 10_000,
        dueDate = Dates.key(due),
        dueTime = "09:00",
        recurrence = Recurrence.WEEKLY,
        repeatCount = count,
    )

    @Test fun laterOverdueInstallmentIsIncludedWithoutDuplicatingTheCurrentPayment() {
        val item = weekly(day.minusDays(7), 2).copy(paidTowardCents = 2_500, setAsideCents = 1_000)
        val state = state(item, reserve = true)
        val target = plan(state)
        assertEquals(16_500L, target.week.first().dueCents)
        assertEquals(6_500L, target.items.single().remainingCents)
        assertEquals(10_000L, target.items.single().additionalOverdueCents)
        assertEquals(16_500L, state.neededForEverything(day))
        assertEquals(listOf(day.minusDays(7), day), BillOccurrences.through(item, day).map { it.date }.toList())
        assertTrue(TargetAudit.problems(state, target, millis, zone).isEmpty())
        val missing = target.copy(items = listOf(target.items.single().copy(additionalOverdueCents = 0)))
        assertTrue(TargetAudit.problems(state, missing, millis, zone).any { it.contains("overdue recurring") })

        val next = item.copy(
            dueDate = Dates.key(day), repeatPaid = 1, paidTowardCents = 0, setAsideCents = 0,
            lastPaidDate = Dates.key(day),
        )
        val after = plan(state(next))
        assertEquals(10_000L, after.week.first().dueCents)
        assertEquals(0L, after.items.single().additionalCents)
    }

    @Test fun laterInstallmentsInGraceAreSpreadWhileExpiredOnesAreImmediate() {
        val item = weekly(day.minusDays(14), 3).copy(graceDays = 3)
        val state = state(item)
        val target = plan(state)
        val pressure = target.items.single()
        assertEquals(20_000L, pressure.additionalCents)
        assertEquals(10_000L, pressure.additionalOverdueCents)
        assertEquals(listOf(23_333L, 3_333L, 3_334L), target.week.take(3).map { it.dueCents })
        assertTrue(TargetAudit.problems(state, target, millis, zone).isEmpty())
    }

    @Test fun overlappingGracePeriodsRemainSpread() {
        val state = state(weekly(day.minusDays(10), 2).copy(graceDays = 14))
        val target = plan(state)
        assertEquals(10_000L, target.items.single().additionalCents)
        assertEquals(0L, target.items.single().additionalOverdueCents)
        assertEquals(20_000L, target.plannedNights.sumOf { it.dueCents })
        assertTrue(TargetAudit.problems(state, target, millis, zone).isEmpty())
    }

    @Test fun theNextWeeklyInstallmentStartsFundingWhileOlderOnesRemainUnpaid() {
        val state = state(weekly(day.minusDays(7), 3))
        val target = plan(state)
        val pressure = target.items.single()
        assertEquals(20_000L, pressure.additionalCents)
        assertEquals(10_000L, pressure.additionalOverdueCents)
        assertEquals(21_428L, target.week.first().dueCents)
        assertEquals(30_000L, target.plannedNights.sumOf { it.dueCents })
        assertTrue(TargetAudit.problems(state, target, millis, zone).isEmpty())
    }

    @Test fun missedDailyInstallmentsRespectTheFinalPaymentCount() {
        val item = weekly(day.minusDays(3), 5).copy(recurrence = Recurrence.DAILY)
        val state = state(item)
        val target = plan(state)
        assertEquals(40_000L, target.week.first().dueCents)
        assertEquals(10_000L, target.week[1].dueCents)
        assertEquals(50_000L, target.week.sumOf { it.dueCents })
        assertTrue(TargetAudit.problems(state, target, millis, zone).isEmpty())
    }

    @Test fun payingOldInstallmentsDoesNotDeferTheNextShare() {
        val item = weekly(day.minusDays(8), 3)
        val before = plan(state(item)).week.first().dueCents
        val paid = item.copy(
            dueDate = Dates.key(day.plusDays(6)), repeatPaid = 2, lastPaidDate = Dates.key(day),
        )
        val after = plan(state(paid)).week.first().dueCents
        assertEquals(20_000L, before - after)
        assertTrue(after > 0L)
    }

    @Test fun coverageFollowsEachInstallmentsOwnDeadline() {
        val recurring = weekly(day.minusDays(7), 2)
        val other = BudgetItem("other", "Other charge", 10_000, Dates.key(day.minusDays(2)))
        val state = state(recurring).copy(
            items = listOf(recurring, other),
            balances = mapOf(Account.CASH to 15_000L),
        )
        val target = plan(state)
        val shares = target.week.first().funded
        assertEquals(listOf(day.minusDays(7), day.minusDays(2), day), shares.map { it.dueDate })
        assertEquals(listOf(10_000L, 5_000L, 0L), shares.map { it.coveredCents })
        assertTrue(TargetAudit.problems(state, target, millis, zone).isEmpty())
    }

    @Test fun nightSnapshotCombinesInstallmentsForTheSameBill() {
        val before = state(weekly(day.minusDays(7), 2))
        val shift = Shift("night", Dates.key(day), uberCents = 100L)
        val localMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val saved = NightRollover.record(before, before.copy(shifts = listOf(shift)), now, localMillis)
        val snapshot = saved.nightTargets.getValue(Dates.key(day)).single()
        assertEquals(20_000L, snapshot.targetGrossCents)
        assertEquals(20_000L, snapshot.targetCents)
    }

    @Test fun namedAccountProjectionPlacesAllArrearsOnToday() {
        val state = state(weekly(day.minusDays(7), 2).copy(payingAccount = Account.BANK))
        val projection = Projection.read(state, Horizon.read(state, day), day)
        val account = projection.accounts.single { it.account == Account.BANK }
        assertEquals(day, account.days.first().date)
        assertEquals(20_000L, account.days.first().billsCents)
    }
}
