package com.steven.nightlybudget.domain

/**
 * The drive home that no fare pays for.
 *
 * Every offer is priced on the miles it shows. A trip that ends thirty miles from the patch the
 * driver works leaves an empty car to bring back, and that leg is real miles and real minutes that
 * the ping never mentions. This prices it: the same payout over the miles actually driven and the
 * minutes actually spent, so a trip that looked like $1.50 a mile reads as $0.75 once the way back
 * is counted.
 *
 * The return leg is only what the driver typed in. The app has no location and guesses nothing, and
 * an offer with no return leg is read exactly as it always was.
 */
data class BackhaulReading(
    /** Offers that carried a return leg, newest first. */
    val priced: List<Offer>,
    val tripMilesTenths: Int,
    val tripMinutes: Int,
    val returnMilesTenths: Int,
    val returnMinutes: Int,
    val payoutCents: Long,
    /** Offers that cleared the floor on the trip alone and do not once the way back is counted. */
    val fallenBelow: Int,
    val floor: Policy,
) {
    val count: Int get() = priced.size
    val hasReading: Boolean get() = priced.isNotEmpty() && payoutCents > 0L

    /** What the trips paid on the miles the ping showed. */
    val paidPerMileCents: Long
        get() = if (tripMilesTenths <= 0) 0L else payoutCents * 10L / tripMilesTenths

    /** What they paid on every mile driven, the empty leg included. */
    val realPerMileCents: Long
        get() = if (tripMilesTenths + returnMilesTenths <= 0) 0L
        else payoutCents * 10L / (tripMilesTenths + returnMilesTenths)

    /** What they paid on every minute spent, the drive back included. */
    val realPerHourCents: Long
        get() = if (tripMinutes + returnMinutes <= 0) 0L
        else payoutCents * 60L / (tripMinutes + returnMinutes)

    val lostPerMileCents: Long get() = (paidPerMileCents - realPerMileCents).coerceAtLeast(0L)

    /** Share of the miles priced here that no fare covered. */
    val emptyShare: Float
        get() {
            val all = tripMilesTenths + returnMilesTenths
            return if (all <= 0) 0f else returnMilesTenths.toFloat() / all
        }

    val perOfferReturnMilesTenths: Int get() = if (count <= 0) 0 else returnMilesTenths / count
    /** The one sentence the card leads with. */
    val headline: String
        get() = when {
            !hasReading -> DomainText.t(
                "No offer has a return leg recorded yet.",
                "Aún no hay ninguna oferta con regreso registrado.",
            )
            fallenBelow == 0 -> DomainText.t(
                "The way back cost ${Money.format(lostPerMileCents)} a mile, and still left every one of these above the floor.",
                "El regreso costó ${Money.format(lostPerMileCents)} por milla y aun así dejó todas estas por encima del umbral.",
            )
            fallenBelow == 1 -> DomainText.t(
                "One offer cleared the floor until the drive home was counted.",
                "Una oferta superaba el umbral hasta que se contó el regreso a casa.",
            )
            else -> DomainText.t(
                "$fallenBelow offers cleared the floor until the drive home was counted.",
                "$fallenBelow ofertas superaban el umbral hasta que se contó el regreso a casa.",
            )
        }
}

object Backhaul {
    /**
     * True when the offer still clears the floor once the way back is paid for in miles and time.
     * With no return leg this is exactly [Policy.accepts], because the real figures are the ping's.
     */
    fun clears(policy: Policy, offer: Offer): Boolean =
        offer.realPerMileCents >= policy.minPerMileCents &&
            offer.realPerHourCents >= policy.minPerHourCents &&
            offer.pickupMinutes <= policy.maxPickupMinutes

    fun read(offers: List<Offer>, policy: Policy): BackhaulReading {
        val priced = offers
            .filter { offer -> offer.hasReturnLeg && offer.payoutCents > 0L && offer.milesTenths > 0 }
            .sortedByDescending { it.date }
        return BackhaulReading(
            priced = priced,
            tripMilesTenths = priced.sumOf { it.milesTenths },
            tripMinutes = priced.sumOf { it.minutes },
            returnMilesTenths = priced.sumOf { it.returnMilesTenths },
            returnMinutes = priced.sumOf { it.returnMinutes },
            payoutCents = priced.sumOf { it.payoutCents },
            fallenBelow = priced.count { offer -> policy.accepts(offer) && !clears(policy, offer) },
            floor = policy,
        )
    }
}
