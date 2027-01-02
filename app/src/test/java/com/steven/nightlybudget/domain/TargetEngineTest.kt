package com.steven.nightlybudget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class TargetEngineTest {

    private val monday = LocalDate.of(2026, 3, 2)

    private fun stateOf(
        items: List<BudgetItem>,
        drivingDays: Set<DayOfWeek> = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
            DayOfWeek.SATURDAY,
        ),
        skipped: Set<String> = emptySet(),
        balances: Map<Account, Long> = mapOf(
            Account.CASH to 1600L,
            Account.BANK to 216L,
            Account.UBER to 10019L,
            Account.LYFT to 2459L,
        ),
        shifts: List<Shift> = emptyList(),
        gas: Long = 3000L,
        food: Long = 3000L,
        setAsideEnabled: Boolean = false,
    ) = AppState(
        balances = balances,
        items = items,
        shifts = shifts,
        skipped = skipped,
        settings = Settings(
            gasAllowanceCents = gas,
            foodAllowanceCents = food,
            drivingDays = drivingDays,
            setAsideEnabled = setAsideEnabled,
        ),
    )

    private fun bill(amount: Long, due: LocalDate?, setAside: Long = 0L) = BudgetItem(
        id = "bill",
        name = "Rental",
        amountCents = amount,
        dueDate = due?.let { Dates.key(it) },
        recurrence = Recurrence.ONE_TIME,
        setAsideCents = setAside,
    )

    @Test
    fun `remaining cents split evenly with the extra cents on the latest nights`() {
        val result = TargetEngine.compute(stateOf(listOf(bill(10_000L, monday.plusDays(3)))), monday)
        val shares = result.week.associate { it.date to it.dueCents }

        // The first night is never the heaviest: the odd cents go to the nights furthest out.
        assertEquals(3_333L, shares[monday])
        assertEquals(3_333L, shares[monday.plusDays(1)])
        assertEquals(3_334L, shares[monday.plusDays(2)])
        assertEquals(0L, shares[monday.plusDays(3)])
        assertEquals(10_000L, result.week.sumOf { it.dueCents })
    }

    @Test
    fun `safe to spend protects open bills and scheduled gas and food`() {
        val state = stateOf(
            items = listOf(bill(8_000L, monday.plusDays(10))),
            drivingDays = setOf(DayOfWeek.MONDAY),
            balances = mapOf(Account.CASH to 20_000L),
            gas = 3_000L,
            food = 2_000L,
        )
        val now = LocalDateTime.of(monday, LocalTime.NOON)
        val target = TargetEngine.compute(state, monday, now.toLocalTime(), now)

        assertEquals(5_000L, state.scheduledAllowanceNeed(target))
        assertEquals(8_000L, state.neededForEverything())
        assertEquals(7_000L, state.safeToSpend(target))
    }

    @Test
    fun `due date night is never an eligible earning night`() {
        // Due Wednesday: only Monday and Tuesday can fund it.
        val result = TargetEngine.compute(stateOf(listOf(bill(5_000L, monday.plusDays(2)))), monday)
        val shares = result.week.associate { it.date to it.dueCents }

        assertEquals(2_500L, shares[monday])
        assertEquals(2_500L, shares[monday.plusDays(1)])
        assertEquals(0L, shares[monday.plusDays(2)])
    }

    @Test
    fun `Friday bill is spread over Monday through Thursday and a skipped Monday is spread over the rest`() {
        val due = BudgetItem(
            id = "friday",
            name = "Friday bill",
            amountCents = 10_000L,
            dueDate = Dates.key(monday.plusDays(4)),
            dueTime = "21:00",
        )
        val settings = Settings(
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            drivingDays = DayOfWeek.entries.toSet(),
            shiftStartMinuteOfDay = 18 * 60,
            shiftEndTimeMinuteOfDay = 4 * 60,
            nightShiftWindows = mapOf(
                DayOfWeek.MONDAY to ShiftWindow(18 * 60, 20 * 60),
                DayOfWeek.TUESDAY to ShiftWindow(19 * 60, 4 * 60),
                DayOfWeek.WEDNESDAY to ShiftWindow(20 * 60, 3 * 60),
                DayOfWeek.THURSDAY to ShiftWindow(21 * 60, 2 * 60),
            ),
        )
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            items = listOf(due),
            settings = settings,
        )
        val noon = LocalDateTime.of(monday, LocalTime.NOON)
        val result = TargetEngine.compute(state, monday, noon.toLocalTime(), noon)
        val shares = result.week.associate { it.date to it.dueCents }

        assertEquals(2_500L, shares[monday])
        assertEquals(2_500L, shares[monday.plusDays(1)])
        assertEquals(2_500L, shares[monday.plusDays(2)])
        assertEquals(2_500L, shares[monday.plusDays(3)])
        assertEquals(0L, shares[monday.plusDays(4)])

        val skipped = state.copy(skipped = setOf(Dates.key(monday)))
        val shifted = TargetEngine.compute(skipped, monday, noon.toLocalTime(), noon)
        val redistributed = shifted.week.associate { it.date to it.dueCents }
        assertEquals(0L, redistributed[monday])
        assertEquals(3_333L, redistributed[monday.plusDays(1)])
        assertEquals(3_333L, redistributed[monday.plusDays(2)])
        assertEquals(3_334L, redistributed[monday.plusDays(3)])
        assertEquals(10_000L, shifted.week.sumOf { it.dueCents })
    }

    @Test
    fun `due time and grace period decide which shift end can still fund a bill`() {
        val friday = monday.plusDays(4)
        val item = BudgetItem(
            id = "early-friday",
            name = "Friday 2 AM bill",
            amountCents = 10_000L,
            dueDate = Dates.key(friday),
            dueTime = "02:00",
        )
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            items = listOf(item),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = DayOfWeek.entries.toSet(),
                shiftStartMinuteOfDay = 20 * 60,
                shiftEndTimeMinuteOfDay = 4 * 60,
            ),
        )
        val noon = LocalDateTime.of(monday, LocalTime.NOON)
        val withoutGrace = TargetEngine.compute(state, monday, noon.toLocalTime(), noon)
        assertEquals(listOf(monday, monday.plusDays(1), monday.plusDays(2)),
            withoutGrace.items.single().fundingNights)
        assertEquals(10_000L, withoutGrace.items.single().remainingCents)

        val withGrace = TargetEngine.compute(
            state.copy(items = listOf(item.copy(graceDays = 1))),
            monday,
            noon.toLocalTime(),
            noon,
        )
        assertEquals(
            listOf(monday, monday.plusDays(1), monday.plusDays(2), monday.plusDays(3)),
            withGrace.items.single().fundingNights,
        )
        assertEquals(0L, withGrace.week.first { it.date == monday.plusDays(4) }.dueCents)
    }

    @Test
    fun `a shift ending after the payment time is not treated as an on time funding night`() {
        val thursday = monday.plusDays(3)
        val dueFridayAtTwo = BudgetItem(
            id = "early-friday-only-shift",
            name = "Friday 2 AM bill",
            amountCents = 10_000L,
            dueDate = Dates.key(thursday.plusDays(1)),
            dueTime = "02:00",
        )
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            items = listOf(dueFridayAtTwo),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = setOf(DayOfWeek.THURSDAY),
                shiftStartMinuteOfDay = 21 * 60,
                shiftEndTimeMinuteOfDay = 4 * 60,
            ),
        )
        val earlyThursday = LocalDateTime.of(thursday, LocalTime.of(18, 0))
        val result = TargetEngine.compute(state, thursday, earlyThursday.toLocalTime(), earlyThursday)
        val pressure = result.items.single()

        assertTrue(pressure.urgent)
        assertTrue(pressure.fundingNights.isEmpty())
        assertEquals(10_000L, result.week.first { it.date == thursday }.dueCents)
    }

    @Test
    fun `gas receipts and food spend reduce only that nights allowance once`() {
        val tuesday = monday.plusDays(1)
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            shifts = listOf(
                Shift(id = "monday-cost", date = Dates.key(monday), gasCents = 1_600L, foodCents = 700L),
            ),
            fillUps = listOf(
                FillUp(
                    id = "monday-receipt",
                    date = Dates.key(monday),
                    gallonsThousandths = 5_000,
                    costCents = 1_800L,
                ),
            ),
            settings = Settings(
                gasAllowanceCents = 3_000L,
                foodAllowanceCents = 2_000L,
                drivingDays = DayOfWeek.entries.toSet(),
            ),
        )
        val noon = LocalDateTime.of(monday, LocalTime.NOON)
        val result = TargetEngine.compute(state, monday, noon.toLocalTime(), noon)

        assertEquals(2_500L, result.week.first { it.date == monday }.allowanceCents)
        assertEquals(5_000L, result.week.first { it.date == tuesday }.allowanceCents)
        assertEquals(2_500L, result.nextShift?.allowanceCents)
    }

    @Test
    fun `a late Sunday payment stays whole on Sunday until the four am budget cutoff`() {
        val sunday = LocalDate.of(2026, 12, 13)
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            items = listOf(
                BudgetItem(
                    id = "pinned",
                    name = "Sunday bill",
                    amountCents = 18_600L,
                    dueDate = Dates.key(sunday),
                    pinnedNight = Dates.key(sunday),
                ),
                BudgetItem(
                    id = "late",
                    name = "Late Sunday payment",
                    amountCents = 9_800L,
                    dueDate = Dates.key(sunday),
                    dueTime = "21:30",
                ),
            ),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = DayOfWeek.entries.toSet(),
                nightCutoffHour = 4,
                nightCutoffMinuteOfDay = 4 * 60,
            ),
        )
        val moments = listOf(
            LocalDateTime.of(2026, 12, 13, 23, 59),
            LocalDateTime.of(2026, 12, 14, 0, 0),
            LocalDateTime.of(2026, 12, 14, 1, 0),
            LocalDateTime.of(2026, 12, 14, 3, 59, 59),
        )

        moments.forEach { moment ->
            val budgetDate = Dates.nightDateAt(4 * 60, moment)
            val result = TargetEngine.compute(state, budgetDate, moment.toLocalTime(), moment)
            assertEquals(sunday, result.today)
            assertEquals(28_400L, result.nextShift?.totalCents)
            val lateBill = result.items.single { it.item.id == "late" }
            assertEquals(9_800L, lateBill.perNightCents)
            assertEquals(listOf(sunday), lateBill.fundingNights)
        }

        val atCutoff = LocalDateTime.of(2026, 12, 14, 4, 0)
        assertEquals(sunday.plusDays(1), Dates.nightDateAt(4 * 60, atCutoff))
        assertEquals(
            sunday.plusDays(1),
            TargetEngine.compute(state, Dates.nightDateAt(4 * 60, atCutoff), atCutoff.toLocalTime(), atCutoff).today,
        )
    }

    @Test
    fun `a Monday two am deadline is assigned to Sunday night but is not late before two`() {
        val sunday = LocalDate.of(2026, 12, 13)
        val due = BudgetItem(
            id = "early-monday",
            name = "Monday 2 AM payment",
            amountCents = 7_000L,
            dueDate = Dates.key(sunday.plusDays(1)),
            dueTime = "02:00",
        )
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            items = listOf(due),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = DayOfWeek.entries.toSet(),
                nightCutoffHour = 4,
            ),
        )
        val beforeDeadline = LocalDateTime.of(2026, 12, 14, 1, 0)
        val plan = TargetEngine.compute(state, sunday, beforeDeadline.toLocalTime(), beforeDeadline)

        assertEquals(sunday, plan.nextShift?.date)
        assertEquals(7_000L, plan.nextShift?.dueCents)
        assertFalse(plan.items.single().catchUp)
        assertFalse(plan.items.single().urgent)
    }

    @Test
    fun `a due time changes the amount after its deadline and does not change back at midnight`() {
        val sunday = LocalDate.of(2026, 12, 13)
        val state = AppState(
            balances = Account.entries.associateWith { 0L },
            items = listOf(
                BudgetItem(
                    id = "timed",
                    name = "Timed payment",
                    amountCents = 9_800L,
                    dueDate = Dates.key(sunday),
                    dueTime = "21:30",
                ),
            ),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = DayOfWeek.entries.toSet(),
            ),
        )
        fun totalAt(moment: LocalDateTime): Long {
            val night = Dates.nightDateAt(4 * 60, moment)
            return TargetEngine.compute(state, night, moment.toLocalTime(), moment).nextShift!!.dueCents
        }

        assertEquals(9_800L, totalAt(LocalDateTime.of(2026, 12, 13, 21, 30)))
        assertEquals(9_800L, totalAt(LocalDateTime.of(2026, 12, 13, 21, 30, 0, 1_000_000)))
        assertEquals(9_800L, totalAt(LocalDateTime.of(2026, 12, 14, 0, 0)))
    }

    @Test
    fun `a deadline in the repeated fall back hour changes only once`() {
        val zone = java.time.ZoneId.of("America/New_York")
        val night = LocalDate.of(2026, 10, 31)
        val state = AppState(
            items = listOf(BudgetItem("timed", "Payment", 9_800L, "2026-11-01", dueTime = "01:30")),
            settings = Settings(
                gasAllowanceCents = 0L, foodAllowanceCents = 0L,
                drivingDays = DayOfWeek.entries.toSet(), nightCutoffHour = 4,
            ),
        )
        fun at(instant: String): TargetResult {
            val millis = java.time.Instant.parse(instant).toEpochMilli()
            val local = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
            return TargetEngine.compute(state, night, local.toLocalTime(), local, millis, zone)
        }

        assertFalse(at("2026-11-01T05:45:00Z").items.single().urgent)
        assertFalse(at("2026-11-01T06:00:00Z").items.single().urgent)
        val late = at("2026-11-01T06:31:00Z")
        assertTrue(late.items.single().urgent)
        assertEquals(9_800L, late.nextShift!!.dueCents)
        assertEquals(9_800L, at("2026-11-01T06:45:00Z").nextShift!!.dueCents)
    }

    @Test
    fun `skipped night redistributes without losing a cent`() {
        val skipped = setOf(Dates.key(monday.plusDays(1)))
        val result = TargetEngine.compute(
            stateOf(listOf(bill(9_000L, monday.plusDays(3))), skipped = skipped),
            monday,
        )
        val shares = result.week.associate { it.date to it.dueCents }

        assertEquals(4_500L, shares[monday])
        assertEquals(0L, shares[monday.plusDays(1)])
        assertEquals(4_500L, shares[monday.plusDays(2)])
        assertEquals(9_000L, result.week.sumOf { it.dueCents })
    }

    @Test
    fun `a passed due date puts the whole unpaid amount on the next night`() {
        val late = BudgetItem("late", "Rental", 4_200L, Dates.key(monday.minusDays(1)), Recurrence.ONE_TIME)
        val result = TargetEngine.compute(stateOf(listOf(late)), monday)
        val shares = result.week.filter { it.isNight }.associate { it.date to it.dueCents }

        assertEquals(4_200L, shares.getValue(monday))
        assertEquals(0L, shares.getValue(monday.plusDays(5)))
        assertEquals(4_200L, shares.values.sum())
        assertEquals(4_200L, shares.values.max())

        assertTrue(result.atRisk)
        val risk = result.riskItems.single()
        assertTrue(risk.catchUp)
        assertEquals(1, risk.nightsBeforeDue)
        assertEquals(4_200L, risk.perNightCents)
    }

    @Test
    fun `overdue bills use their unpaid balances alongside the normal future shares`() {
        val overdue = BudgetItem(
            "late", "Late bill", 4_200L, Dates.key(monday.minusDays(4)),
            paidTowardCents = 1_200L, pinnedNight = Dates.key(monday.plusDays(3)),
        )
        val future = BudgetItem("future", "Future bill", 3_000L, Dates.key(monday.plusDays(3)))
        val state = stateOf(
            listOf(overdue, future), balances = mapOf(Account.CASH to 3_500L), gas = 0L, food = 0L,
        )
        val result = TargetEngine.compute(state, monday, LocalTime.NOON)
        val tonight = result.week.first()

        assertEquals(4_000L, tonight.dueCents)
        assertEquals(500L, tonight.shortfallCents)
        assertEquals(3_000L, tonight.funded.single { it.itemId == "late" }.cents)
        assertEquals(1_000L, tonight.funded.single { it.itemId == "future" }.cents)
        assertEquals(1_000L, result.week[1].dueCents)
        assertTrue(result.items.single { it.item.id == "late" }.catchUp)
        assertTrue(TargetAudit.problems(result).isEmpty())
    }

    @Test
    fun `an overdue bill on a day off moves whole to the next scheduled night`() {
        val sunday = monday.minusDays(1)
        val late = bill(4_200L, sunday.minusDays(2))
        val state = stateOf(listOf(late), gas = 0L, food = 0L)
        val result = TargetEngine.compute(state, sunday, LocalTime.NOON)

        assertEquals(0L, result.week.first().dueCents)
        assertEquals(monday, result.nextShift?.date)
        assertEquals(4_200L, result.nextShift?.dueCents)
        assertEquals(listOf(monday), result.items.single().fundingNights)
    }

    @Test
    fun `a second overdue occurrence is included even when the previous one was paid today`() {
        val next = BudgetItem(
            "weekly", "Weekly bill", 4_200L, Dates.key(monday), Recurrence.WEEKLY,
            lastPaidDate = Dates.key(monday), dueTime = "09:00", repeatPaid = 1,
        )
        val result = TargetEngine.compute(stateOf(listOf(next)), monday, LocalTime.NOON)

        // The overdue payment is due in full. The next weekly payment also starts
        // funding over the six scheduled nights before its deadline.
        assertEquals(4_900L, result.week.first().dueCents)
        assertEquals(4_200L, result.items.single().additionalCents)
        assertEquals(6, result.items.single().fundingNights.size)
        assertTrue(result.items.single().catchUp)
    }

    @Test
    fun `set aside money and partial payments reduce the overdue amount once`() {
        val late = bill(10_000L, monday.minusDays(2), setAside = 2_000L)
            .copy(paidTowardCents = 3_000L)
        val state = stateOf(
            listOf(late), balances = mapOf(Account.CASH to 4_500L), gas = 0L, food = 0L,
            setAsideEnabled = true,
        )
        val result = TargetEngine.compute(state, monday, LocalTime.NOON)

        assertEquals(5_000L, result.week.first().dueCents)
        assertEquals(2_500L, result.week.first().coveredCents)
        assertEquals(2_500L, result.week.first().shortfallCents)
        assertTrue(TargetAudit.problems(result).isEmpty())
    }

    @Test
    fun `a pinned bill lands whole on one night instead of spreading`() {
        val renewal = BudgetItem(
            id = "renewal",
            name = "Registration renewal",
            amountCents = 12_000L,
            dueDate = Dates.key(monday.plusDays(5)),
            recurrence = Recurrence.ONE_TIME,
            pinnedNight = Dates.key(monday.plusDays(2)),
        )
        val result = TargetEngine.compute(stateOf(listOf(renewal)), monday)
        val shares = result.week.associate { it.date to it.dueCents }

        assertEquals(0L, shares[monday])
        assertEquals(0L, shares[monday.plusDays(1)])
        assertEquals(12_000L, shares[monday.plusDays(2)])
        assertEquals(0L, shares[monday.plusDays(4)])

        val pressure = result.items.single()
        assertEquals(1, pressure.nightsBeforeDue)
        assertEquals(12_000L, pressure.perNightCents)
        assertEquals(monday.plusDays(2), pressure.pinnedDate)
        assertFalse(result.atRisk)
    }

    @Test
    fun `a pin on a rest day rolls forward to the next planned night`() {
        // Sunday is not a driving night, so a Sunday pin is earned on the Monday after it.
        val renewal = BudgetItem(
            id = "renewal",
            name = "Registration renewal",
            amountCents = 4_800L,
            dueDate = Dates.key(monday.plusDays(10)),
            recurrence = Recurrence.ONE_TIME,
            pinnedNight = Dates.key(monday.plusDays(6)),
        )
        val result = TargetEngine.compute(stateOf(listOf(renewal)), monday)

        assertEquals(monday.plusDays(7), result.items.single().pinnedDate)
        assertEquals(0L, result.week.sumOf { it.dueCents })
        assertFalse(result.atRisk)
    }

    @Test
    fun `a grace period extends the nights that can fund a bill`() {
        // Due tomorrow with three days of grace: Monday through Thursday can fund it.
        val insured = BudgetItem(
            id = "insurance",
            name = "Insurance",
            amountCents = 2_000L,
            dueDate = Dates.key(monday.plusDays(1)),
            recurrence = Recurrence.ONE_TIME,
            graceDays = 3,
        )
        val result = TargetEngine.compute(stateOf(listOf(insured)), monday)
        val shares = result.week.associate { it.date to it.dueCents }

        assertEquals(500L, shares[monday])
        assertEquals(500L, shares[monday.plusDays(3)])
        assertEquals(2_000L, result.week.sumOf { it.dueCents })
        assertEquals(4, result.items.single().nightsBeforeDue)
        assertFalse(result.items.single().inGrace)
        assertFalse(result.atRisk)
    }

    @Test
    fun `a bill inside its grace period spreads over the remaining nights`() {
        val overdue = BudgetItem(
            id = "insurance",
            name = "Insurance",
            amountCents = 4_200L,
            dueDate = Dates.key(monday.minusDays(2)),
            recurrence = Recurrence.ONE_TIME,
            graceDays = 5,
        )
        val result = TargetEngine.compute(stateOf(listOf(overdue)), monday)
        val pressure = result.items.single()

        assertTrue(pressure.inGrace)
        assertFalse(pressure.catchUp)
        assertFalse(pressure.urgent)
        assertFalse(result.atRisk)
        assertEquals(1_400L, result.week.first { it.date == monday }.dueCents)
        assertEquals(3, pressure.nightsBeforeDue)
        assertEquals(4_200L, result.week.sumOf { it.dueCents })
    }

    @Test
    fun `a bill remains immediately due after its grace period has run out`() {
        val overdue = BudgetItem(
            id = "insurance",
            name = "Insurance",
            amountCents = 4_200L,
            dueDate = Dates.key(monday.minusDays(5)),
            recurrence = Recurrence.ONE_TIME,
            graceDays = 2,
        )
        val result = TargetEngine.compute(stateOf(listOf(overdue)), monday)

        assertTrue(result.items.single().catchUp)
        assertEquals(4_200L, result.items.single().perNightCents)
        assertTrue(result.atRisk)
    }

    @Test
    fun `a timed bill spreads during its grace period`() {
        val item = BudgetItem(
            "timed", "Timed bill", 4_200L, Dates.key(monday),
            dueTime = "10:00", graceDays = 3,
        )
        val state = stateOf(listOf(item), gas = 0L, food = 0L)
        val before = TargetEngine.compute(state, monday, LocalTime.of(9, 59))
        val after = TargetEngine.compute(state, monday, LocalTime.of(10, 1))

        assertFalse(before.items.single().catchUp)
        assertFalse(after.items.single().catchUp)
        assertTrue(after.items.single().inGrace)
        assertEquals(1_400L, after.week.first().dueCents)
        assertEquals(2_800L, after.week.drop(1).sumOf { it.dueCents })
    }

    @Test
    fun graceOverridesAnOldPinAndStartsFundingEvenWhenGraceIsLong() {
        val item = BudgetItem(
            "grace", "Grace bill", 4_200L, Dates.key(monday.minusDays(2)),
            graceDays = 10, pinnedNight = Dates.key(monday.minusDays(1)),
        )
        val result = TargetEngine.compute(stateOf(listOf(item)), monday, LocalTime.NOON)
        val pressure = result.items.single()
        assertTrue(pressure.inGrace)
        assertFalse(pressure.catchUp)
        assertNull(pressure.pinnedDate)
        assertTrue(pressure.nightsBeforeDue > 1)
        assertTrue(result.week.first().dueCents in 1L until 4_200L)
        assertTrue(TargetAudit.problems(result).isEmpty())
    }

    @Test
    fun dailyFinalOccurrenceSpreadsDuringGrace() {
        val item = BudgetItem(
            "daily", "Daily bill", 4_200L, Dates.key(monday.minusDays(2)),
            Recurrence.DAILY, graceDays = 5, repeatCount = 1,
        )
        val result = TargetEngine.compute(stateOf(listOf(item)), monday, LocalTime.NOON)
        assertTrue(result.items.single().inGrace)
        assertFalse(result.items.single().catchUp)
        assertEquals(1_400L, result.week.first().dueCents)
        assertEquals(4_200L, result.week.sumOf { it.dueCents })
    }

    @Test
    fun `a bill due later today is not past due`() {
        // Due tonight at 9:30 PM: at nine in the morning the money has not left yet.
        val tonight = BudgetItem(
            id = "car",
            name = "Car payment",
            amountCents = 4_200L,
            dueDate = Dates.key(monday),
            recurrence = Recurrence.ONE_TIME,
            dueTime = "21:30",
        )
        val result = TargetEngine.compute(stateOf(listOf(tonight)), monday, LocalTime.of(9, 0))
        val pressure = result.items.single()

        assertFalse(pressure.catchUp)
        assertFalse(pressure.urgent)
        assertFalse(pressure.inGrace)
        assertFalse(result.atRisk)
        // The payment still leaves tonight, so tonight's target carries it whole.
        assertEquals(4_200L, result.week.first { it.date == monday }.dueCents)
    }

    @Test
    fun `a bill is past due once its own time has passed`() {
        val tonight = BudgetItem(
            id = "car",
            name = "Car payment",
            amountCents = 4_200L,
            dueDate = Dates.key(monday),
            recurrence = Recurrence.ONE_TIME,
            dueTime = "21:30",
        )
        val result = TargetEngine.compute(stateOf(listOf(tonight)), monday, LocalTime.of(22, 0))
        val pressure = result.items.single()

        assertTrue(pressure.catchUp)
        assertTrue(pressure.urgent)
        assertTrue(result.atRisk)
        assertEquals(4_200L, pressure.perNightCents)
    }

    @Test
    fun `a bill due today with only a date is due all day`() {
        val anytime = BudgetItem(
            id = "car",
            name = "Car payment",
            amountCents = 4_200L,
            dueDate = Dates.key(monday),
            recurrence = Recurrence.ONE_TIME,
        )
        val result = TargetEngine.compute(stateOf(listOf(anytime)), monday, LocalTime.of(22, 0))

        // "Any time" means the whole day, so it is still on time at ten at night.
        assertFalse(result.items.single().catchUp)
    }

    @Test
    fun `a short last week is carried into the nights left in this one`() {
        // Last week planned six nights of allowance (36,000) and only 12,000 was earned.
        val shifts = listOf(
            Shift("w1", Dates.key(monday.minusDays(7)), uberCents = 6_000L),
            Shift("w2", Dates.key(monday.minusDays(6)), uberCents = 6_000L),
        )
        val result = TargetEngine.compute(stateOf(items = emptyList(), shifts = shifts), monday)

        assertEquals(24_000L, result.weekSummary.carriedCents)
        assertEquals(4_000L, result.week.first { it.date == monday }.dueCents)
        assertEquals(24_000L, result.week.sumOf { it.dueCents })
        assertEquals(
            TargetEngine.CARRY_NAME,
            result.week.first { it.date == monday }.funded.single().itemName,
        )
    }

    @Test
    fun `bills still unpaid from last week are not carried twice`() {
        // The unpaid rent is already 24,000 of the 24,000 gap and is caught up on its own.
        val rent = BudgetItem("rent", "Rent", 24_000L, Dates.key(monday.minusDays(4)), Recurrence.ONE_TIME)
        val shifts = listOf(
            Shift("w1", Dates.key(monday.minusDays(7)), uberCents = 18_000L),
            Shift("w2", Dates.key(monday.minusDays(6)), uberCents = 18_000L),
        )
        val result = TargetEngine.compute(stateOf(listOf(rent), shifts = shifts), monday)

        assertEquals(0L, result.weekSummary.carriedCents)
        assertEquals("Rent", result.week.first { it.date == monday }.funded.single().itemName)
    }

    @Test
    fun `a final overdue payment stays in the nightly target until fully paid`() {
        val finalPayment = BudgetItem(
            id = "rent",
            name = "Rental",
            amountCents = 4_200L,
            dueDate = Dates.key(monday.minusDays(1)),
            recurrence = Recurrence.WEEKLY,
            repeatCount = 2,
            repeatPaid = 1,
        )
        assertTrue(Repeat.endsWithCurrent(finalPayment))

        for (offset in 0L..14L) {
            val date = monday.plusDays(offset)
            val unpaidState = stateOf(listOf(finalPayment))
            val unpaid = TargetEngine.compute(unpaidState, date, LocalTime.NOON)
            assertTrue(unpaid.items.single().catchUp)
            assertEquals(4_200L, unpaid.items.single().remainingCents)
            assertTrue(unpaid.items.single().perNightCents > 0L)
            if (Schedule.isNight(unpaidState, date)) {
                assertTrue("Unpaid bill missing on $date", unpaid.week.first { it.date == date }.dueCents > 0L)
            }

            val partial = finalPayment.copy(paidTowardCents = 1_200L)
            val partialState = stateOf(listOf(partial))
            val stillOwed = TargetEngine.compute(partialState, date, LocalTime.NOON)
            assertEquals(3_000L, stillOwed.items.single().remainingCents)
            assertTrue(stillOwed.items.single().perNightCents > 0L)
            if (Schedule.isNight(partialState, date)) {
                assertTrue("Partial bill missing on $date", stillOwed.week.first { it.date == date }.dueCents > 0L)
            }
        }

        val settled = finalPayment.copy(closed = true, repeatPaid = 2, lastPaidDate = Dates.key(monday))
        val afterPayment = TargetEngine.compute(stateOf(listOf(settled)), monday, LocalTime.NOON)
        assertTrue(afterPayment.items.isEmpty())
    }

    @Test
    fun `an install with almost no history carries nothing`() {
        val shifts = listOf(Shift("w1", Dates.key(monday.minusDays(7)), uberCents = 6_000L))
        val result = TargetEngine.compute(stateOf(items = emptyList(), shifts = shifts), monday)

        assertEquals(0L, result.weekSummary.carriedCents)
        assertEquals(0L, result.week.first { it.date == monday }.dueCents)
    }

    @Test
    fun `a bill with no driving night in the window is flagged instead of dumped on one night`() {
        val result = TargetEngine.compute(
            stateOf(items = listOf(bill(6_000L, monday.plusDays(2))), drivingDays = emptySet()),
            monday,
        )

        assertTrue(result.atRisk)
        assertEquals(0L, result.week.sumOf { it.dueCents })
    }

    @Test
    fun `logged spend lowers the allowance but never zeroes the target`() {
        val shift = Shift(
            id = "s1",
            date = Dates.key(monday),
            gasCents = 3_000L,
            foodCents = 1_044L,
            gasAccount = Account.LYFT,
            foodAccount = Account.BANK,
        )
        val result = TargetEngine.compute(
            stateOf(listOf(bill(2_000L, monday.plusDays(2))), shifts = listOf(shift)),
            monday,
        )

        val tonight = result.week.first { it.date == monday }
        assertEquals(1_956L, tonight.allowanceCents) // 0 gas left + 19.56 food left
        assertEquals(2_956L, tonight.totalCents)
        assertTrue(tonight.totalCents > 0L)
    }

    @Test
    fun `reserved money reduces the remaining target when set-aside is on`() {
        val result = TargetEngine.compute(
            stateOf(listOf(bill(10_000L, monday.plusDays(3), setAside = 4_000L)), setAsideEnabled = true),
            monday,
        )
        assertEquals(6_000L, result.week.sumOf { it.dueCents })
        assertEquals(2_000L, result.week.first { it.date == monday }.dueCents)
    }

    @Test
    fun `with set-aside off an old envelope neither shrinks the bill nor the available money`() {
        val result = TargetEngine.compute(
            stateOf(listOf(bill(10_000L, monday.plusDays(3), setAside = 4_000L))),
            monday,
        )

        // The bill counts in full and every account counts as available again, so the envelope is
        // simply inert rather than making the bill look half paid.
        assertEquals(10_000L, result.week.sumOf { it.dueCents })
        assertEquals(14_294L, result.unassignedCents)
    }

    @Test
    fun `an undated bill still reaches the nights and is never at risk`() {
        val result = TargetEngine.compute(stateOf(listOf(bill(50_000L, null))), monday)

        // There is no deadline to miss, so it is never urgent — but it is still money to earn, so
        // it spreads over the coming week instead of sitting in "still to earn" forever.
        assertEquals(50_000L, result.week.sumOf { it.dueCents })
        assertTrue(result.dueTotalCents > 0L)
        assertFalse(result.atRisk)
        assertTrue(result.items.single().perNightCents > 0L)
    }

    @Test
    fun `monthly month-end due date stays at month end`() {
        assertEquals(LocalDate.of(2026, 2, 28), Dates.nextMonthly(LocalDate.of(2026, 1, 31)))
        assertEquals(LocalDate.of(2026, 3, 31), Dates.nextMonthly(LocalDate.of(2026, 2, 28)))
        assertEquals(LocalDate.of(2024, 2, 29), Dates.nextMonthly(LocalDate.of(2024, 1, 31)))
        assertEquals(LocalDate.of(2026, 2, 28), Dates.advance(LocalDate.of(2026, 1, 31), Recurrence.MONTHLY))
    }

    @Test
    fun `daily weekly and monthly dues each divide over the nights before their own due date`() {
        val daily = BudgetItem(
            id = "daily",
            name = "Rental",
            amountCents = 12_000L,
            dueDate = Dates.key(monday.plusDays(1)),
            recurrence = Recurrence.DAILY,
        )
        val weekly = BudgetItem(
            id = "weekly",
            name = "Insurance",
            amountCents = 7_000L,
            dueDate = Dates.key(monday.plusDays(5)),
            recurrence = Recurrence.WEEKLY,
        )
        val monthly = BudgetItem(
            id = "monthly",
            name = "Storage unit",
            amountCents = 31_000L,
            dueDate = Dates.key(monday.plusDays(20)),
            recurrence = Recurrence.MONTHLY,
        )

        val result = TargetEngine.compute(stateOf(listOf(daily, weekly, monthly)), monday)
        val byId = result.items.associateBy { it.item.id }

        // A daily bill is charged on every night it runs: six driving nights from tonight.
        assertEquals(6, byId.getValue("daily").nightsBeforeDue)
        assertEquals(12_000L, byId.getValue("daily").perNightCents)
        // Weekly due in 5 days: five eligible nights, split exactly.
        assertEquals(5, byId.getValue("weekly").nightsBeforeDue)
        assertEquals(1_400L, byId.getValue("weekly").perNightCents)
        // Monthly due in 20 days is more than a week out: it does not touch tonight's number yet.
        assertEquals(0, byId.getValue("monthly").nightsBeforeDue)
        assertEquals(0L, byId.getValue("monthly").perNightCents)
        assertEquals(31_000L, result.laterCents)
        assertEquals(monday.plusDays(13), result.laterItems.single().startsOn)

        // Tonight carries only the near bills: all 12,000 of the daily one, 1,400 of the weekly one.
        assertEquals(
            12_000L + 1_400L,
            result.week.first { it.date == monday }.dueCents,
        )
        assertFalse(result.atRisk)
    }

    @Test
    fun `only bills due inside the week reach the nightly number`() {
        val insideWeek = bill(6_000L, monday.plusDays(7))
        val later = BudgetItem("later", "Rent", 60_000L, Dates.key(monday.plusDays(8)), Recurrence.ONE_TIME)
        val result = TargetEngine.compute(stateOf(listOf(insideWeek, later)), monday)

        // Exactly a week out still counts; the night after it spills into the next week's plan.
        assertEquals(6_000L, result.week.sumOf { it.dueCents })
        assertEquals(1_000L, result.week.first { it.date == monday }.dueCents)

        assertEquals(60_000L, result.laterCents)
        assertEquals(monday.plusDays(1), result.laterItems.single().startsOn)
        assertEquals(0L, result.items.first { it.item.id == "later" }.perNightCents)
        assertEquals(monday.plusDays(6), result.windowEnd)
    }

    @Test
    fun `a bill told to count now starts spreading before its week`() {
        val held = BudgetItem(
            id = "big",
            name = "Insurance",
            amountCents = 60_000L,
            dueDate = Dates.key(monday.plusDays(20)),
            recurrence = Recurrence.ONE_TIME,
        )
        val waiting = TargetEngine.compute(stateOf(listOf(held)), monday)
        val counting = TargetEngine.compute(stateOf(listOf(held.copy(countNow = true))), monday)

        // Default: more than a week out, so it waits and touches no night.
        assertEquals(0L, waiting.week.first { it.date == monday }.dueCents)
        assertEquals(60_000L, waiting.laterCents)

        // Told to count now, the same bill is spread over every night before it is due.
        assertTrue(counting.week.first { it.date == monday }.dueCents > 0L)
        assertEquals(0L, counting.laterCents)
        val pressure = counting.items.single()
        assertTrue(pressure.nightsBeforeDue > 7)
        assertEquals(60_000L, pressure.remainingCents)
        assertNull(pressure.startsOn)
    }

    @Test
    fun `week summary counts the nights left and what is already earned`() {
        val shift = Shift(
            id = "w1",
            date = Dates.key(monday),
            uberCents = 3_000L,
            lyftCents = 2_000L,
            gasCents = 1_000L,
            gasAccount = Account.LYFT,
        )
        val result = TargetEngine.compute(
            stateOf(listOf(bill(6_000L, monday.plusDays(3))), shifts = listOf(shift)),
            monday,
        )
        val week = result.weekSummary

        assertEquals(monday, week.start)
        assertEquals(monday.plusDays(6), week.end)
        assertEquals(6, week.nightsLeft) // Monday to Saturday; Sunday is a rest day
        assertEquals(6_000L, week.dueCents)
        assertEquals(35_000L, week.allowanceCents) // 5,000 tonight after gas, 6,000 per later night
        assertEquals(41_000L, week.targetCents)
        assertEquals(5_000L, week.earnedCents)
        assertEquals(1_000L, week.spentCents)
        assertEquals(4_000L, week.netCents)
        assertEquals(37_000L, week.stillNeededCents)
    }

    @Test
    fun `monthly mid-month due date keeps its day number`() {
        assertEquals(LocalDate.of(2026, 3, 15), Dates.nextMonthly(LocalDate.of(2026, 2, 15)))
    }

    @Test
    fun `twice a month bills land on the first and the fifteenth`() {
        assertEquals(LocalDate.of(2026, 3, 15), Dates.advance(LocalDate.of(2026, 3, 1), Recurrence.SEMIMONTHLY))
        assertEquals(LocalDate.of(2026, 4, 1), Dates.advance(LocalDate.of(2026, 3, 15), Recurrence.SEMIMONTHLY))
        assertEquals(LocalDate.of(2026, 3, 16), Dates.advance(LocalDate.of(2026, 3, 2), Recurrence.BIWEEKLY))
    }

    @Test
    fun `each night lists the bills its due share is made of`() {
        val a = BudgetItem("a", "Cat food", 1_000L, Dates.key(monday.plusDays(2)), Recurrence.ONE_TIME)
        val b = BudgetItem("b", "Rental", 2_001L, Dates.key(monday.plusDays(2)), Recurrence.ONE_TIME)
        val result = TargetEngine.compute(stateOf(listOf(a, b)), monday)

        val tonight = result.week.first { it.date == monday }
        // 500 of the 1,000 cat food, 1,000 of the 2,001 rental: its odd cent belongs to the later night.
        assertEquals(1_500L, tonight.dueCents)
        assertEquals(2, tonight.funded.size)
        // Largest share first, and the shares must add up to the night's due amount.
        assertEquals("Rental", tonight.funded.first().itemName)
        assertEquals(1_000L, tonight.funded.first().cents)
        assertEquals(tonight.dueCents, tonight.funded.sumOf { it.cents })
        // Wednesday is the due date, so it can never fund either bill.
        assertTrue(result.week.first { it.date == monday.plusDays(2) }.funded.isEmpty())
    }

    @Test
    fun `pay week runs from the payout day and not from monday`() {
        val result = TargetEngine.compute(
            stateOf(listOf(bill(6_000L, monday.plusDays(3)))).copy(
                settings = Settings(
                    gasAllowanceCents = 3_000L,
                    foodAllowanceCents = 3_000L,
                    payoutDay = DayOfWeek.TUESDAY,
                ),
            ),
            monday,
        )
        val week = result.weekSummary

        // A Tuesday payout means the current pay week began on Tuesday 24 February.
        assertEquals(LocalDate.of(2026, 2, 24), week.start)
        assertEquals(monday, week.end)
        assertEquals(1, week.nightsLeft) // only tonight is left inside this pay week
        assertEquals(2_000L, week.dueCents)
        assertEquals(8_000L, week.targetCents) // 2,000 due + 6,000 allowance
    }

    @Test
    fun `a bill paid today stops being tonight's bill`() {
        val weekly = BudgetItem(
            id = "rent",
            name = "Rental",
            amountCents = 6_000L,
            dueDate = Dates.key(monday.plusDays(1)),
            recurrence = Recurrence.WEEKLY,
        )
        val before = TargetEngine.compute(stateOf(listOf(weekly)), monday)
        val tonightBefore = before.week.first { it.date == monday }

        // Paid tonight: the due date moves a week on and the payment date is recorded.
        val paid = weekly.copy(
            dueDate = Dates.key(monday.plusDays(8)),
            lastPaidDate = Dates.key(monday),
        )
        val after = TargetEngine.compute(stateOf(listOf(paid)), monday)
        val tonightAfter = after.week.first { it.date == monday }

        assertEquals(6_000L, tonightBefore.dueCents)
        assertEquals(0L, tonightAfter.dueCents)
        assertTrue("tonight's total must drop after the payment", tonightAfter.totalCents < tonightBefore.totalCents)
        assertTrue("the pay week must drop too", after.weekSummary.targetCents < before.weekSummary.targetCents)
    }

    @Test
    fun `paying a bill does not excuse the next cycle`() {
        val paid = BudgetItem(
            id = "rent",
            name = "Rental",
            amountCents = 6_000L,
            dueDate = Dates.key(monday.plusDays(8)),
            recurrence = Recurrence.WEEKLY,
            lastPaidDate = Dates.key(monday),
        )

        val result = TargetEngine.compute(stateOf(listOf(paid)), monday)

        // Nothing lands on the night it was paid, and the paid cycle is off this week's number.
        assertEquals(0L, result.week.first { it.date == monday }.dueCents)
        assertEquals(0L, result.dueTotalCents)
        // The next cycle is still owed: it waits a week out instead of charging tonight again.
        assertEquals(6_000L, result.laterCents)
        assertEquals(1, result.laterItems.size)
    }

    @Test
    fun `a daily rental is charged on every night it runs`() {
        val rental = BudgetItem(
            id = "turo",
            name = "Turo rental",
            amountCents = 4_000L,
            dueDate = Dates.key(monday),
            recurrence = Recurrence.DAILY,
        )

        val result = TargetEngine.compute(stateOf(listOf(rental)), monday)
        val pressure = result.items.single()

        // Today's renewal, tomorrow's and the rest of the week each carry one day's rent.
        assertEquals(4_000L, result.week.first { it.date == monday }.dueCents)
        assertEquals(4_000L, result.week.first { it.date == monday.plusDays(1) }.dueCents)
        assertEquals(24_000L, result.week.sumOf { it.dueCents })
        assertEquals(6, pressure.nightsBeforeDue)
        assertEquals(4_000L, pressure.perNightCents)
        assertFalse(pressure.urgent)
    }

    @Test
    fun `an unpaid daily charge remains overdue and includes its full remainder`() {
        val rental = BudgetItem(
            "turo", "Rental", 4_000L, Dates.key(monday.minusDays(1)), Recurrence.DAILY,
            paidTowardCents = 1_000L,
        )
        val result = TargetEngine.compute(stateOf(listOf(rental)), monday, LocalTime.NOON)

        // Yesterday's remainder and today's renewal are both due.
        assertEquals(7_000L, result.week.first().dueCents)
        assertEquals(4_000L, result.week[1].dueCents)
        assertTrue(result.items.single().catchUp)
        assertTrue(result.items.single().urgent)
    }

    @Test
    fun `a daily rental paid tonight still funds tomorrow's renewal`() {
        val rental = BudgetItem(
            id = "turo",
            name = "Turo rental",
            amountCents = 4_000L,
            dueDate = Dates.key(monday.plusDays(1)),
            recurrence = Recurrence.DAILY,
            lastPaidDate = Dates.key(monday),
        )

        val result = TargetEngine.compute(stateOf(listOf(rental)), monday)

        // The payment just made is settled, but the next day's charge is exactly what tonight earns.
        assertEquals(4_000L, result.week.first { it.date == monday }.dueCents)
        assertEquals(4_000L, result.items.single().perNightCents)
        assertFalse(result.items.single().urgent)
    }

    @Test
    fun `a daily rental stops charging after its last allowed payment`() {
        val rental = BudgetItem(
            id = "turo",
            name = "Turo rental",
            amountCents = 4_000L,
            dueDate = Dates.key(monday),
            recurrence = Recurrence.DAILY,
            repeatCount = 2,
        )

        val result = TargetEngine.compute(stateOf(listOf(rental)), monday)

        assertEquals(2, result.items.single().nightsBeforeDue)
        assertEquals(8_000L, result.week.sumOf { it.dueCents })
    }
}
