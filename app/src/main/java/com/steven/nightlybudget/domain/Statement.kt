package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * A pay week written down as plain text the driver can keep or hand to someone else. It is the same
 * arithmetic the settle-up card shows — what came in, what went out, what is left — and nothing more:
 * no advice, no tax treatment, just the week as it was logged.
 */
object Statement {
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
            DomainText.t(
                "Hours on the clock  ${hoursLabel(minutes)}",
                "Horas en el reloj  ${hoursLabel(minutes)}",
            ),
            DomainText.t(
                "Paid per hour       ${Money.format(earned * 60L / minutes)}",
                "Pago por hora       ${Money.format(earned * 60L / minutes)}",
            ),
        )
    }

    fun week(state: AppState, close: WeekClose): String = buildString {
        appendLine(DomainText.t("Gig Budget · week statement", "Gig Budget · resumen semanal"))
        appendLine("${Dates.short(close.start)} – ${Dates.short(close.end)}")
        appendLine()
        appendLine(
            DomainText.t(
                "Asked for        ${Money.format(close.targetCents)}",
                "Meta pedida      ${Money.format(close.targetCents)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Earned           ${Money.format(close.earnedCents)}",
                "Ganado           ${Money.format(close.earnedCents)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Gas & food       ${Money.format(close.spentCents)}",
                "Gasolina y comida ${Money.format(close.spentCents)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Net              ${Money.format(close.netCents)}",
                "Neto             ${Money.format(close.netCents)}",
            ),
        )
        if (close.carryCents > 0L) {
            appendLine(
                DomainText.t(
                    "Carried in       ${Money.format(close.carryCents)}",
                    "Arrastre         ${Money.format(close.carryCents)}",
                ),
            )
        }
        appendLine(
            if (close.surplusCents > 0L) {
                DomainText.t(
                    "Over target      ${Money.format(close.surplusCents)}",
                    "Sobre la meta    ${Money.format(close.surplusCents)}",
                )
            } else {
                DomainText.t(
                    "Short of target  ${Money.format(close.gapCents)}",
                    "Bajo la meta     ${Money.format(close.gapCents)}",
                )
            },
        )
        appendLine()
        appendLine(DomainText.t("Nights", "Noches"))
        val nights = nightsIn(state, close.start, close.end)
        if (nights.isEmpty()) {
            appendLine(DomainText.t("None logged.", "No hay noches registradas."))
        } else {
            nights.forEach { shift ->
                val date = Dates.parse(shift.date)
                appendLine(
                    (date?.let { Dates.short(it) } ?: shift.date) +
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
            DomainText.t(
                "Next week asks ${Money.format(close.nextWeekCents)}" +
                    if (close.nextWeekNights > 0) " over ${close.nextWeekNights} nights." else ".",
                "La próxima semana pide ${Money.format(close.nextWeekCents)}" +
                    if (close.nextWeekNights > 0) {
                        " en ${close.nextWeekNights} noche${if (close.nextWeekNights == 1) "" else "s"}."
                    } else {
                        "."
                    },
            ),
        )
        appendLine()
        appendLine(
            DomainText.t(
                "Written ${Dates.short(close.today)} from the nights logged in the app.",
                "Escrito el ${Dates.short(close.today)} con las noches registradas en la app.",
            ),
        )
    }

    /**
     * The same night log over a range, for the people who ask what the work pays: a rental company,
     * a landlord, a lender. Takings, tips, costs and miles exactly as logged — a record, not a tax
     * document, and no advice about what any of it is for.
     */
    fun period(state: AppState, start: LocalDate, end: LocalDate): String = buildString {
        appendLine(DomainText.t("Gig Budget · earnings statement", "Gig Budget · resumen de ganancias"))
        appendLine("${Dates.short(start)} – ${Dates.short(end)}")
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
        appendLine(
            DomainText.t(
                "Nights worked    ${rows.size}",
                "Noches trabajadas ${rows.size}",
            ),
        )
        appendLine(
            DomainText.t(
                "Earned           ${Money.format(earned)}",
                "Ganado           ${Money.format(earned)}",
            ),
        )
        appendLine("  Uber           ${Money.format(uber)}")
        appendLine("  Lyft           ${Money.format(lyft)}")
        if (tips > 0L) {
            appendLine(
                DomainText.t(
                    "  of which tips  ${Money.format(tips)}",
                    "  de propinas    ${Money.format(tips)}",
                ),
            )
        }
        appendLine(
            DomainText.t(
                "Gas              ${Money.format(gas)}",
                "Gasolina         ${Money.format(gas)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Food             ${Money.format(food)}",
                "Comida           ${Money.format(food)}",
            ),
        )
        if (other > 0L) {
            appendLine(
                DomainText.t(
                    "Tolls & parking  ${Money.format(other)}",
                    "Peajes y estacionamiento ${Money.format(other)}",
                ),
            )
        }
        appendLine(
            DomainText.t(
                "Net              ${Money.format(earned - gas - food - other)}",
                "Neto             ${Money.format(earned - gas - food - other)}",
            ),
        )
        appendLine(
            DomainText.t(
                "Miles driven     ${Coach.tenthsToMiles(miles)} mi",
                "Millas manejadas ${Coach.tenthsToMiles(miles)} mi",
            ),
        )
        hoursLines(rows).forEach { appendLine(it) }
        appendLine()
        appendLine(
            DomainText.t(
                "Per night        " +
                    Money.format(if (rows.isEmpty()) 0L else earned / rows.size),
                "Por noche        " +
                    Money.format(if (rows.isEmpty()) 0L else earned / rows.size),
            ),
        )
        appendLine()
        appendLine(
            DomainText.t(
                "The nights as logged in the app. Takings, tips, costs and miles; not a tax document.",
                "Las noches registradas en la app. Ingresos, propinas, costos y millas; no es un documento fiscal.",
            ),
        )
    }

    private fun hoursLabel(minutes: Int): String =
        if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"
}
