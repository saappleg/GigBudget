package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random

class NightRolloverTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private val tuesday = monday.plusDays(1)
    private val wednesday = monday.plusDays(2)
    private val thursday = monday.plusDays(3)
    private val item = BudgetItem("rent", "Rent", 45_000L, dueDate = thursday.toString())
    private val settings = Settings(
        drivingDays = DayOfWeek.entries.toSet(),
        gasAllowanceCents = 0L, foodAllowanceCents = 0L, pendingEnabled = false,
        nightCutoffHour = 5,
    )
    private val initial = AppState(settings = settings, items = listOf(item))

    private fun log(
        state: AppState,
        date: LocalDate,
        earned: Long,
        at: LocalDateTime = date.atTime(20, 0),
    ): AppState {
        val shift = Shift("test-$date", date.toString(), uberCents = earned, minutes = 60)
        return NightRollover.record(state, state.copy(
            shifts = Shifts.upsert(state.shifts, shift).shifts,
            balances = mapOf(Account.UBER to earned),
        ), at)
    }

    @Test fun graceDoesNotInheritAnImmediateDueSnapshot() {
        val due = monday.minusDays(2)
        val bill = item.copy(dueDate = due.toString(), graceDays = 5)
        val oldNight = monday.minusDays(1)
        val snapshot = NightTargetShare(
            bill.id, bill.dueDate, bill.repeatPaid, bill.lastPaidDate,
            targetCents = 45_000L, outstandingCents = 45_000L,
            nextDate = monday.toString(), targetGrossCents = 45_000L, availableBeforeCents = 0L,
        )
        val state = initial.copy(
            items = listOf(bill),
            nightTargets = mapOf(oldNight.toString() to listOf(snapshot)),
            completedNightTargets = setOf(oldNight.toString()),
        )
        val result = TargetEngine.compute(state, monday, LocalTime.NOON)
        assertTrue(result.items.single().inGrace)
        assertEquals(15_000L, result.week.first().dueCents)
        assertEquals(45_000L, result.week.sumOf { it.dueCents })
    }

    @Test fun hundredOfHundredFiftyMovesFiftyWithoutAddingToBill() {
        assertEquals(15_000L, TargetEngine.compute(initial, monday, LocalTime.NOON).nextShift!!.dueCents)
        val logged = log(initial, monday, 10_000L)
        val target = TargetEngine.compute(logged, tuesday, LocalTime.NOON)
        val next = target.nextShift!!
        assertEquals(5_000L, next.rolledCents)
        assertEquals(30_000L, next.dueCents)
        assertEquals(10_000L, next.coveredCents)
        assertEquals(20_000L, next.shortfallCents)
        assertEquals(45_000L, target.week.sumOf { it.dueCents })
        assertEquals(next.shortfallCents, Tonight.of(logged, tuesday).remainingCents)
    }

    @Test fun correctionsReplaceOriginalGapAndLogBeforeCutoffUsesPreviousNight() {
        val logged = log(initial, monday, 10_000L, tuesday.atTime(2, 0))
        val corrected = log(logged, monday, 12_000L, tuesday.atTime(4, 0))
        assertEquals(logged.nightTargets, corrected.nightTargets)
        assertEquals(3_000L, TargetEngine.compute(corrected, tuesday).nextShift!!.rolledCents)
        val complete = log(corrected, monday, 15_000L, tuesday.atTime(4, 30))
        assertEquals(0L, TargetEngine.compute(complete, tuesday).nextShift!!.rolledCents)
    }

    @Test fun newEarningsReduceTonightWithoutIncreasingTheBillShare() {
        val first = log(initial, monday, 10_000L)
        val before = TargetEngine.compute(first, tuesday, LocalTime.NOON).nextShift!!
        val shift = Shift("tuesday", tuesday.toString(), uberCents = 1_000L, minutes = 60)
        val afterLog = NightRollover.record(first, first.copy(
            shifts = Shifts.upsert(first.shifts, shift).shifts,
            balances = mapOf(Account.UBER to 11_000L),
        ), tuesday.atTime(20, 0))
        val after = TargetEngine.compute(afterLog, tuesday, LocalTime.of(20, 0)).nextShift!!

        assertEquals(before.dueCents, after.dueCents)
        assertEquals(before.shortfallCents - 1_000L, after.shortfallCents)
        assertEquals(45_000L, TargetEngine.compute(afterLog, tuesday).week.sumOf { it.dueCents })
    }

    @Test fun completingThePriorNightDoesNotResplitTonightAtTheThreshold() {
        val short = log(initial, monday, 14_000L)
        val complete = log(short, monday, 15_000L)
        val before = TargetEngine.compute(short, tuesday, LocalTime.NOON).nextShift!!
        val after = TargetEngine.compute(complete, tuesday, LocalTime.NOON).nextShift!!

        assertEquals(before.dueCents, after.dueCents)
        assertEquals(before.shortfallCents - 1_000L, after.shortfallCents)
        assertEquals(0L, after.rolledCents)
    }

    @Test fun olderSnapshotsAlsoExcludeTodaysEarningsFromTheOpeningBalance() {
        val first = log(initial, monday, 10_000L)
        val legacy = first.copy(nightTargets = first.nightTargets.mapValues { (_, shares) ->
            shares.map { it.copy(targetGrossCents = null, nextTargetCents = null, availableBeforeCents = null) }
        })
        val before = TargetEngine.compute(legacy, tuesday, LocalTime.NOON).nextShift!!
        val afterLog = legacy.copy(
            shifts = legacy.shifts + Shift("tuesday", tuesday.toString(), uberCents = 1_000L),
            balances = mapOf(Account.UBER to 11_000L),
        )
        val after = TargetEngine.compute(afterLog, tuesday, LocalTime.NOON).nextShift!!
        assertEquals(before.dueCents, after.dueCents)
        assertEquals(before.shortfallCents - 1_000L, after.shortfallCents)
    }

    @Test fun additionalEarningsNeverIncreaseOrResplitBillsAcrossSeveralPayments() {
        val random = Random(93)
        repeat(60) { case ->
            val opening = random.nextLong(0, 5_000)
            val earned = random.nextLong(0, 15_000)
            val setup = initial.copy(
                items = List(3) { index ->
                    BudgetItem("bill-$index", "Bill $index", random.nextLong(8_000, 40_000),
                        monday.plusDays(index + 3L).toString())
                },
                balances = mapOf(Account.BANK to opening),
            )
            val recorded = NightRollover.record(setup, setup.copy(
                shifts = listOf(Shift("monday", monday.toString(), uberCents = earned)),
                balances = mapOf(Account.BANK to opening, Account.UBER to earned),
            ), monday.atTime(20, 0))
            val before = TargetEngine.compute(recorded, tuesday, LocalTime.NOON).nextShift!!
            val updated = recorded.copy(
                shifts = recorded.shifts + Shift("tuesday", tuesday.toString(), uberCents = 100L),
                balances = mapOf(Account.BANK to opening, Account.UBER to earned + 100L),
            )
            val after = TargetEngine.compute(updated, tuesday, LocalTime.NOON)
            val next = after.nextShift!!
            assertEquals("case $case", before.dueCents, next.dueCents)
            assertEquals("case $case", (before.shortfallCents - 100L).coerceAtLeast(0L), next.shortfallCents)
            assertTrue("case $case", TargetAudit.problems(after).isEmpty())
        }
    }

    @Test fun skippedAndOffDestinationGetsNoTarget() {
        val off = initial.copy(items = listOf(item.copy(dueDate = monday.plusDays(6).toString(), amountCents = 60_000L)),
            skipped = setOf(tuesday.toString()), timeOff = setOf(wednesday.toString()))
        val logged = log(off, monday, 10_000L)
        val target = TargetEngine.compute(logged, tuesday)
        assertEquals(thursday, target.nextShift!!.date)
        assertEquals(5_000L, target.nextShift.rolledCents)
        assertTrue(target.week.take(2).all { it.rolledCents == 0L && it.totalCents == 0L })
    }

    @Test fun partialPaymentUsesLedgerWithoutCreditingEarnedMoneyTwice() {
        val logged = log(initial, monday, 10_000L)
        val partlyPaid = logged.copy(items = listOf(item.copy(paidTowardCents = 10_000L)), balances = emptyMap())
        val target = TargetEngine.compute(partlyPaid, tuesday)
        assertEquals(5_000L, target.nextShift!!.rolledCents)
        assertEquals(35_000L, target.week.sumOf { it.dueCents })
    }

    @Test fun paidRecurringOccurrenceIsNotChargedToNextCycle() {
        val repeating = item.copy(recurrence = Recurrence.WEEKLY)
        val logged = log(initial.copy(items = listOf(repeating)), monday, 10_000L)
        val nextOccurrence = repeating.copy(dueDate = thursday.plusWeeks(1).toString(),
            repeatPaid = 1, lastPaidDate = monday.toString(), countNow = true)
        val target = TargetEngine.compute(logged.copy(items = listOf(nextOccurrence)), tuesday)
        assertEquals(0L, target.nextShift!!.rolledCents)
    }

    @Test fun trackedZeroEarnedNightRollsButNoHistoryIsInvented() {
        val zero = log(initial, monday, 0L)
        assertEquals(15_000L, TargetEngine.compute(zero, tuesday).nextShift!!.rolledCents)
        assertEquals(0L, TargetEngine.compute(initial.copy(shifts = zero.shifts), tuesday).nextShift!!.rolledCents)
        assertEquals(0L, TargetEngine.compute(zero.copy(shifts = emptyList()), tuesday).nextShift!!.rolledCents)
    }

    @Test fun timedShiftDoesNotRollUntilFinishedAndLaterEarningsReplaceProvisionalZero() {
        val startedAt = monday.atTime(20, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val running = NightRollover.record(initial, initial.copy(activeShiftStartedAt = startedAt), monday.atTime(20, 0))
        assertEquals(0L, TargetEngine.compute(running, tuesday).nextShift!!.rolledCents)
        val ended = NightRollover.record(running, running.copy(
            activeShiftStartedAt = null, lastShiftMinutes = 60, lastShiftStartedAtMillis = startedAt,
            pendingShiftCloseOut = true,
        ), tuesday.atTime(6, 0))
        assertTrue(ended.shifts.isEmpty())
        assertEquals(15_000L, TargetEngine.compute(ended, tuesday).nextShift!!.rolledCents)
        val enteredLate = log(ended, monday, 10_000L, tuesday.atTime(7, 0))
        assertEquals(5_000L, TargetEngine.compute(enteredLate, tuesday).nextShift!!.rolledCents)
    }

    @Test fun newNightAbsorbsOldGapRatherThanSummingSnapshotsAndNeverAddsNewDebt() {
        val mondayLogged = log(initial, monday, 10_000L)
        val tuesdayLogged = log(mondayLogged, tuesday, 10_000L)
        val target = TargetEngine.compute(tuesdayLogged, wednesday)
        assertEquals(10_000L, target.nextShift!!.rolledCents)
        assertEquals(45_000L, target.week.sumOf { it.dueCents })
    }

    @Test fun aSecondNightSixtyShortOnlyCarriesSixtyNotItsPriorCarry() {
        val bill = item.copy(amountCents = 60_000L, dueDate = monday.plusDays(4).toString())
        val setup = initial.copy(items = listOf(bill))
        val first = log(setup, monday, 10_000L)
        assertEquals(20_000L, TargetEngine.compute(first, tuesday).nextShift!!.shortfallCents)
        val second = log(first, tuesday, 14_000L).copy(balances = mapOf(Account.UBER to 24_000L))
        val third = TargetEngine.compute(second, wednesday)
        assertEquals(6_000L, third.nextShift!!.rolledCents)
        assertEquals(60_000L, third.week.sumOf { it.dueCents })
    }

    @Test fun sameDeadlineUsesStableFundingPriorityEvenWhenRolloverChangesRowSizes() {
        val early = item.copy(id = "a", amountCents = 60_000L)
        val later = item.copy(id = "b", amountCents = 57_000L)
        val setup = initial.copy(items = listOf(later, early), balances = mapOf(Account.BANK to 20_000L))
        val logged = NightRollover.record(setup, setup.copy(
            shifts = listOf(Shift("monday", monday.toString(), uberCents = 1_000L, minutes = 60)),
            balances = mapOf(Account.BANK to 20_000L, Account.UBER to 1_000L),
        ), monday.atTime(20, 0))
        val next = TargetEngine.compute(logged, tuesday).nextShift!!
        val a = next.funded.first()
        val b = next.funded.last()
        assertEquals("a", a.itemId)
        assertTrue(b.cents > a.cents)
        assertEquals(21_000L, a.coveredCents)
        assertEquals(0L, b.coveredCents)
        assertEquals(18_000L, b.rolledCents)
        assertEquals(37_000L, b.cents - b.coveredCents)
    }

    @Test fun moneyAppliesToEarliestPaymentAndNeitherDayAllowanceNorBackupCashIsEarnings() {
        val first = item.copy(id = "food-bill", amountCents = 24_000L, dueDate = wednesday.toString())
        val second = item.copy(amountCents = 9_000L)
        val setup = initial.copy(items = listOf(second, first), settings = settings.copy(foodAllowanceCents = 2_000L))
        val logged = log(setup, monday, 13_000L)
        val withAdvance = logged.copy(balances = mapOf(Account.UBER to 18_000L),
            backupBalanceOwed = mapOf(Account.UBER to 5_000L))
        val target = TargetEngine.compute(withAdvance, tuesday)
        assertEquals(mapOf(first.id to 0L, second.id to 2_000L),
            target.nextShift!!.funded.associate { it.itemId to it.rolledCents })
        assertEquals(2_000L, target.nextShift.allowanceCents)
        assertEquals(13_000L, target.nextShift.coveredCents)
    }
    @Test fun weeklyEarningsStayInCarryUntilThePayoutIsRecorded() {
        val weeklySettings = settings.copy(
            pendingEnabled = true,
            payoutTimings = mapOf(Account.UBER to PayoutTiming.WEEKLY),
        )
        val weekly = AppState(settings = weeklySettings, items = listOf(item))
        val shift = Shift(
            id = "weekly-$monday",
            date = monday.toString(),
            uberCents = 10_000L,
            minutes = 60,
            pendingEarnings = mapOf(Account.UBER to 10_000L),
        )
        val recorded = NightRollover.record(
            weekly,
            weekly.copy(
                shifts = listOf(shift),
                balances = mapOf(Account.UBER to 10_000L),
                pending = mapOf(Account.UBER to 10_000L),
            ),
            monday.atTime(20, 0),
        )

        assertEquals(15_000L, NightRollover.unpaid(recorded, tuesday)[item.id]?.cents)
        val paid = recorded.copy(
            shifts = listOf(shift.copy(pendingEarnings = emptyMap())),
            pending = emptyMap(),
        )
        assertEquals(5_000L, NightRollover.unpaid(paid, tuesday)[item.id]?.cents)
    }

}
