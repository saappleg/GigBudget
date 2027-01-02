package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The week that is shown to the driver rolls, and a bill is paid for by every night before it.
 *
 * Two things went wrong together on a Sunday night. The pay week ended that night, so the plan
 * header read "0 nights left" and the hero hid the week block, while the seven-day list underneath
 * showed six nights and a bill due on the Tuesday. And the bill's line printed a single per-night
 * figure, so the payment due after tomorrow read like one night carrying the whole amount. The
 * planning week is now the seven nights in front of the driver, and a bill's line says how many
 * nights it is divided over. The pay cycle still owns what has already been earned and spent, which
 * is money, not planning.
 */
class RollingWeekTest {

    private val sunday = LocalDate.of(2026, 11, 29)
    private val tuesday = LocalDate.of(2026, 12, 1)
    private val monToSat = setOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
        DayOfWeek.SATURDAY,
    )

    private fun state(days: Set<DayOfWeek>) = AppState(
        items = listOf(
            BudgetItem(
                id = "turo",
                name = "Turo",
                amountCents = 40_000L,
                dueDate = Dates.key(tuesday),
                recurrence = Recurrence.ONE_TIME,
            ),
        ),
        settings = Settings(
            gasAllowanceCents = 0L,
            foodAllowanceCents = 0L,
            drivingDays = days,
        ),
    )

    @Test
    fun `a Tuesday bill is split over tonight and Monday when every day is a night`() {
        val target = TargetEngine.compute(
            state(monToSat + DayOfWeek.SUNDAY),
            sunday,
            LocalTime.of(20, 0),
        )
        val pressure = target.items.single()

        assertEquals(2, pressure.nightsBeforeDue)
        assertEquals(20_000L, pressure.perNightCents)
        // The two nights are named, so the bill says which ones rather than only how many.
        assertEquals(listOf(sunday, tuesday.minusDays(1)), pressure.fundingNights)
        assertTrue(pressure.droppedNights.isEmpty())
        assertEquals(20_000L, target.week.first { it.date == sunday }.dueCents)
        assertEquals(20_000L, target.week.first { it.date == tuesday.minusDays(1) }.dueCents)
        assertEquals("the night the bill is due never carries it", 0L, target.week.first { it.date == tuesday }.dueCents)
    }

    @Test
    fun `the seven nights in front roll past the end of the pay week`() {
        val target = TargetEngine.compute(state(monToSat), sunday, LocalTime.of(20, 0))

        // The pay cycle is over tonight; the plan is not.
        assertEquals(sunday, target.weekSummary.end)
        assertEquals(sunday.minusDays(6), target.weekSummary.start)
        assertEquals(0, target.weekSummary.nightsLeft)

        assertEquals(sunday, target.nextSeven.start)
        assertEquals(sunday.plusDays(6), target.nextSeven.end)
        assertEquals(6, target.nextSeven.nightsLeft)
        assertEquals(40_000L, target.nextSeven.targetCents)
    }

    @Test
    fun `the rolling week excludes shares and allowances after its seventh day`() {
        val state = AppState(
            items = listOf(BudgetItem(
                "long", "Insurance", 140_000L,
                dueDate = Dates.key(sunday.plusDays(14)), countNow = true,
            )),
            settings = Settings(
                gasAllowanceCents = 600L,
                foodAllowanceCents = 400L,
                drivingDays = DayOfWeek.entries.toSet(),
            ),
        )
        val target = TargetEngine.compute(state, sunday, LocalTime.NOON)

        assertEquals(7, target.nextSeven.nightsLeft)
        assertEquals(7_000L, target.nextSeven.allowanceCents)
        assertEquals(70_000L, target.nextSeven.dueCents)
        assertEquals(target.week.sumOf { it.totalCents }, target.nextSeven.targetCents)
    }

    @Test
    fun `the first night after a week off keeps its allocated balance`() {
        val state = AppState(
            items = listOf(BudgetItem("rent", "Rent", 20_000L, Dates.key(sunday.plusDays(9)), countNow = true)),
            balances = mapOf(Account.BANK to 10_000L),
            skipped = (0L..6L).map { Dates.key(sunday.plusDays(it)) }.toSet(),
            settings = Settings(
                gasAllowanceCents = 0L, foodAllowanceCents = 0L,
                drivingDays = DayOfWeek.entries.toSet(),
            ),
        )
        val target = TargetEngine.compute(state, sunday, LocalTime.NOON)

        assertEquals(sunday.plusDays(7), target.nextShift!!.date)
        assertEquals(10_000L, target.nextShift.coveredCents)
        assertEquals(0L, target.nextShift.shortfallCents)
    }

    @Test
    fun `a skipped Monday is what makes one night carry the whole bill, and it is named`() {
        val skippedMonday = AppState(
            items = listOf(
                BudgetItem(
                    id = "turo",
                    name = "Turo",
                    amountCents = 40_000L,
                    dueDate = Dates.key(tuesday),
                    recurrence = Recurrence.ONE_TIME,
                ),
            ),
            skipped = setOf(Dates.key(tuesday.minusDays(1))),
            settings = Settings(
                gasAllowanceCents = 0L,
                foodAllowanceCents = 0L,
                drivingDays = monToSat + DayOfWeek.SUNDAY,
            ),
        )
        val pressure = TargetEngine.compute(skippedMonday, sunday, LocalTime.of(20, 0)).items.single()

        assertEquals(1, pressure.nightsBeforeDue)
        assertEquals(40_000L, pressure.perNightCents)
        assertEquals(listOf(sunday), pressure.fundingNights)
        // The reason one night is carrying it is the skipped night, and the card can say so.
        assertEquals(listOf(tuesday.minusDays(1)), pressure.droppedNights)
    }

    @Test
    fun `a bill with one night left says so, and that night carries it`() {
        val target = TargetEngine.compute(state(monToSat), sunday, LocalTime.of(20, 0))
        val pressure = target.items.single()

        assertEquals(1, pressure.nightsBeforeDue)
        assertEquals(40_000L, pressure.perNightCents)
        val carrying = target.week.filter { it.dueCents > 0L }
        assertEquals(1, carrying.size)
        assertEquals(tuesday.minusDays(1), carrying.single().date)
        assertTrue("nothing is due on a rest night", carrying.single().isNight)
    }
}
