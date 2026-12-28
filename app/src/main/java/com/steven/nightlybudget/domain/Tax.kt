package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * A tax envelope: a share of what the driving has brought in since the last estimated payment, and the
 * date the next one is due.
 *
 * This is deliberately not tax advice and not an accountant. It does one arithmetic thing the driver
 * would otherwise do by hand: hold back a percentage of the earnings that have landed since the last
 * deadline, and say how many driving nights are left to find it. The percentage is the driver's own
 * number, and nothing here guesses a bracket, a deduction or a state.
 */
data class TaxReading(
    val percent: Int,
    val periodStart: LocalDate,
    val dueDate: LocalDate,
    val grossCents: Long,
    val setAsideCents: Long,
    /** Driving nights from today to the night before the deadline. */
    val nightsUntilDue: Int,
    /** [setAsideCents] read over those nights, rounded up so a night never lands short. */
    val perNightCents: Long,
) {
    val enabled: Boolean get() = percent > 0
    val hasEarnings: Boolean get() = grossCents > 0L
    val periodLabel: String
        get() = DomainText.t(
            "since ${Dates.short(periodStart)}",
            "desde el ${Dates.short(periodStart)}",
        )
    val dueLabel: String
        get() = DomainText.t(
            "due ${Dates.withYear(dueDate)}",
            "vence el ${Dates.withYear(dueDate)}",
        )
}

object Tax {
    /**
     * The four estimated-payment dates a US driver pays, and the period each one settles: everything
     * earned since the previous one. Jan 15 settles September's payment onward, which is why the
     * envelope runs from a date rather than from a neat calendar quarter.
     */
    private val deadlines = listOf(1 to 15, 4 to 15, 6 to 15, 9 to 15)

    /** Every deadline in [year], oldest first. */
    private fun inYear(year: Int): List<LocalDate> =
        deadlines.map { (month, day) -> LocalDate.of(year, month, day) }

    /** The first deadline on or after [today]. */
    fun nextDue(today: LocalDate): LocalDate {
        val candidates = inYear(today.year - 1) + inYear(today.year) + inYear(today.year + 1)
        return candidates.firstOrNull { !it.isBefore(today) } ?: inYear(today.year + 2).first()
    }

    /** The last deadline before [today], which is where the current envelope starts counting. */
    fun previousDue(today: LocalDate): LocalDate {
        val candidates = inYear(today.year - 1) + inYear(today.year)
        return candidates.lastOrNull { it.isBefore(today) } ?: inYear(today.year - 1).first()
    }

    fun reading(state: AppState, today: LocalDate): TaxReading {
        val percent = state.settings.taxPercent.coerceIn(0, 40)
        val due = nextDue(today)
        // The day after the last payment: money that has landed since then has not been paid on yet.
        // A payment the driver recorded pushes that start later, so an early payment stops the ask.
        val afterDeadline = previousDue(today).plusDays(1)
        val paidThrough = Dates.parse(state.settings.taxPaidThrough)
        val start = paidThrough?.plusDays(1)?.takeIf { it.isAfter(afterDeadline) } ?: afterDeadline
        val gross = state.shifts.sumOf { shift ->
            val date = Dates.parse(shift.date) ?: return@sumOf 0L
            if (date.isBefore(start) || date.isAfter(today)) 0L else shift.earningsCents.coerceAtLeast(0L)
        }
        val setAside = gross * percent / 100L
        val nights = Schedule.nightsThrough(state, today, due.minusDays(1)).size
        return TaxReading(
            percent = percent,
            periodStart = start,
            dueDate = due,
            grossCents = gross,
            setAsideCents = setAside,
            nightsUntilDue = nights,
            perNightCents = if (nights <= 0) 0L else (setAside + nights - 1) / nights,
        )
    }
}
