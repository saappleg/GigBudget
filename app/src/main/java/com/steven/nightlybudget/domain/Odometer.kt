package com.steven.nightlybudget.domain

import java.time.LocalDate

/** One odometer reading and what recorded it, so a dialog can say where it is measuring from. */
data class OdometerPoint(val tenths: Int, val date: LocalDate, val source: String)

/**
 * What a reading turned into: the miles it measures, the point it was measured from, or the reason
 * it could not be used. A refused reading carries no miles, so a typo can never reach a total.
 */
data class OdometerMiles(val tenths: Int, val from: OdometerPoint?, val problem: String?) {
    val measured: Boolean get() = problem == null && tenths > 0
}

/**
 * The odometer as the honest source of a night's miles.
 *
 * Miles typed at two in the morning are a guess, and every figure built on them inherits the guess:
 * the wear a mile costs, the all-in cost of driving, the share of miles an offer paid for, the
 * year's business mileage. A reading off the dash is a measurement instead. The app already keeps an
 * odometer on every fill-up; this reads the newest one before the night, so one number at close-out
 * gives the night's miles exactly and keeps giving them as the ledger grows.
 *
 * The reading is only ever measured forward from the latest earlier one. It is never inferred, and a
 * reading that goes backwards, repeats, or jumps further than a night could drive is refused with a
 * sentence rather than saved as a number.
 */
object Odometer {
    /**
     * A stretch over 2,000 miles is a mistyped digit rather than driving. It is deliberately generous:
     * a reading taken a week ago can honestly cover a week of nights.
     */
    const val MAX_STRETCH_TENTHS = 20_000

    /**
     * Every reading the document holds, newest first. A night dated [date] is left out: it is the night
     * being measured, so its own reading is never the point it is measured from.
     */
    fun readings(state: AppState, date: LocalDate): List<OdometerPoint> = buildList {
        state.shifts.forEach { shift ->
            val recorded = Dates.parse(shift.date) ?: return@forEach
            if (recorded == date) return@forEach
            if (shift.odometerTenths > 0) {
                add(OdometerPoint(shift.odometerTenths, recorded, DomainText.t("a logged night", "una noche registrada")))
            }
        }
        state.fillUps.forEach { fill ->
            val date = Dates.parse(fill.date) ?: return@forEach
            if (fill.odometerTenths > 0) {
                add(OdometerPoint(fill.odometerTenths, date, DomainText.t("a fill-up", "una carga de gasolina")))
            }
        }
    }.sortedWith(compareByDescending<OdometerPoint> { it.date }.thenBy { it.tenths })

    /**
     * The point a night's miles are measured from: the latest date with a reading at or before
     * [date], and the smallest reading on that date. A fill-up at the start of the night is where the
     * night began, not where it ended, so the smallest reading on the day is the right starting mark.
     */
    fun last(state: AppState, date: LocalDate): OdometerPoint? {
        val points = readings(state, date).filter { !it.date.isAfter(date) }
        val latest = points.maxOfOrNull { it.date } ?: return null
        return points.filter { it.date == latest }.minByOrNull { it.tenths }
    }

    /** The miles a reading gives, or the reason it cannot be used. */
    fun measure(state: AppState, date: LocalDate, tenths: Int): OdometerMiles {
        if (tenths <= 0) return OdometerMiles(0, null, null)
        val from = last(state, date) ?: return OdometerMiles(
            tenths = 0,
            from = null,
            problem = DomainText.t(
                "No earlier reading to measure from — type the miles instead.",
                "No hay una lectura anterior para medir — escribe las millas.",
            ),
        )
        if (tenths < from.tenths) {
            return OdometerMiles(
                tenths = 0,
                from = from,
                problem = DomainText.t(
                    "Below the last reading (${Fuel.odometerText(from.tenths)} mi).",
                    "Está por debajo de la última lectura (${Fuel.odometerText(from.tenths)} mi).",
                ),
            )
        }
        val miles = tenths - from.tenths
        if (miles == 0) {
            return OdometerMiles(
                tenths = 0,
                from = from,
                problem = DomainText.t(
                    "The same as the last reading, so no miles.",
                    "Es igual a la última lectura, así que no hay millas.",
                ),
            )
        }
        if (miles > MAX_STRETCH_TENTHS) {
            return OdometerMiles(
                tenths = 0,
                from = from,
                problem = DomainText.t(
                    "More than ${MAX_STRETCH_TENTHS / 10} miles since " +
                        "${Dates.short(from.date)} — check the reading.",
                    "Más de ${MAX_STRETCH_TENTHS / 10} millas desde " +
                        "el ${Dates.short(from.date)} — revisa la lectura.",
                ),
            )
        }
        return OdometerMiles(miles, from, null)
    }

    /** "Last read 148230.5 mi on Nov 20 (a fill-up)." */
    fun hint(state: AppState, date: LocalDate): String? =
        last(state, date)?.let { point ->
            DomainText.t(
                "Last read ${Fuel.odometerText(point.tenths)} mi on ${Dates.short(point.date)} " +
                    "(${point.source}).",
                "Última lectura: ${Fuel.odometerText(point.tenths)} mi el ${Dates.short(point.date)} " +
                    "(${point.source}).",
            )
        }
}
