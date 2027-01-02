package com.steven.nightlybudget.domain

/**
 * The numbers read off an offer screenshot. Every field keeps its "not found" value at zero, so the
 * driver can see exactly which part of the card the phone could not read and fill it in by hand.
 */
data class ScannedOffer(
    val payoutCents: Long = 0L,
    val milesTenths: Int = 0,
    val minutes: Int = 0,
    val pickupMinutes: Int = 0,
    val platform: Account = Account.UBER,
) {
    val hasPayout: Boolean get() = payoutCents > 0L
    val hasMiles: Boolean get() = milesTenths > 0
    val hasMinutes: Boolean get() = minutes > 0
    val complete: Boolean get() = hasPayout && hasMiles && hasMinutes

    /** Plain names of the fields a screenshot did not give up, for the message after a scan. */
    val missing: List<String>
        get() = buildList {
            if (!hasPayout) add(DomainText.t("payout", "pago"))
            if (!hasMiles) add(DomainText.t("miles", "millas"))
            if (!hasMinutes) add(DomainText.t("time", "tiempo"))
        }

    /** Turns the reading into an editable draft; zeroed fields land as empty inputs. */
    fun toOffer(date: String): Offer = Offer(
        id = "",
        date = date,
        platform = platform,
        payoutCents = payoutCents,
        milesTenths = milesTenths,
        minutes = minutes,
        pickupMinutes = pickupMinutes,
        accepted = true,
    )
}

/**
 * Reads an offer card's numbers out of the words a screenshot recogniser found. It is deliberately
 * plain pattern matching, not a model: payout is the largest money figure that is not a per-mile or
 * per-hour rate, distance is the largest "x.x mi" figure, and the "x min away" figure is the pickup
 * leg. Anything ambiguous is left for the driver to correct in the dialog.
 */
object OfferScanner {
    /** No single rideshare offer pays more than this; anything larger is some other screen. */
    private const val MAX_PAYOUT_CENTS = 50_000L
    private const val MAX_MILES_TENTHS = 5_000
    private const val MAX_MINUTES = 600
    private const val MAX_PICKUP_MINUTES = 120

    private val money = Regex("""\$\s?(\d{1,4}(?:[.,]\d{1,2})?)(?![\d.,])""")
    private val perUnitMoney = Regex(
        """\$\s?(\d{1,4}(?:[.,]\d{1,2})?)\s*(?:/|\sper\s)\s*(?:mi|mile|miles|min|minute|minutes|hr|hour)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val miles = Regex("""(\d{1,3}(?:[.,]\d)?)\s*(?:mi|mile|miles)\b""", RegexOption.IGNORE_CASE)
    private val minutes = Regex("""(\d{1,3})\s*min\b""", RegexOption.IGNORE_CASE)
    private val awayMinutes = Regex("""(\d{1,2})\s*min\b[^\n]{0,20}?away""", RegexOption.IGNORE_CASE)

    fun parse(text: String): ScannedOffer {
        if (text.isBlank()) return ScannedOffer()
        val flat = text.replace('\u00A0', ' ').replace('\u2022', '\n')

        val rates = perUnitMoney.findAll(flat).mapNotNull { cents(it.groupValues[1]) }.toSet()
        val amounts = money.findAll(flat).mapNotNull { cents(it.groupValues[1]) }.toList()
        val payout = (amounts.filterNot { it in rates }.maxOrNull() ?: amounts.maxOrNull())
            ?.coerceAtMost(MAX_PAYOUT_CENTS)
            ?: 0L

        val distance = miles.findAll(flat)
            .mapNotNull { milesTenths(it.groupValues[1]) }
            .maxOrNull()
            ?: 0

        val away = awayMinutes.find(flat)
        val pickup = away?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, MAX_PICKUP_MINUTES) ?: 0
        // Two offers can show "16 min" and "5 min away"; only the first is the whole trip.
        val trip = minutes.findAll(flat)
            .filter { match -> away == null || match.range.first != away.range.first }
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull()
            ?.coerceIn(0, MAX_MINUTES)
            ?: 0

        return ScannedOffer(
            payoutCents = payout,
            milesTenths = distance.coerceIn(0, MAX_MILES_TENTHS),
            minutes = trip,
            pickupMinutes = if (trip > 0) pickup.coerceAtMost(trip) else pickup,
            platform = Account.fromText(flat) ?: Account.UBER,
        )
    }

    private fun cents(raw: String): Long? = Money.parseToCents(raw.replace(',', '.'))

    private fun milesTenths(raw: String): Int? {
        val value = raw.replace(',', '.').toDoubleOrNull() ?: return null
        if (value < 0.1 || value > 500.0) return null
        return (value * 10.0 + 0.5).toInt()
    }
}
