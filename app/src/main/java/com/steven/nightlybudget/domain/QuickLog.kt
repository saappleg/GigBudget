package com.steven.nightlybudget.domain

import java.math.RoundingMode

/**
 * One fare typed straight into the notification. A night is a running total, so every entry is added
 * to tonight's existing shift instead of creating a second one — six, then eight, reads fifteen with
 * a one-dollar tip, not three separate nights.
 */
object QuickLog {
    /** $1,000 for a single ride is a slipped key, not a fare. */
    const val MAX_CENTS = 100_000L

    /**
     * Reads what a driver types on a number pad: `6`, `6.5`, `$6.50`, `6,50`, ` 8 `. Returns null
     * for anything that is not a positive, plausible amount.
     */
    fun parseCents(raw: String?): Long? {
        val text = raw
            ?.trim()
            ?.removePrefix("$")
            ?.replace(" ", "")
            ?.replace("USD", "", ignoreCase = true)
            ?.removePrefix("$")
            .orEmpty()
        if (text.isEmpty()) return null

        // A dot is a decimal point when both are present; a lone comma is the decimal mark here.
        val normalised = when {
            text.contains('.') && text.contains(',') -> text.replace(",", "")
            text.contains(',') -> text.replace(',', '.')
            else -> text
        }
        val amount = normalised.toBigDecimalOrNull() ?: return null
        val cents = amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).toLong()
        return cents.takeIf { it in 1..MAX_CENTS }
    }

    /** One entry from the notification: an optional fare plus an optional tip. */
    data class Entry(val fareCents: Long, val tipCents: Long)

    /**
     * Reads what the driver types into the fare action. `6` is a fare, `6+2` is a six-dollar ride
     * with a two-dollar tip, and `+2` is a tip on its own for a night already logged.
     */
    fun entry(raw: String?): Entry? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.contains('+')) {
            val parts = text.split('+', limit = 2)
            val fare = if (parts[0].isBlank()) 0L else parseCents(parts[0]) ?: return null
            val tip = parseCents(parts[1]) ?: return null
            return Entry(fare, tip)
        }
        val fare = parseCents(text) ?: return null
        return Entry(fare, 0L)
    }

    /** A one-fare shift, used both to open tonight and to move the platform balance. */
    fun shiftFor(
        date: String,
        platform: Account,
        cents: Long,
        id: String,
        tipCents: Long = 0L,
        fare: FareEntry? = null,
        tipInCash: Boolean = false,
    ): Shift {
        val platformTipCents = if (tipInCash) 0L else tipCents
        val base = Shift(
            id = id,
            date = date,
            fares = listOfNotNull(fare),
            cashTipsCents = if (tipInCash) tipCents else 0L,
        )
        // Cash and bank are not earning platforms; a fare can only belong to a gig app.
        if (!platform.gig) return base
        return when (platform) {
            Account.UBER -> base.copy(uberCents = cents, uberTipsCents = platformTipCents)
            Account.LYFT -> base.copy(lyftCents = cents, lyftTipsCents = platformTipCents)
            else -> base.copy(
                gigCents = if (cents > 0L) mapOf(platform to cents) else emptyMap(),
                gigTipsCents = if (platformTipCents > 0L) mapOf(platform to platformTipCents) else emptyMap(),
            )
        }
    }

    /**
     * Adds [cents] to a night's shift for [platform], starting the night when it does not exist yet.
     * [fare] is the same entry kept as detail: it carries the time, so the night can be read by the
     * hour without changing any of the totals above.
     */
    fun apply(
        shifts: List<Shift>,
        date: String,
        platform: Account,
        cents: Long,
        newId: String,
        tipCents: Long = 0L,
        fare: FareEntry? = null,
        tipInCash: Boolean = false,
    ): List<Shift> {
        if (cents <= 0L && tipCents <= 0L) return shifts
        if (!platform.gig) return shifts

        val tonight = shifts.firstOrNull { it.date == date }
            ?: return (shifts + shiftFor(date, platform, cents, newId, tipCents, fare, tipInCash))
                .sortedByDescending { it.date }

        val fares = if (fare != null) tonight.fares + fare else tonight.fares
        val platformTipCents = if (tipInCash) 0L else tipCents
        val cashTipCents = if (tipInCash) tipCents else 0L
        val merged = when (platform) {
            Account.UBER -> tonight.copy(
                uberCents = tonight.uberCents + cents,
                uberTipsCents = tonight.uberTipsCents + platformTipCents,
                cashTipsCents = tonight.cashTipsCents + cashTipCents,
                fares = fares,
            )
            Account.LYFT -> tonight.copy(
                lyftCents = tonight.lyftCents + cents,
                lyftTipsCents = tonight.lyftTipsCents + platformTipCents,
                cashTipsCents = tonight.cashTipsCents + cashTipCents,
                fares = fares,
            )
            else -> tonight.copy(
                gigCents = if (cents > 0L) {
                    tonight.gigCents + (platform to (tonight.gigCents[platform] ?: 0L) + cents)
                } else {
                    tonight.gigCents
                },
                gigTipsCents = if (platformTipCents > 0L) {
                    tonight.gigTipsCents +
                        (platform to (tonight.gigTipsCents[platform] ?: 0L) + platformTipCents)
                } else {
                    tonight.gigTipsCents
                },
                cashTipsCents = tonight.cashTipsCents + cashTipCents,
                fares = fares,
            )
        }
        return shifts.map { if (it.id == tonight.id) merged else it }
    }
}
