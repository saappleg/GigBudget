package com.steven.nightlybudget.domain

/**
 * The answer to "should I take this ping?" for an offer the driver has typed but not saved.
 *
 * It reads the offer against the saved floor with the same rule every other screen uses (the real
 * figures once a drive back is entered, see [Backhaul.clears]), and it names each threshold the
 * offer missed so the verdict is never a bare yes or no. Nothing here writes state.
 */
data class QuickOfferVerdict(
    val valid: Boolean,
    val clearsFloor: Boolean,
    val perMileCents: Long,
    val perHourCents: Long,
    val realPerMileCents: Long,
    val realPerHourCents: Long,
    val hasReturnLeg: Boolean,
    /** One line for the top of the check: take it, decline it, or what is still missing. */
    val headline: String,
    /** One line per threshold: the ones passed and the ones missed, with the numbers. */
    val reasons: List<String>,
)

object QuickOfferCheck {
    private const val MAX_MINUTES = 600

    /**
     * Reads numbers typed straight from the ping. Returns an invalid verdict when the payout, miles
     * or minutes are missing or out of range, or the pickup is longer than the whole offer.
     */
    fun evaluate(
        payoutCents: Long,
        milesTenths: Int,
        minutes: Int,
        pickupMinutes: Int,
        policy: Policy,
        returnMilesTenths: Int = 0,
        returnMinutes: Int = 0,
    ): QuickOfferVerdict {
        val problems = buildList {
            if (payoutCents <= 0L) add("Enter the payout.")
            if (milesTenths <= 0) add("Enter the miles.")
            if (minutes !in 1..MAX_MINUTES) add("Enter the total minutes.")
            if (pickupMinutes < 0) add("Pickup minutes cannot be negative.")
            if (minutes in 1..MAX_MINUTES && pickupMinutes > minutes) {
                add("Pickup time cannot be longer than the whole offer.")
            }
            if (returnMilesTenths < 0) add("Miles home cannot be negative.")
            if (returnMinutes !in 0..MAX_MINUTES) {
                add("Minutes home must be between 0 and $MAX_MINUTES.")
            }
        }
        if (problems.isNotEmpty()) {
            return QuickOfferVerdict(
                valid = false,
                clearsFloor = false,
                perMileCents = 0L,
                perHourCents = 0L,
                realPerMileCents = 0L,
                realPerHourCents = 0L,
                hasReturnLeg = returnMilesTenths > 0 || returnMinutes > 0,
                headline = "Not enough numbers yet",
                reasons = problems,
            )
        }
        return evaluate(
            offer = Offer(
                id = "check",
                date = "",
                payoutCents = payoutCents,
                milesTenths = milesTenths,
                minutes = minutes,
                pickupMinutes = pickupMinutes,
                accepted = true,
                returnMilesTenths = returnMilesTenths,
                returnMinutes = returnMinutes,
            ),
            policy = policy,
        )
    }

    /** Reads a full [offer] against [policy]; a null or invalid offer gets the missing-fields verdict. */
    fun evaluate(offer: Offer?, policy: Policy): QuickOfferVerdict {
        if (offer == null || !offer.valid) {
            return QuickOfferVerdict(
                valid = false,
                clearsFloor = false,
                perMileCents = 0L,
                perHourCents = 0L,
                realPerMileCents = 0L,
                realPerHourCents = 0L,
                hasReturnLeg = offer?.hasReturnLeg == true,
                headline = "Not enough numbers yet",
                reasons = listOf("Enter the payout, miles and total minutes."),
            )
        }
        val clears = Backhaul.clears(policy, offer)
        val reasons = buildList {
            if (offer.realPerMileCents >= policy.minPerMileCents) {
                add("Pays ${Money.format(offer.realPerMileCents)}/mi, at or above the ${Money.format(policy.minPerMileCents)}/mi floor.")
            } else {
                val short = policy.minPerMileCents - offer.realPerMileCents
                add("Below the ${Money.format(policy.minPerMileCents)}/mi floor by ${Money.format(short)}/mi (${Money.format(offer.realPerMileCents)}/mi).")
            }
            if (offer.realPerHourCents >= policy.minPerHourCents) {
                add("Pays ${Money.format(offer.realPerHourCents)}/hr, at or above the ${Money.format(policy.minPerHourCents)}/hr floor.")
            } else {
                val short = policy.minPerHourCents - offer.realPerHourCents
                add("Below the ${Money.format(policy.minPerHourCents)}/hr floor by ${Money.format(short)}/hr (${Money.format(offer.realPerHourCents)}/hr).")
            }
            if (offer.pickupMinutes <= policy.maxPickupMinutes) {
                add("Pickup ${offer.pickupMinutes} min, within the ${policy.maxPickupMinutes} min cap.")
            } else {
                val over = offer.pickupMinutes - policy.maxPickupMinutes
                add("Pickup ${offer.pickupMinutes} min is $over min over the ${policy.maxPickupMinutes} min cap.")
            }
            if (offer.hasReturnLeg) {
                add(
                    "With the drive home: ${Money.format(offer.realPerMileCents)}/mi · " +
                        "${Money.format(offer.realPerHourCents)}/hr over every mile and minute.",
                )
            }
        }
        return QuickOfferVerdict(
            valid = true,
            clearsFloor = clears,
            perMileCents = offer.perMileCents,
            perHourCents = offer.perHourCents,
            realPerMileCents = offer.realPerMileCents,
            realPerHourCents = offer.realPerHourCents,
            hasReturnLeg = offer.hasReturnLeg,
            headline = if (clears) "Clears your floor — worth taking" else "Below your floor — decline",
            reasons = reasons,
        )
    }
}
