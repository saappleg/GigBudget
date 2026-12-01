package com.steven.nightlybudget.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * What a pump receipt says, as far as the app can read it. Every field is optional: a receipt that
 * only shows the total still fills the total in, and the driver types the gallons.
 */
data class FuelReceipt(
    val gallonsThousandths: Int = 0,
    val costCents: Long = 0L,
    val odometerTenths: Int = 0,
    val pricePerGallonCents: Long = 0L,
) {
    val hasGallons: Boolean get() = gallonsThousandths > 0
    val hasCost: Boolean get() = costCents > 0L
    val hasOdometer: Boolean get() = odometerTenths > 0
    val hasPrice: Boolean get() = pricePerGallonCents > 0L

    /** Enough to save a fill-up without typing anything. */
    val usable: Boolean get() = hasGallons && hasCost
    val isEmpty: Boolean get() = !hasGallons && !hasCost && !hasOdometer && !hasPrice
}

/**
 * Reads a fuel receipt's words into numbers. The same on-device recogniser that reads an earnings
 * screenshot feeds this, so nothing leaves the phone.
 *
 * The rules are deliberately narrow: a receipt line is only trusted when it says what it is
 * (`TOTAL`, `GALLONS`, `ODO`, `$/GAL`). A receipt is full of numbers that look like money, and a
 * guessed total is worse than an empty field the driver can type into. When the total and the
 * gallons are both present but one of them is missing, the price per gallon fills the gap — that is
 * arithmetic on the receipt's own figures, not a guess.
 */
object ReceiptScanner {
    /** A decimal on a line: 8.312, 29.09, 148230.5. */
    private val decimal = Regex("""\d{1,7}[.,]\d{1,3}""")
    private val integer = Regex("""\d{4,7}""")

    private const val MAX_GALLONS_THOUSANDTHS = 400_000
    private const val MAX_COST_CENTS = 100_000L
    private const val MIN_ODOMETER_TENTHS = 1_000
    private const val MAX_ODOMETER_TENTHS = 9_999_999

    fun parse(text: String): FuelReceipt {
        var gallons = 0
        var cost = 0L
        var odometer = 0
        var price = 0L

        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val upper = line.uppercase()
            when {
                // Odometer first: "ODO 148230.5" also contains no other keyword.
                upper.contains("ODO") -> if (odometer == 0) odometer = odometerTenths(line)

                // "TOTAL $29.09" and "TOTAL 29.09"; "SUBTOTAL" is the fuel before tax, not the bill.
                upper.contains("TOTAL") && !upper.contains("SUB") ->
                    if (cost == 0L) cost = moneyCents(decimals(line).lastOrNull()?.second)

                // "8.312 GAL @ $3.499/GAL": volume before the @, price after it.
                upper.contains("@") -> {
                    val at = upper.indexOf('@')
                    val all = decimals(line)
                    if (gallons == 0) {
                        all.firstOrNull { it.first < at }?.let { gallons = volume(it.second) }
                    }
                    if (price == 0L) {
                        all.firstOrNull { it.first > at }?.let { price = moneyCents(it.second) }
                    }
                }

                // "PRICE/GAL 3.499" or "$/GAL $3.499".
                upper.contains("GAL") && (upper.contains("PRICE") || upper.contains("/")) ->
                    if (price == 0L) price = moneyCents(decimals(line).firstOrNull()?.second)

                // "GALLONS 8.312" and "8.312 GAL".
                upper.contains("GAL") -> if (gallons == 0) {
                    decimals(line).firstOrNull()?.let { gallons = volume(it.second) }
                }
            }
        }

        // The receipt's own arithmetic: two of the three figures are enough for the third.
        if (cost == 0L && price > 0L && gallons > 0) {
            cost = gallons.toLong() * price / 1_000L
        }
        if (gallons == 0 && cost > 0L && price > 0L) {
            gallons = (cost * 1_000L / price).toInt()
        }

        return FuelReceipt(
            gallonsThousandths = gallons.takeIf { it in 1..MAX_GALLONS_THOUSANDTHS } ?: 0,
            costCents = cost.takeIf { it in 1..MAX_COST_CENTS } ?: 0L,
            odometerTenths = odometer.takeIf { it in MIN_ODOMETER_TENTHS..MAX_ODOMETER_TENTHS } ?: 0,
            pricePerGallonCents = price.takeIf { it in 1..2_000L } ?: 0L,
        )
    }

    /** Every decimal on a line with where it starts, so "before the @" can be told apart. */
    private fun decimals(line: String): List<Pair<Int, String>> =
        decimal.findAll(line).map { it.range.first to it.value }.toList()

    private fun odometerTenths(line: String): Int {
        val withDecimal = decimal.find(line)?.value
        if (withDecimal != null) {
            return runCatching {
                BigDecimal(withDecimal.replace(',', '.')).movePointRight(1)
                    .setScale(0, RoundingMode.HALF_UP).toInt()
            }.getOrDefault(0)
        }
        val whole = integer.find(line)?.value ?: return 0
        return runCatching { whole.toInt() * 10 }.getOrDefault(0)
    }

    /** 8.312 gallons as 8312 thousandths. */
    private fun volume(raw: String?): Int {
        if (raw == null) return 0
        return runCatching {
            BigDecimal(raw.replace(',', '.')).movePointRight(3)
                .setScale(0, RoundingMode.HALF_UP).toInt()
        }.getOrDefault(0)
    }

    /** 29.09 as 2909 cents; 3.499 as 350 cents. */
    private fun moneyCents(raw: String?): Long {
        if (raw == null) return 0L
        return runCatching {
            BigDecimal(raw.replace(',', '.')).movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP).toLong()
        }.getOrDefault(0L)
    }
}
