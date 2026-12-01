package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A pay week written down as plain text the driver can keep or hand to someone else. It is the same
 * arithmetic the settle-up card shows — what came in, what went out, what is left — and nothing more:
 * no advice, no tax treatment, just the week as it was logged.
 */
object Statement {
    private val DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

    /** Every logged night inside the range, oldest first: the one filter both statements read. */
    private fun nightsIn(state: AppState, start: LocalDate, end: LocalDate): List<Shift> =
        state.shifts
            .filter { shift ->
                val date = Dates.parse(shift.date) ?: return@filter false
                !date.isBefore(start) && !date.isAfter(end) && shift.earningsCents > 0L
            }
            .sortedBy { it.date }

    /** The hours the nights carried and what they paid, or nothing when they carry no clock. */
    private fun hoursLines(nights: List<Shift>): List<String> {
        val minutes = nights.sumOf { it.minutes }
        if (minutes <= 0) return emptyList()
        val earned = nights.sumOf { it.earningsCents }
        return listOf(
            "Hours on the clock  ${hoursLabel(minutes)}",
            "Paid per hour       ${Money.format(earned * 60L / minutes)}",
        )
    }

    fun week(state: AppState, close: WeekClose): String = buildString {
        appendLine("Gig Budget · week statement")
        appendLine("${DAY.format(close.start)} – ${DAY.format(close.end)}")
        appendLine()
        appendLine("Asked for        ${Money.format(close.targetCents)}")
        appendLine("Earned           ${Money.format(close.earnedCents)}")
        appendLine("Gas & food       ${Money.format(close.spentCents)}")
        appendLine("Net              ${Money.format(close.netCents)}")
        if (close.carryCents > 0L) appendLine("Carried in       ${Money.format(close.carryCents)}")
        appendLine(
            if (close.surplusCents > 0L) {
                "Over target      ${Money.format(close.surplusCents)}"
            } else {
                "Short of target  ${Money.format(close.gapCents)}"
            },
        )
        appendLine()
        appendLine("Nights")
        val nights = nightsIn(state, close.start, close.end)
        if (nights.isEmpty()) {
            appendLine("None logged.")
        } else {
            nights.forEach { shift ->
                val date = Dates.parse(shift.date)
                appendLine(
                    (date?.let { DAY.format(it) } ?: shift.date) +
                        "   ${Money.format(shift.earningsCents)}" +
                        "   Uber ${Money.format(shift.uberCents + shift.uberTipsCents)}" +
                        " · Lyft ${Money.format(shift.lyftCents + shift.lyftTipsCents)}" +
                        if (shift.minutes > 0) " · ${hoursLabel(shift.minutes)}" else "",
                )
            }
            val hours = hoursLines(nights)
            if (hours.isNotEmpty()) {
                appendLine()
                hours.forEach { appendLine(it) }
            }
        }
        appendLine()
        appendLine(
            "Next week asks ${Money.format(close.nextWeekCents)}" +
                if (close.nextWeekNights > 0) " over ${close.nextWeekNights} nights." else ".",
        )
        appendLine()
        appendLine("Written ${DAY.format(close.today)} from the nights logged in the app.")
    }

    /**
     * The same night log over a range, for the people who ask what the work pays: a rental company,
     * a landlord, a lender. Takings, tips, costs and miles exactly as logged — a record, not a tax
     * document, and no advice about what any of it is for.
     */
    fun period(state: AppState, start: LocalDate, end: LocalDate): String = buildString {
        appendLine("Gig Budget · earnings statement")
        appendLine("${DAY.format(start)} – ${DAY.format(end)}")
        appendLine()
        val rows = nightsIn(state, start, end)
        val earned = rows.sumOf { it.earningsCents }
        val uber = rows.sumOf { it.uberCents + it.uberTipsCents }
        val lyft = rows.sumOf { it.lyftCents + it.lyftTipsCents }
        val tips = rows.sumOf { it.tipsCents }
        val gas = state.spentGasBetween(start, end)
        val food = rows.sumOf { it.foodCents }
        val other = rows.sumOf { it.otherCents }
        val miles = rows.sumOf { it.milesTenths }
        appendLine("Nights worked    ${rows.size}")
        appendLine("Earned           ${Money.format(earned)}")
        appendLine("  Uber           ${Money.format(uber)}")
        appendLine("  Lyft           ${Money.format(lyft)}")
        if (tips > 0L) appendLine("  of which tips  ${Money.format(tips)}")
        appendLine("Gas              ${Money.format(gas)}")
        appendLine("Food             ${Money.format(food)}")
        if (other > 0L) appendLine("Tolls & parking  ${Money.format(other)}")
        appendLine("Net              ${Money.format(earned - gas - food - other)}")
        appendLine("Miles driven     ${Coach.tenthsToMiles(miles)} mi")
        hoursLines(rows).forEach { appendLine(it) }
        appendLine()
        appendLine(
            "Per night        " +
                Money.format(if (rows.isEmpty()) 0L else earned / rows.size),
        )
        appendLine()
        appendLine("The nights as logged in the app. Takings, tips, costs and miles; not a tax document.")
    }

    private fun hoursLabel(minutes: Int): String =
        if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"
}
