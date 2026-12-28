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
            if (payoutCents <= 0L) add(DomainText.t("Enter the payout.", "Ingresa el pago."))
            if (milesTenths <= 0) add(DomainText.t("Enter the miles.", "Ingresa las millas."))
            if (minutes !in 1..MAX_MINUTES) {
                add(DomainText.t("Enter the total minutes.", "Ingresa los minutos totales."))
            }
            if (pickupMinutes < 0) {
                add(
                    DomainText.t(
                        "Pickup minutes cannot be negative.",
                        "Los minutos de recogida no pueden ser negativos.",
                    ),
                )
            }
            if (minutes in 1..MAX_MINUTES && pickupMinutes > minutes) {
                add(
                    DomainText.t(
                        "Pickup time cannot be longer than the whole offer.",
                        "El tiempo de recogida no puede ser mayor que toda la oferta.",
                    ),
                )
            }
            if (returnMilesTenths < 0) {
                add(
                    DomainText.t(
                        "Miles home cannot be negative.",
                        "Las millas de regreso no pueden ser negativas.",
                    ),
                )
            }
            if (returnMinutes !in 0..MAX_MINUTES) {
                add(
                    DomainText.t(
                        "Minutes home must be between 0 and $MAX_MINUTES.",
                        "Los minutos de regreso deben estar entre 0 y $MAX_MINUTES.",
                    ),
                )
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
                headline = DomainText.t("Not enough numbers yet", "Aún faltan números"),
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
                headline = DomainText.t("Not enough numbers yet", "Aún faltan números"),
                reasons = listOf(
                    DomainText.t(
                        "Enter the payout, miles and total minutes.",
                        "Ingresa el pago, las millas y los minutos totales.",
                    ),
                ),
            )
        }
        val clears = Backhaul.clears(policy, offer)
        val reasons = buildList {
            if (offer.realPerMileCents >= policy.minPerMileCents) {
                add(
                    DomainText.t(
                        "Pays ${Money.format(offer.realPerMileCents)}/mi, at or above the ${Money.format(policy.minPerMileCents)}/mi floor.",
                        "Paga ${Money.format(offer.realPerMileCents)}/mi, igual o por encima del umbral de ${Money.format(policy.minPerMileCents)}/mi.",
                    ),
                )
            } else {
                val short = policy.minPerMileCents - offer.realPerMileCents
                add(
                    DomainText.t(
                        "Below the ${Money.format(policy.minPerMileCents)}/mi floor by ${Money.format(short)}/mi (${Money.format(offer.realPerMileCents)}/mi).",
                        "Está ${Money.format(short)}/mi por debajo del umbral de ${Money.format(policy.minPerMileCents)}/mi (${Money.format(offer.realPerMileCents)}/mi).",
                    ),
                )
            }
            if (offer.realPerHourCents >= policy.minPerHourCents) {
                add(
                    DomainText.t(
                        "Pays ${Money.format(offer.realPerHourCents)}/hr, at or above the ${Money.format(policy.minPerHourCents)}/hr floor.",
                        "Paga ${Money.format(offer.realPerHourCents)}/hora, igual o por encima del umbral de ${Money.format(policy.minPerHourCents)}/hora.",
                    ),
                )
            } else {
                val short = policy.minPerHourCents - offer.realPerHourCents
                add(
                    DomainText.t(
                        "Below the ${Money.format(policy.minPerHourCents)}/hr floor by ${Money.format(short)}/hr (${Money.format(offer.realPerHourCents)}/hr).",
                        "Está ${Money.format(short)}/hora por debajo del umbral de ${Money.format(policy.minPerHourCents)}/hora (${Money.format(offer.realPerHourCents)}/hora).",
                    ),
                )
            }
            if (offer.pickupMinutes <= policy.maxPickupMinutes) {
                add(
                    DomainText.t(
                        "Pickup ${offer.pickupMinutes} min, within the ${policy.maxPickupMinutes} min cap.",
                        "Recogida de ${offer.pickupMinutes} min, dentro del máximo de ${policy.maxPickupMinutes} min.",
                    ),
                )
            } else {
                val over = offer.pickupMinutes - policy.maxPickupMinutes
                add(
                    DomainText.t(
                        "Pickup ${offer.pickupMinutes} min is $over min over the ${policy.maxPickupMinutes} min cap.",
                        "La recogida de ${offer.pickupMinutes} min supera en $over min el máximo de ${policy.maxPickupMinutes} min.",
                    ),
                )
            }
            if (offer.hasReturnLeg) {
                add(
                    DomainText.t(
                        "With the drive home: ${Money.format(offer.realPerMileCents)}/mi · " +
                            "${Money.format(offer.realPerHourCents)}/hr over every mile and minute.",
                        "Con el regreso a casa: ${Money.format(offer.realPerMileCents)}/mi · " +
                            "${Money.format(offer.realPerHourCents)}/hora por cada milla y cada minuto.",
                    ),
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
            headline = if (clears) {
                DomainText.t("Clears your floor — worth taking", "Supera tu umbral — vale la pena aceptarla")
            } else {
                DomainText.t("Below your floor — decline", "Por debajo de tu umbral — recházala")
            },
            reasons = reasons,
        )
    }
}
