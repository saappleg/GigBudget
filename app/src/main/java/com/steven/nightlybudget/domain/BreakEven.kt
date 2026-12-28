package com.steven.nightlybudget.domain

import java.time.LocalDate

/**
 * Whether the floor is above what the car actually costs.
 *
 * The offer floor is a number the driver picked, and the coach recommends one from the offers that
 * worked. Neither has ever looked at the other side of the ledger: a mile costs fuel and wear, and
 * whatever tax rate the envelope holds comes off the top. A floor of 85c a mile is comfortable
 * against a 20c mile and impossible against an 80c one, and only the second case is worth a screen.
 *
 * Everything here is arithmetic on the driver's own settings: the cost of a mile from the vehicle
 * figures, the miles an hour the logged nights actually ran, and the same tax percentage the tax
 * envelope uses. Nothing is estimated and no bracket is guessed.
 */
data class BreakEvenReading(
    /** Fuel or charge plus wear: what a mile costs before it earns anything. */
    val costPerMileCents: Long,
    val taxPercent: Int,
    /** Miles an hour measured from the logged nights, in tenths. 0 when nothing carries miles and hours. */
    val milesPerHourTenths: Int,
    val floorPerMileCents: Long,
    val floorPerHourCents: Long,
    val nightsMeasured: Int,
    val electric: Boolean,
) {
    /** What a mile has to earn to cover itself once the tax share is held back. */
    val requiredPerMileCents: Long
        get() = grossUp(costPerMileCents)

    /** What an hour has to earn to cover the miles an hour it runs. */
    val costPerHourCents: Long
        get() = if (milesPerHourTenths <= 0) 0L else costPerMileCents * milesPerHourTenths / 10L

    val requiredPerHourCents: Long get() = grossUp(costPerHourCents)

    val hasCost: Boolean get() = costPerMileCents > 0L
    val hasHourCost: Boolean get() = costPerHourCents > 0L
    val hasReading: Boolean get() = hasCost && (floorPerMileCents > 0L || floorPerHourCents > 0L)

    val floorClearsMile: Boolean get() = floorPerMileCents >= requiredPerMileCents
    val floorClearsHour: Boolean get() = !hasHourCost || floorPerHourCents >= requiredPerHourCents

    /** How many times its own cost a mile at the floor earns, e.g. 4.4 for $1.10 against 25c. */
    val mileMultiple: Float
        get() = if (requiredPerMileCents <= 0L) 0f
        else floorPerMileCents.toFloat() / requiredPerMileCents.toFloat()

    /** The floor is below cost: every accepted offer loses money before the driver is paid. */
    val belowCost: Boolean
        get() = hasReading && (!floorClearsMile || (hasHourCost && !floorClearsHour))

    /** The sentence the card leads with. */
    val headline: String
        get() = when {
            !hasCost -> DomainText.t(
                "Add the car's yearly upkeep in Settings → The car to price a mile.",
                "Agrega el mantenimiento anual del auto en Ajustes → El auto para calcular el costo de una milla.",
            )
            !hasReading -> DomainText.t(
                "Set an offer floor and this reads it against what a mile costs.",
                "Define un umbral de ofertas y esto lo compara con lo que cuesta una milla.",
            )
            floorClearsMile && floorClearsHour -> DomainText.t(
                "The floor covers the car with room left: a mile must earn at least " +
                    "${Money.format(requiredPerMileCents)} to pay for itself.",
                "El umbral cubre el auto con margen: una milla debe ganar al menos " +
                    "${Money.format(requiredPerMileCents)} para pagar su propio costo.",
            )
            !floorClearsMile && hasHourCost && !floorClearsHour -> DomainText.t(
                "The floor is below what the car costs, in miles and in hours: it needs to be at " +
                    "least ${Money.format(requiredPerMileCents)} a mile or " +
                    "${Money.format(requiredPerHourCents)} an hour to break even.",
                "El umbral está por debajo de lo que cuesta el auto, en millas y en horas: debe ser " +
                    "de al menos ${Money.format(requiredPerMileCents)} por milla o " +
                    "${Money.format(requiredPerHourCents)} por hora para cubrir costos.",
            )
            !floorClearsMile -> DomainText.t(
                "The floor is under the cost of the miles: a mile must earn at least " +
                    "${Money.format(requiredPerMileCents)} before it pays for itself.",
                "El umbral está por debajo del costo de las millas: una milla debe ganar al menos " +
                    "${Money.format(requiredPerMileCents)} antes de pagar su propio costo.",
            )
            else -> DomainText.t(
                "The miles are covered, but an hour at the floor does not cover the miles it runs: " +
                    "it needs ${Money.format(requiredPerHourCents)}.",
                "Las millas están cubiertas, pero una hora con el umbral no cubre las millas que " +
                    "recorre: necesita ${Money.format(requiredPerHourCents)}.",
            )
        }

    /** [cents] with the tax share added back on, so the leftover covers the cost exactly. */
    private fun grossUp(cents: Long): Long {
        if (cents <= 0L) return 0L
        val keep = (100 - taxPercent.coerceIn(0, 40)).coerceAtLeast(1)
        return (cents * 100L + keep - 1L) / keep
    }
}

object BreakEven {
    /**
     * [gasPerMileCents] is the measured pump figure, 0 until two full tanks exist; an electric car
     * prices its mile from the charger instead and ignores it.
     */
    fun read(
        state: AppState,
        policy: Policy,
        today: LocalDate,
        gasPerMileCents: Long = 0L,
    ): BreakEvenReading {
        val settings = state.settings
        val energy = if (settings.electricVehicle) {
            Vehicle.electricPerMileCents(settings.kwhRateCents, settings.milesPerKwhTenths)
        } else {
            gasPerMileCents
        }
        val wear = Vehicle.wearPerMileCents(settings.carYearlyCents, settings.carYearlyMilesTenths)
        // Miles an hour from the nights that carry both, over the last eight pay weeks: the same
        // window the weekday reading uses, so the two cards describe the same driving.
        val start = Dates.payWeekStart(today, settings.payoutDay).minusWeeks(7)
        val measured = state.shifts.filter { shift ->
            val date = Dates.parse(shift.date) ?: return@filter false
            !date.isBefore(start) && !date.isAfter(today) && shift.milesTenths > 0 && shift.minutes > 0
        }
        val minutes = measured.sumOf { it.minutes }
        val miles = measured.sumOf { it.milesTenths }
        return BreakEvenReading(
            costPerMileCents = energy + wear,
            taxPercent = settings.taxPercent.coerceIn(0, 40),
            milesPerHourTenths = if (minutes <= 0) 0 else miles * 60 / minutes,
            floorPerMileCents = policy.minPerMileCents,
            floorPerHourCents = policy.minPerHourCents,
            nightsMeasured = measured.size,
            electric = settings.electricVehicle,
        )
    }
}
