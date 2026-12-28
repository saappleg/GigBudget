package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

/** What the service tracker can say with the readings it has. */
enum class ServiceState { OFF, NEED_READING, OK, DUE_SOON, OVERDUE }

/**
 * How far the car is from its next service, measured from the odometer readings the driver already
 * logs on fill-ups and close-outs.
 *
 * The interval is the driver's own number; nothing here guesses a manufacturer's schedule. The
 * latest reading is the highest odometer reading on the newest day at or before today, so a mistyped
 * older figure cannot become the current mileage. The days-left estimate uses only the driver's own
 * miles per day between dated readings, and it is dated from the latest reading rather than from
 * today, so a stale reading never pretends the car stood still.
 */
data class ServiceDueReading(
    val state: ServiceState,
    /** The driver's interval in whole miles. 0 turns the tracker off. */
    val intervalMiles: Int,
    /** The odometer at the last service, in whole miles. 0 when it has not been entered. */
    val lastServiceMiles: Int,
    val lastServiceDate: LocalDate?,
    /** The newest odometer reading at or before today, with where it came from. */
    val latestOdometer: OdometerPoint?,
    /** Miles driven since the last service, in tenths. 0 when there is not enough to measure. */
    val milesSinceServiceTenths: Int,
    /** Miles left before the interval is reached, in tenths. Negative when overdue. */
    val milesUntilDueTenths: Int,
    /** The driver's own recent miles per day, in tenths. 0 until readings span enough days. */
    val milesPerDayTenths: Int,
    /** Days until the interval is reached at that rate, or null when it cannot be dated. */
    val estimatedDaysLeft: Int?,
    /** The calendar day that estimate lands on, from the latest reading. Null when undated. */
    val estimatedDate: LocalDate?,
    val message: String,
) {
    val isTracked: Boolean get() = state != ServiceState.OFF
    val isOverdue: Boolean get() = state == ServiceState.OVERDUE
    val isDueSoon: Boolean get() = state == ServiceState.DUE_SOON
    val hasMeasurement: Boolean
        get() = state == ServiceState.OK || state == ServiceState.DUE_SOON || state == ServiceState.OVERDUE

    /** "2,420.5 mi" driven since the last service file, or null without a measurement. */
    val milesSinceLabel: String?
        get() = if (hasMeasurement) CostPerMile.milesText(milesSinceServiceTenths) else null

    /** "2,579.5 mi left" or "120.0 mi past due". Null without a measurement. */
    val milesUntilLabel: String?
        get() = when {
            !hasMeasurement -> null
            milesUntilDueTenths >= 0 -> DomainText.t(
                "${CostPerMile.milesText(milesUntilDueTenths)} left",
                "faltan ${CostPerMile.milesText(milesUntilDueTenths)}",
            )
            else -> DomainText.t(
                "${CostPerMile.milesText(-milesUntilDueTenths)} past due",
                "${CostPerMile.milesText(-milesUntilDueTenths)} de retraso",
            )
        }

    /** "148,230.5 mi on Nov 20 (a fill-up)" for the newest reading, or null without one. */
    val latestReadingLabel: String?
        get() = latestOdometer?.let { point ->
            val miles = String.format(java.util.Locale.US, "%,.1f mi", point.tenths / 10.0)
            DomainText.t(
                "$miles on ${Dates.short(point.date)} (${point.source})",
                "$miles el ${Dates.short(point.date)} (${point.source})",
            )
        }

    /** "42.0 mi/day" when the readings support a rate, or null. */
    val rateLabel: String?
        get() = if (milesPerDayTenths > 0) {
            DomainText.t(
                "${CostPerMile.milesText(milesPerDayTenths)}/day",
                "${CostPerMile.milesText(milesPerDayTenths)}/día",
            )
        } else {
            null
        }

    /** "around Jan 12, 2027" for the dated estimate, or null when it cannot be dated. */
    val estimatedDateLabel: String?
        get() = estimatedDate?.let { Dates.withYear(it) }
}

object ServiceDue {
    /** Within this many miles of the interval the service reads as due soon. */
    const val DUE_SOON_MILES = 500
    /** Within this many estimated days of the interval the service also reads as due soon. */
    const val DUE_SOON_DAYS = 14
    /** Readings closer together than this are too short a stretch to give a miles-per-day rate. */
    const val MIN_RATE_DAYS = 7L

    fun read(state: AppState, today: LocalDate): ServiceDueReading {
        val settings = state.settings
        val interval = settings.serviceIntervalMiles.coerceIn(0, 100_000)
        val lastMiles = settings.lastServiceMiles.coerceIn(0, 2_000_000)
        val lastDate = Dates.parse(settings.lastServiceDate)
        val latest = latest(state, today)

        if (interval <= 0) {
            return ServiceDueReading(
                state = ServiceState.OFF,
                intervalMiles = interval,
                lastServiceMiles = lastMiles,
                lastServiceDate = lastDate,
                latestOdometer = latest,
                milesSinceServiceTenths = 0,
                milesUntilDueTenths = 0,
                milesPerDayTenths = 0,
                estimatedDaysLeft = null,
                estimatedDate = null,
                message = DomainText.t(
                    "Service tracking is off. Set how many miles your car goes between services " +
                        "to see when the next one is due.",
                    "El seguimiento de mantenimiento está apagado. Indica cuántas millas recorre tu auto " +
                        "entre mantenimientos para ver cuándo toca el próximo.",
                ),
            )
        }
        if (lastMiles <= 0) {
            return ServiceDueReading(
                state = ServiceState.NEED_READING,
                intervalMiles = interval,
                lastServiceMiles = lastMiles,
                lastServiceDate = lastDate,
                latestOdometer = latest,
                milesSinceServiceTenths = 0,
                milesUntilDueTenths = 0,
                milesPerDayTenths = 0,
                estimatedDaysLeft = null,
                estimatedDate = null,
                message = DomainText.t(
                    "Enter the odometer reading at your last service to start the count.",
                    "Escribe la lectura del odómetro de tu último mantenimiento para empezar la cuenta.",
                ),
            )
        }
        if (latest == null) {
            return ServiceDueReading(
                state = ServiceState.NEED_READING,
                intervalMiles = interval,
                lastServiceMiles = lastMiles,
                lastServiceDate = lastDate,
                latestOdometer = null,
                milesSinceServiceTenths = 0,
                milesUntilDueTenths = 0,
                milesPerDayTenths = 0,
                estimatedDaysLeft = null,
                estimatedDate = null,
                message = DomainText.t(
                    "No odometer reading yet. Log one on a fill-up or at close-out to track service.",
                    "Aún no hay lectura del odómetro. Registra una en una carga de gasolina o al cerrar " +
                        "el turno para seguir el mantenimiento.",
                ),
            )
        }
        val since = latest.tenths - lastMiles * 10
        if (since < 0) {
            return ServiceDueReading(
                state = ServiceState.NEED_READING,
                intervalMiles = interval,
                lastServiceMiles = lastMiles,
                lastServiceDate = lastDate,
                latestOdometer = latest,
                milesSinceServiceTenths = 0,
                milesUntilDueTenths = 0,
                milesPerDayTenths = 0,
                estimatedDaysLeft = null,
                estimatedDate = null,
                message = DomainText.t(
                    "The newest odometer reading (${CostPerMile.milesText(latest.tenths)}) is below " +
                        "the last service reading (${CostPerMile.milesText(lastMiles * 10)}). Log a newer reading.",
                    "La lectura más reciente del odómetro (${CostPerMile.milesText(latest.tenths)}) es " +
                        "menor que la lectura del último mantenimiento " +
                        "(${CostPerMile.milesText(lastMiles * 10)}). Registra una lectura más nueva.",
                ),
            )
        }

        val intervalTenths = interval * 10
        val until = intervalTenths - since
        val rate = milesPerDay(state, today, lastDate, latest)
        val daysLeft = if (until > 0 && rate > 0) ceil(until.toDouble() / rate).toInt() else null
        val estimatedDate = daysLeft?.let { latest.date.plusDays(it.toLong()) }
        val dueState = when {
            until <= 0 -> ServiceState.OVERDUE
            until <= DUE_SOON_MILES * 10 -> ServiceState.DUE_SOON
            daysLeft != null && daysLeft <= DUE_SOON_DAYS -> ServiceState.DUE_SOON
            else -> ServiceState.OK
        }
        val sinceText = CostPerMile.milesText(since)
        val dateText = lastDate?.let {
            DomainText.t(" on ${Dates.short(it)}", " el ${Dates.short(it)}")
        } ?: ""
        val message = when (dueState) {
            ServiceState.OVERDUE -> DomainText.t(
                "Service is due: $sinceText since the last service$dateText, " +
                    "which is ${CostPerMile.milesText(-until)} past the $interval-mile interval.",
                "Toca mantenimiento: $sinceText desde el último mantenimiento$dateText, " +
                    "que son ${CostPerMile.milesText(-until)} más allá del intervalo de $interval millas.",
            )
            ServiceState.DUE_SOON -> {
                val left = DomainText.t(
                    "about ${CostPerMile.milesText(until)} until service ($sinceText since the " +
                        "last service$dateText)",
                    "faltan aproximadamente ${CostPerMile.milesText(until)} para el mantenimiento " +
                        "($sinceText desde el último mantenimiento$dateText)",
                )
                if (estimatedDate != null) {
                    DomainText.t(
                        "$left — around ${Dates.withYear(estimatedDate)} at your recent rate.",
                        "$left — alrededor del ${Dates.withYear(estimatedDate)} a tu ritmo reciente.",
                    )
                } else {
                    DomainText.t("$left.", "$left.")
                }
            }
            else -> {
                val left = DomainText.t(
                    "About ${CostPerMile.milesText(until)} until service ($sinceText since the " +
                        "last service$dateText)",
                    "Faltan aproximadamente ${CostPerMile.milesText(until)} para el mantenimiento " +
                        "($sinceText desde el último mantenimiento$dateText)",
                )
                if (estimatedDate != null) {
                    DomainText.t(
                        "$left — around ${Dates.withYear(estimatedDate)} at your recent rate.",
                        "$left — alrededor del ${Dates.withYear(estimatedDate)} a tu ritmo reciente.",
                    )
                } else {
                    DomainText.t("$left.", "$left.")
                }
            }
        }
        return ServiceDueReading(
            state = dueState,
            intervalMiles = interval,
            lastServiceMiles = lastMiles,
            lastServiceDate = lastDate,
            latestOdometer = latest,
            milesSinceServiceTenths = since,
            milesUntilDueTenths = until,
            milesPerDayTenths = rate,
            estimatedDaysLeft = daysLeft,
            estimatedDate = estimatedDate,
            message = message,
        )
    }

    private data class Point(val date: LocalDate, val tenths: Int, val source: String)

    private fun points(state: AppState, today: LocalDate): List<Point> = buildList {
        state.shifts.forEach { shift ->
            val day = Dates.parse(shift.date) ?: return@forEach
            if (shift.odometerTenths > 0 && !day.isAfter(today)) {
                add(Point(day, shift.odometerTenths, DomainText.t("a logged night", "una noche registrada")))
            }
        }
        state.fillUps.forEach { fill ->
            val day = Dates.parse(fill.date) ?: return@forEach
            if (fill.odometerTenths > 0 && !day.isAfter(today)) {
                add(Point(day, fill.odometerTenths, DomainText.t("a fill-up", "una carga de gasolina")))
            }
        }
    }

    /** The highest reading on the newest day at or before [today]. */
    private fun latest(state: AppState, today: LocalDate): OdometerPoint? {
        val newestByDate = points(state, today).groupBy { it.date }.maxByOrNull { it.key } ?: return null
        val best = newestByDate.value.maxByOrNull { it.tenths } ?: return null
        return OdometerPoint(best.tenths, best.date, best.source)
    }

    /**
     * The driver's own miles per day in tenths, from the readings since [lastServiceDate] when there
     * are at least two that span [MIN_RATE_DAYS]; 0 when the evidence is too thin or the odometer
     * did not go forward. A rate from older readings would describe a different car and week.
     */
    private fun milesPerDay(
        state: AppState,
        today: LocalDate,
        lastServiceDate: LocalDate?,
        latest: OdometerPoint,
    ): Int {
        val all = points(state, today).filter { !it.date.isAfter(latest.date) }
        val scoped = if (lastServiceDate != null) {
            all.filter { !it.date.isBefore(lastServiceDate) }
        } else {
            all
        }
        val first = scoped.groupBy { it.date }.minByOrNull { it.key }?.value?.minByOrNull { it.tenths }
            ?: return 0
        val last = scoped.groupBy { it.date }.maxByOrNull { it.key }?.value?.maxByOrNull { it.tenths }
            ?: return 0
        val spanDays = ChronoUnit.DAYS.between(first.date, last.date)
        if (spanDays < MIN_RATE_DAYS) return 0
        val miles = last.tenths - first.tenths
        if (miles <= 0) return 0
        return (miles / spanDays).toInt()
    }
}
