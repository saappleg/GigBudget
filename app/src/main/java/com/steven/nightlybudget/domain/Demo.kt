package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * A week of invented figures for showing the app to someone, or for seeing what a populated month
 * looks like before entering real numbers. It is explicit: the driver loads it, and "Clear all data"
 * returns the app to an empty install.
 */
object Demo {
    fun state(today: LocalDate = LocalDate.now()): AppState {
        fun night(daysAgo: Long, uber: Long, lyft: Long) = Shift(
            id = "demo-shift-$daysAgo",
            date = Dates.key(today.minusDays(daysAgo)),
            uberCents = uber,
            lyftCents = lyft,
            uberTipsCents = if (uber > 0L) 250L else 0L,
            lyftTipsCents = if (lyft > 0L) 150L else 0L,
            gasCents = 1_800L,
            foodCents = 900L,
            milesTenths = 1_120,
        )

        val nights = listOf(
            night(1, 18_240, 9_310),
            night(2, 15_900, 11_450),
            night(4, 22_100, 6_200),
            night(5, 12_700, 8_050),
            night(6, 19_800, 10_100),
        )
        // Every logged night leaves a money move, so the Weeks hero reads the same demo as the
        // nights it shows instead of an empty kept figure.
        val moves = nights.map { shift ->
            val date = Dates.parse(shift.date) ?: today
            MoneyActivity(
                id = "demo-activity-${shift.id}",
                recordedAtMillis = date.atTime(23, 0)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                description = DomainText.t(
                    "Shift logged · ${shift.date}",
                    "Turno registrado · ${shift.date}",
                ),
                changes = mapOf(
                    Account.UBER to shift.uberCents + shift.uberTipsCents,
                    Account.LYFT to shift.lyftCents + shift.lyftTipsCents,
                    Account.BANK to -(shift.gasCents + shift.foodCents),
                ),
            )
        }

        val rentDue = today.plusDays(6)
        return AppState(
            balances = mapOf(
                Account.CASH to 6_000L,
                Account.BANK to 84_250L,
                Account.UBER to 31_480L,
                Account.LYFT to 12_015L,
            ),
            items = listOf(
                BudgetItem(
                    id = "demo-rent",
                    name = "Rent",
                    amountCents = 145_000L,
                    dueDate = Dates.key(rentDue),
                    recurrence = Recurrence.MONTHLY,
                ),
                BudgetItem(
                    id = "demo-phone",
                    name = "Phone",
                    amountCents = 8_400L,
                    dueDate = Dates.key(today.plusDays(2)),
                    recurrence = Recurrence.MONTHLY,
                ),
                BudgetItem(
                    id = "demo-insurance",
                    name = "Rideshare insurance",
                    amountCents = 21_900L,
                    dueDate = Dates.key(today.plusDays(11)),
                    recurrence = Recurrence.MONTHLY,
                ),
            ),
            shifts = nights,
            activity = moves,
            fillUps = listOf(
                FillUp(
                    id = "demo-fill-1",
                    date = Dates.key(today.minusDays(2)),
                    odometerTenths = 842_310,
                    gallonsThousandths = 11_550,
                    costCents = 4_120L,
                ),
                FillUp(
                    id = "demo-fill-2",
                    date = Dates.key(today.minusDays(6)),
                    odometerTenths = 840_980,
                    gallonsThousandths = 12_100,
                    costCents = 4_380L,
                ),
            ),
            quests = listOf(
                Quest(
                    id = "demo-quest",
                    title = "Weekend warrior",
                    platform = Account.UBER,
                    ridesTarget = 12,
                    ridesDone = 7,
                    bonusCents = 2_500L,
                    expires = Dates.key(today.plusDays(3)),
                ),
            ),
            settings = Settings(
                onboarded = true,
                drivingDays = setOf(
                    DayOfWeek.MONDAY,
                    DayOfWeek.TUESDAY,
                    DayOfWeek.WEDNESDAY,
                    DayOfWeek.THURSDAY,
                    DayOfWeek.FRIDAY,
                    DayOfWeek.SATURDAY,
                ),
            ),
        )
    }
}
