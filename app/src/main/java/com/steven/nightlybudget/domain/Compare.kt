package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * One pay week reduced to the handful of figures that are worth comparing week to week. Kept
 * separate from [Insights] because a comparison needs two windows of the same shape, and the
 * six-week read is built for totals rather than for one week against the one before it.
 */
data class WeekSlice(
    val start: LocalDate,
    val end: LocalDate,
    val earnedCents: Long,
    val gasCents: Long,
    val foodCents: Long,
    val otherCents: Long,
    val nights: Int,
    val minutes: Int,
    val offers: Int,
    val accepted: Int,
) {
    val spentCents: Long get() = gasCents + foodCents + otherCents
    val netCents: Long get() = earnedCents - spentCents
    val perHourCents: Long get() = if (minutes <= 0) 0L else earnedCents * 60L / minutes
    val hasHours: Boolean get() = minutes > 0
    val foodPerNightCents: Long get() = if (nights <= 0) 0L else foodCents / nights
    val gasPerNightCents: Long get() = if (nights <= 0) 0L else gasCents / nights
    val acceptancePercent: Int? get() = if (offers <= 0) null else accepted * 100 / offers
    val isEmpty: Boolean get() = nights == 0 && earnedCents <= 0L
}

/**
 * One line of the comparison. [better] is null when the change is neither good nor bad on its own
 * (more nights worked is more money and more tiredness), so the card can colour only what it knows.
 */
data class Change(
    val label: String,
    val before: String,
    val now: String,
    val delta: String,
    val better: Boolean?,
)

data class WeekCompare(
    val current: WeekSlice,
    val previous: WeekSlice,
    val changes: List<Change>,
) {
    /** A comparison needs work on both sides; one empty week is not a trend. */
    val comparable: Boolean get() = !current.isEmpty && !previous.isEmpty
    val improved: Int get() = changes.count { it.better == true }
    val worsened: Int get() = changes.count { it.better == false }

    val headline: String
        get() = when {
            previous.isEmpty && current.isEmpty -> DomainText.t(
                "Nothing logged in either week yet",
                "Aún no hay nada registrado en ninguna de las dos semanas",
            )
            previous.isEmpty -> DomainText.t(
                "Last week has nothing logged to compare against",
                "La semana pasada no tiene nada registrado para comparar",
            )
            current.isEmpty -> DomainText.t(
                "Nothing logged this week yet",
                "Aún no hay nada registrado esta semana",
            )
            improved == 0 && worsened == 0 -> DomainText.t(
                "This week is level with last week",
                "Esta semana está igual que la semana pasada",
            )
            improved > worsened -> DomainText.t(
                "Better than last week on $improved of ${changes.size}",
                "Mejor que la semana pasada en $improved de ${changes.size}",
            )
            worsened > improved -> DomainText.t(
                "Weaker than last week on $worsened of ${changes.size}",
                "Peor que la semana pasada en $worsened de ${changes.size}",
            )
            else -> DomainText.t(
                "Mixed: $improved better, $worsened worse than last week",
                "Mixto: $improved mejor y $worsened peor que la semana pasada",
            )
        }
}

/**
 * The same pay week read twice: this one and the one before. The app has plenty of cards that
 * describe the present; this is the only one that says whether the present is getting better.
 */
object Compare {
    fun weeks(state: AppState, today: LocalDate): WeekCompare {
        val payoutDay = state.settings.payoutDay
        val start = Dates.payWeekStart(today, payoutDay)
        val previousStart = start.minusWeeks(1)
        val current = slice(state, start)
        val previous = slice(state, previousStart)
        return WeekCompare(current, previous, changes(current, previous))
    }

    private fun slice(state: AppState, start: LocalDate): WeekSlice {
        val end = start.plusDays(6)
        val rows = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            !date.isBefore(start) && !date.isAfter(end)
        }
        val offers = state.offers.filter { offer ->
            val date = Dates.parse(offer.date) ?: return@filter false
            !date.isBefore(start) && !date.isAfter(end)
        }
        return WeekSlice(
            start = start,
            end = end,
            earnedCents = rows.sumOf { it.earningsCents },
            gasCents = state.spentGasBetween(start, end),
            foodCents = rows.sumOf { it.foodCents },
            otherCents = rows.sumOf { it.otherCents },
            nights = rows.count { it.earningsCents > 0L },
            minutes = rows.sumOf { it.minutes },
            offers = offers.size,
            accepted = offers.count { it.accepted },
        )
    }

    private fun changes(now: WeekSlice, before: WeekSlice): List<Change> = buildList {
        val netDiff = now.netCents - before.netCents
        add(
            Change(
                label = DomainText.t("Net", "Neto"),
                before = Money.format(before.netCents),
                now = Money.format(now.netCents),
                delta = moneyDelta(now.netCents, before.netCents),
                better = when {
                    netDiff == 0L -> null
                    netDiff > 0L -> true
                    else -> false
                },
            ),
        )
        if (now.hasHours && before.hasHours) {
            val rateDiff = now.perHourCents - before.perHourCents
            add(
                Change(
                    label = DomainText.t("Paid hour", "Pago por hora"),
                    before = DomainText.t(
                        "${Money.format(before.perHourCents)}/hr",
                        "${Money.format(before.perHourCents)}/hora",
                    ),
                    now = DomainText.t(
                        "${Money.format(now.perHourCents)}/hr",
                        "${Money.format(now.perHourCents)}/hora",
                    ),
                    delta = moneyDelta(now.perHourCents, before.perHourCents),
                    better = when {
                        rateDiff == 0L -> null
                        rateDiff > 0L -> true
                        else -> false
                    },
                ),
            )
        }
        if (now.nights > 0 && before.nights > 0) {
            add(
                Change(
                    label = DomainText.t("Food a night", "Comida por noche"),
                    before = Money.format(before.foodPerNightCents),
                    now = Money.format(now.foodPerNightCents),
                    delta = moneyDelta(now.foodPerNightCents, before.foodPerNightCents),
                    // Spending less on food is better, so the sign is inverted on purpose.
                    better = when {
                        now.foodPerNightCents == before.foodPerNightCents -> null
                        now.foodPerNightCents < before.foodPerNightCents -> true
                        else -> false
                    },
                ),
            )
            add(
                Change(
                    label = DomainText.t("Gas a night", "Gasolina por noche"),
                    before = Money.format(before.gasPerNightCents),
                    now = Money.format(now.gasPerNightCents),
                    delta = moneyDelta(now.gasPerNightCents, before.gasPerNightCents),
                    better = when {
                        now.gasPerNightCents == before.gasPerNightCents -> null
                        now.gasPerNightCents < before.gasPerNightCents -> true
                        else -> false
                    },
                ),
            )
        }
        val nowRate = now.acceptancePercent
        val beforeRate = before.acceptancePercent
        if (nowRate != null && beforeRate != null) {
            val points = nowRate - beforeRate
            add(
                Change(
                    label = DomainText.t("Offers taken", "Ofertas aceptadas"),
                    before = "$beforeRate%",
                    now = "$nowRate%",
                    delta = when {
                        points == 0 -> DomainText.t("no change", "sin cambio")
                        points > 0 -> DomainText.t("+$points pts", "+$points puntos")
                        else -> DomainText.t("−${-points} pts", "−${-points} puntos")
                    },
                    better = when {
                        points == 0 -> null
                        points > 0 -> true
                        else -> false
                    },
                ),
            )
        }
        val nights = now.nights - before.nights
        add(
            Change(
                label = DomainText.t("Nights worked", "Noches trabajadas"),
                before = before.nights.toString(),
                now = now.nights.toString(),
                delta = when {
                    nights == 0 -> DomainText.t("no change", "sin cambio")
                    nights > 0 -> "+$nights"
                    else -> "−${-nights}"
                },
                better = null,
            ),
        )
    }

    private fun moneyDelta(now: Long, before: Long): String {
        val diff = now - before
        return when {
            diff == 0L -> DomainText.t("no change", "sin cambio")
            diff > 0L -> "+${Money.format(diff)}"
            else -> "−${Money.format(-diff)}"
        }
    }
}
