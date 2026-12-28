package com.steven.nightlybudget.domain

/** How long a trip was, in the terms a driver thinks in. */
enum class TripBand(val minTenths: Int, val maxTenths: Int) {
    SHORT(0, 49),
    MEDIUM(50, 149),
    LONG(150, Int.MAX_VALUE),
    ;

    val label: String
        get() = when (this) {
            SHORT -> DomainText.t("Under 5 mi", "Menos de 5 mi")
            MEDIUM -> DomainText.t("5 – 15 mi", "5 – 15 mi")
            LONG -> DomainText.t("Over 15 mi", "Más de 15 mi")
        }

    fun holds(milesTenths: Int): Boolean = milesTenths in minTenths..maxTenths

    companion object {
        fun of(milesTenths: Int): TripBand = entries.first { it.holds(milesTenths) }
    }
}

/** What one length of trip actually paid, the empty leg home included. */
data class TripBandReading(
    val band: TripBand,
    val taken: Int,
    val declined: Int,
    val payoutCents: Long,
    val milesTenths: Int,
    val minutes: Int,
    val returnMilesTenths: Int,
    val returnMinutes: Int,
) {
    val count: Int get() = taken + declined
    val hasReading: Boolean get() = taken > 0 && payoutCents > 0L

    /** What the trip showed on the ping. */
    val paidPerMileCents: Long get() = if (milesTenths <= 0) 0L else payoutCents * 10L / milesTenths

    /** What it paid over every mile and minute taken, the leg back included. */
    val realPerMileCents: Long
        get() = if (milesTenths + returnMilesTenths <= 0) 0L
        else payoutCents * 10L / (milesTenths + returnMilesTenths)

    val realPerHourCents: Long
        get() = if (minutes + returnMinutes <= 0) 0L
        else payoutCents * 60L / (minutes + returnMinutes)
}

/**
 * Which length of trip is worth taking.
 *
 * The offer floor asks whether one ping clears the bar; it cannot say that a fifteen-mile trip
 * habitually pays less a mile than a four-mile one, because the answer only appears once the
 * trips are grouped. This sorts the accepted offers by length and prices each group the way it was
 * actually driven, so "I make my money on short trips" becomes a figure instead of a hunch — and so
 * a long-trip habit that looks fine on gross is exposed by its per-mile rate.
 *
 * Declined offers are counted but not priced: they were never driven, so there are no miles and no
 * minutes behind them.
 */
data class TripMixReading(val rows: List<TripBandReading>, val offers: Int) {
    val hasReading: Boolean get() = rows.any { it.hasReading }
    val priced: List<TripBandReading> get() = rows.filter { it.hasReading }
    val best: TripBandReading? get() = priced.maxByOrNull { it.realPerMileCents }
    val worst: TripBandReading? get() = priced.minByOrNull { it.realPerMileCents }
    val mostTaken: TripBandReading? get() = rows.filter { it.taken > 0 }.maxByOrNull { it.taken }

    /** The longest band that pays worst per real mile, when that is not the shortest one. */
    val longPaysWorst: Boolean
        get() {
            val long = rows.firstOrNull { it.band == TripBand.LONG && it.hasReading } ?: return false
            val others = priced.filter { it.band != TripBand.LONG }
            return others.isNotEmpty() && others.all { it.realPerMileCents > long.realPerMileCents }
        }
}

object TripMix {
    fun read(offers: List<Offer>): TripMixReading {
        val rows = TripBand.entries.map { band ->
            val group = offers.filter { band.holds(it.milesTenths) }
            val taken = group.filter { it.accepted && it.payoutCents > 0L }
            TripBandReading(
                band = band,
                taken = taken.size,
                declined = group.count { !it.accepted },
                payoutCents = taken.sumOf { it.payoutCents },
                milesTenths = taken.sumOf { it.milesTenths },
                minutes = taken.sumOf { it.minutes },
                returnMilesTenths = taken.sumOf { it.returnMilesTenths },
                returnMinutes = taken.sumOf { it.returnMinutes },
            )
        }
        return TripMixReading(rows = rows, offers = offers.size)
    }
}
