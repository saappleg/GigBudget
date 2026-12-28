package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * A pay week read as a closing statement: what it asked for, what it brought in, what it left over
 * or fell short by, and what the next week will ask for once any gap carries into it.
 *
 * Nothing here is new bookkeeping. The engine already carries a short week into the next one; this
 * simply shows the driver the arithmetic instead of letting it happen off-screen.
 */
data class WeekClose(
    val start: LocalDate,
    val end: LocalDate,
    val today: LocalDate,
    val targetCents: Long,
    val earnedCents: Long,
    val spentCents: Long,
    val nightsWorked: Int,
    val nightsPlanned: Int,
    val carryCents: Long,
    val nextWeekCents: Long,
    val nextWeekNights: Int,
) {
    val netCents: Long get() = earnedCents - spentCents
    val gapCents: Long get() = (targetCents - netCents).coerceAtLeast(0L)
    val surplusCents: Long get() = (netCents - targetCents).coerceAtLeast(0L)

    /** Days of this pay week still to run, today included. */
    val daysLeft: Int get() = (ChronoUnit.DAYS.between(today, end) + 1).toInt().coerceAtLeast(0)

    /** The last two days are when a week is actually closed, so the card says so. */
    val closing: Boolean get() = daysLeft <= 2

    val perNightNextCents: Long
        get() = if (nextWeekNights <= 0) 0L else (nextWeekCents + nextWeekNights - 1) / nextWeekNights

    /** What this week came to, in one line. */
    val headline: String
        get() = when {
            nightsWorked == 0 && targetCents <= 0L ->
                DomainText.t("Nothing logged this week", "Nada registrado esta semana")
            nightsWorked == 0 -> DomainText.t(
                "${Money.format(targetCents)} was due · nothing logged yet",
                "Faltaban ${Money.format(targetCents)} · aún no hay nada registrado",
            )
            surplusCents > 0L -> DomainText.t(
                "${Money.format(surplusCents)} over the week's target",
                "${Money.format(surplusCents)} por encima de la meta de la semana",
            )
            gapCents > 0L -> DomainText.t(
                "${Money.format(gapCents)} short of the week's target",
                "${Money.format(gapCents)} por debajo de la meta de la semana",
            )
            else -> DomainText.t(
                "Landing exactly on the week's target",
                "Justo en la meta de la semana",
            )
        }

    /** The working, so the headline can be checked instead of trusted. */
    val detail: String
        get() = DomainText.t(
            "${Money.format(earnedCents)} earned · ${Money.format(spentCents)} gas & food " +
                "· ${Money.format(targetCents)} to make over $nightsPlanned " +
                "night${if (nightsPlanned == 1) "" else "s"}",
            "${Money.format(earnedCents)} ganados · ${Money.format(spentCents)} de gasolina y comida " +
                "· ${Money.format(targetCents)} por hacer en $nightsPlanned " +
                "noche${if (nightsPlanned == 1) "" else "s"}",
        )
}

object SettleUp {
    /**
     * Closes the pay week containing [today]. Next week's figure comes from the engine itself, so a
     * gap that carries over is already inside it rather than added on top here.
     */
    fun of(state: AppState, target: TargetResult): WeekClose {
        val week = target.weekSummary
        val actualNow = LocalDateTime.now()
        val next = TargetEngine.compute(
            state,
            week.end.plusDays(1),
            LocalTime.now(),
            actualNow,
        ).weekSummary
        return WeekClose(
            start = week.start,
            end = week.end,
            today = target.today,
            targetCents = week.targetCents,
            earnedCents = week.earnedCents,
            spentCents = week.spentCents,
            nightsWorked = state.shifts.count { shift ->
                val date = Dates.parse(shift.date)
                date != null && shift.earningsCents > 0L &&
                    !date.isBefore(week.start) && !date.isAfter(week.end)
            },
            nightsPlanned = week.nightsLeft,
            carryCents = week.carriedCents,
            nextWeekCents = next.targetCents,
            nextWeekNights = next.nightsLeft,
        )
    }
}
