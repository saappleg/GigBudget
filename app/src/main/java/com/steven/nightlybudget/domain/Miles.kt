package com.steven.nightlybudget.domain

/**
 * The night's miles split into the part an offer paid for and the part it did not.
 *
 * Every accepted offer carries the trip distance the app showed, and every shift can carry the miles
 * actually driven. The difference is deadhead: the pickup leg and the drive home that no fare covers.
 * It is a reading, not an estimate — with no accepted offers or no logged miles there is nothing to
 * compare, and the card says so instead of inventing a percentage.
 */
data class MileSplit(
    val loggedTenths: Int,
    val acceptedTenths: Int,
    val acceptedOffers: Int,
) {
    val hasReading: Boolean get() = loggedTenths > 0 && acceptedOffers > 0

    /** Paid miles can never exceed the miles driven; if the offers add up to more, the log is short. */
    val paidTenths: Int get() = minOf(acceptedTenths, loggedTenths)
    val deadheadTenths: Int get() = (loggedTenths - paidTenths).coerceAtLeast(0)
    val paidShare: Float get() = if (loggedTenths <= 0) 0f else paidTenths.toFloat() / loggedTenths

    /**
     * The offers claim more miles than the nights record. That means one of the two logs is
     * incomplete, so the share is shown as a floor rather than a fact.
     */
    val offersExceedLog: Boolean get() = acceptedTenths > loggedTenths
}

object Mileage {
    fun split(shifts: List<Shift>, offers: List<Offer>): MileSplit {
        val accepted = offers.filter { it.accepted }
        return MileSplit(
            loggedTenths = shifts.sumOf { it.milesTenths },
            acceptedTenths = accepted.sumOf { it.milesTenths },
            acceptedOffers = accepted.size,
        )
    }

    fun split(state: AppState): MileSplit = split(state.shifts, state.offers)
}
