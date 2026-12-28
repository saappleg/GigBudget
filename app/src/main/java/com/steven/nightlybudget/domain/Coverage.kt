package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One input a reading needs, what is missing from it, and what that costs the numbers. */
data class CoverageGap(val title: String, val detail: String, val effect: String)

/**
 * How complete the log is, over the pay weeks the other readings look at.
 *
 * Every card in the app is downstream of five inputs: the miles on a night, its hours, the offers
 * logged, the odometer on a fill-up and a balance that has been checked against reality. A missing
 * input does not look like a bug — it looks like a confident number that happens to be low. The
 * health check repairs what the app controls; this says what the driver has not told it, and which
 * of the readings is therefore a floor rather than a fact.
 */
data class CoverageReading(val weeks: Int, val nights: Int, val gaps: List<CoverageGap>) {
    val complete: Boolean get() = gaps.isEmpty()

    val headline: String
        get() = when {
            nights == 0 -> DomainText.t(
                "Log a night and this says which figures the readings are still missing.",
                "Registra una noche y esto dirá qué cifras aún faltan en los resúmenes.",
            )
            complete -> DomainText.t(
                "Every night in the last $weeks pay weeks carries what the readings need.",
                if (weeks == 1) "Cada noche de la última semana de pago tiene lo que los resúmenes necesitan."
                else "Cada noche de las últimas $weeks semanas de pago tiene lo que los resúmenes necesitan.",
            )
            gaps.size == 1 -> DomainText.t(
                "One figure is missing from the last $weeks pay weeks.",
                if (weeks == 1) "Falta una cifra en la última semana de pago."
                else "Falta una cifra en las últimas $weeks semanas de pago.",
            )
            else -> DomainText.t(
                "${gaps.size} figures are missing from the last $weeks pay weeks.",
                if (weeks == 1) "Faltan ${gaps.size} cifras en la última semana de pago."
                else "Faltan ${gaps.size} cifras en las últimas $weeks semanas de pago.",
            )
        }
}

object Coverage {
    const val DEFAULT_WEEKS = 4

    /** A week without a balance check is long enough for a mistyped payout to skew every target. */
    const val STALE_DAYS = 7

    fun read(state: AppState, today: LocalDate, weeks: Int = DEFAULT_WEEKS): CoverageReading {
        val span = weeks.coerceIn(1, 26)
        val start = Dates.payWeekStart(today, state.settings.payoutDay)
            .minusWeeks((span - 1).toLong())
        val end = start.plusWeeks(span.toLong()).minusDays(1)

        fun inside(date: String?): Boolean {
            val parsed = Dates.parse(date) ?: return false
            return !parsed.isBefore(start) && !parsed.isAfter(end)
        }

        val nights = state.shifts.filter { inside(it.date) && it.earningsCents > 0L }
        // Nothing logged and nothing on the books is a fresh install, not a gap: naming the balance
        // check there would tell a driver who just finished setup that they have not started.
        if (nights.isEmpty() && state.items.none { !it.closed }) {
            return CoverageReading(weeks = span, nights = 0, gaps = emptyList())
        }
        val noMiles = nights.count { it.milesTenths <= 0 }
        val noHours = nights.count { it.minutes <= 0 }
        val fills = state.fillUps.filter { inside(it.date) }
        val noOdometer = fills.count { it.odometerTenths <= 0 }
        val offers = state.offers.filter { inside(it.date) }
        val undated = state.items.count { !it.closed && it.due == null }
        val checkedDays = state.settings.lastReconciledMillis.takeIf { it > 0L }?.let { millis ->
            val checked = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
            ChronoUnit.DAYS.between(checked, today).coerceAtLeast(0L)
        }

        val gaps = buildList {
            if (noMiles > 0) add(
                CoverageGap(
                    title = DomainText.t("Miles", "Millas"),
                    detail = DomainText.t(
                        "$noMiles of ${nights.size} nights have no miles",
                        if (noMiles == 1) "1 de ${nights.size} noches no tiene millas"
                        else "$noMiles de ${nights.size} noches no tienen millas",
                    ),
                    effect = DomainText.t(
                        "Wear, the all-in cost of a mile and the deadhead split are low by " +
                            "however far those nights went.",
                        "El desgaste, el costo total por milla y el reparto de millas en vacío " +
                            "quedan bajos según lo lejos que fueron esas noches.",
                    ),
                ),
            )
            if (noHours > 0) add(
                CoverageGap(
                    title = DomainText.t("Hours", "Horas"),
                    detail = DomainText.t(
                        "$noHours of ${nights.size} nights have no hours",
                        if (noHours == 1) "1 de ${nights.size} noches no tiene horas"
                        else "$noHours de ${nights.size} noches no tienen horas",
                    ),
                    effect = DomainText.t(
                        "Those nights have no hourly rate, so the week's paid hour and the worst " +
                            "paid hour are read from the nights that do.",
                        "Esas noches no tienen tarifa por hora, así que la hora pagada de la semana " +
                            "y la peor hora pagada se leen de las noches que sí las tienen.",
                    ),
                ),
            )
            if (offers.isEmpty() && nights.isNotEmpty()) add(
                CoverageGap(
                    title = DomainText.t("Offers", "Ofertas"),
                    detail = DomainText.t(
                        "No offers logged in these weeks",
                        "No hay ofertas registradas en estas semanas",
                    ),
                    effect = DomainText.t(
                        "The offer floor is still the coach's recommendation rather than what " +
                            "your own offers taught it.",
                        "El umbral de ofertas sigue siendo la recomendación del coach y no lo que " +
                            "tus propias ofertas le enseñaron.",
                    ),
                ),
            )
            if (noOdometer > 0) add(
                CoverageGap(
                    title = DomainText.t("Odometer", "Odómetro"),
                    detail = DomainText.t(
                        "$noOdometer of ${fills.size} fill-ups have no odometer",
                        if (noOdometer == 1) "1 de ${fills.size} tanqueos no tiene odómetro"
                        else "$noOdometer de ${fills.size} tanqueos no tienen odómetro",
                    ),
                    effect = DomainText.t(
                        "Miles per gallon cannot be measured, so a gas car's cost of a mile " +
                            "stays blank until two full tanks carry one.",
                        "No se pueden medir las millas por galón, así que el costo por milla de un " +
                            "auto de gasolina queda en blanco hasta que dos tanques llenos tengan odómetro.",
                    ),
                ),
            )
            if (checkedDays == null) add(
                CoverageGap(
                    title = DomainText.t("Balances", "Saldos"),
                    detail = DomainText.t(
                        "Never checked against the real accounts",
                        "Nunca se compararon con las cuentas reales",
                    ),
                    effect = DomainText.t(
                        "Every target starts from a balance nobody has confirmed.",
                        "Cada meta parte de un saldo que nadie ha confirmado.",
                    ),
                ),
            ) else if (checkedDays >= STALE_DAYS) add(
                CoverageGap(
                    title = DomainText.t("Balances", "Saldos"),
                    detail = DomainText.t(
                        "Last checked $checkedDays days ago",
                        if (checkedDays == 1L) "Última revisión hace 1 día"
                        else "Última revisión hace $checkedDays días",
                    ),
                    effect = DomainText.t(
                        "A payout or a payment since then is missing from the money the night " +
                            "is measured against.",
                        "Un pago o un gasto desde entonces falta en el dinero contra el que se " +
                            "mide la noche.",
                    ),
                ),
            )
            if (undated > 0) add(
                CoverageGap(
                    title = DomainText.t("Bills", "Facturas"),
                    detail = if (undated == 1) {
                        DomainText.t(
                            "1 open bill has no due date",
                            "1 factura abierta no tiene fecha de vencimiento",
                        )
                    } else {
                        DomainText.t(
                            "$undated open bills have no due date",
                            "$undated facturas abiertas no tienen fecha de vencimiento",
                        )
                    },
                    effect = DomainText.t(
                        "A bill without a date never reaches a night, so its money is never " +
                            "planned for.",
                        "Una factura sin fecha nunca llega a una noche, así que su dinero nunca " +
                            "se planea.",
                    ),
                ),
            )
        }
        return CoverageReading(weeks = span, nights = nights.size, gaps = gaps)
    }
}
