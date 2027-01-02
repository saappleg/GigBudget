package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetAuditTest {
    private val date = LocalDate.of(2027, 1, 1)
    private val state = AppState(
        items = listOf(
            BudgetItem("near", "Payment", 27_321L, date.plusDays(1).toString()),
            BudgetItem("later", "Savings", 8_100L, date.plusDays(12).toString(), countNow = true),
            BudgetItem("late", "Overdue", 6_700L, date.minusDays(1).toString()),
        ),
        balances = mapOf(Account.BANK to 32_167L, Account.UBER to 1_453L),
        backupBalanceOwed = mapOf(Account.UBER to 1_453L),
        settings = Settings(
            drivingDays = DayOfWeek.entries.toSet(),
            gasAllowanceCents = 3_000L, foodAllowanceCents = 3_000L,
        ),
    )

    @Test fun calculatedPlanReconcilesAcrossAllSevenNights() {
        val target = TargetEngine.compute(state, date, LocalTime.NOON)
        assertTrue(TargetAudit.problems(target).isEmpty())
    }

    @Test fun detectsDuplicatedCoverageAndIncorrectSummary() {
        val target = TargetEngine.compute(state, date, LocalTime.NOON)
        val invalid = target.copy(
            unassignedCents = 0L,
            nextSeven = target.nextSeven.copy(targetCents = target.nextSeven.targetCents + 1L),
        )
        val problems = TargetAudit.problems(invalid)
        assertTrue(problems.any { "more than one night" in it })
        assertTrue(problems.any { "seven-day summary" in it })
    }

    @Test fun detectsARepeatedBillShare() {
        val target = TargetEngine.compute(state, date, LocalTime.NOON)
        val first = target.week.first()
        val share = first.funded.first()
        val repeated = first.copy(funded = first.funded + share.copy(cents = 100_000L))
        val problems = TargetAudit.problems(target.copy(week = listOf(repeated) + target.week.drop(1)))
        assertTrue(problems.any { "more than its remaining amount" in it })
    }

    @Test fun detectsAnUnderfundedOverdueBill() {
        val target = TargetEngine.compute(state, date, LocalTime.NOON)
        val first = target.week.first()
        val missing = first.copy(funded = first.funded.filterNot { it.itemId == "late" })
        val problems = TargetAudit.problems(target.copy(week = listOf(missing) + target.week.drop(1)))
        assertTrue(problems.any { "missing part of its unpaid amount" in it })
    }

    @Test fun checksSourceBalancesAndSafeToSpend() {
        val zone = ZoneId.of("America/New_York")
        val now = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val source = state.copy(
            settings = state.settings.copy(payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY)),
            balances = mapOf(Account.BANK to 100_000L, Account.UBER to 10_000L),
            pending = mapOf(Account.UBER to 5_000L),
        )
        val target = TargetEngine.compute(source, date, LocalTime.NOON, date.atTime(12, 0), now, zone)
        assertEquals(emptyList<String>(), TargetAudit.problems(source, target, now, zone))
        val badWeek = listOf(target.week.first().copy(allowanceCents = 200_000L)) + target.week.drop(1)
        val issues = TargetAudit.problems(source, target.copy(unassignedCents = 0L, week = badWeek), now, zone)
        assertTrue(issues.any { "Available cash" in it })
        assertTrue(issues.any { "Safe-to-spend" in it })
        val unbacked = source.copy(pending = mapOf(Account.UBER to 20_000L))
        assertTrue(TargetAudit.problems(unbacked, target, now, zone).any { "Pending payouts" in it })
    }

    @Test fun variedDeadlinesAndDailyLimitsPassSourceChecks() {
        val zone = ZoneId.of("America/New_York")
        val now = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val random = Random(291)
        repeat(100) { case ->
            val source = state.copy(items = List(4) { index ->
                BudgetItem(
                    "bill-$index", "Bill $index", random.nextLong(100, 20_000),
                    Dates.key(date.plusDays(random.nextLong(-5, 12))),
                    recurrence = Recurrence.entries[random.nextInt(Recurrence.entries.size)],
                    graceDays = random.nextInt(4), repeatCount = random.nextInt(1, 6),
                )
            })
            val target = TargetEngine.compute(source, date, LocalTime.NOON, date.atTime(12, 0), now, zone)
            assertEquals("case $case", emptyList<String>(), TargetAudit.problems(source, target, now, zone))
        }
    }

    @Test fun variedSchedulesAndLongBillsReconcile() {
        val random = Random(412)
        repeat(120) { case ->
            val days = DayOfWeek.entries.filter { random.nextBoolean() }.toSet()
                .ifEmpty { setOf(DayOfWeek.FRIDAY) }
            val varied = state.copy(
                settings = state.settings.copy(drivingDays = days),
                items = List(5) { index ->
                    BudgetItem(
                        "bill-$index", "Bill $index", random.nextLong(1, 100_000),
                        Dates.key(date.plusDays(random.nextLong(-8, 32))),
                        countNow = random.nextBoolean(),
                    )
                },
                skipped = (0L..12L).filter { random.nextInt(5) == 0 }.map { Dates.key(date.plusDays(it)) }.toSet(),
                timeOff = (0L..12L).filter { random.nextInt(8) == 0 }.map { Dates.key(date.plusDays(it)) }.toSet(),
            )
            val problems = TargetAudit.problems(TargetEngine.compute(varied, date, LocalTime.NOON))
            assertEquals("case $case", emptyList<String>(), problems)
        }
    }
}
