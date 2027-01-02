package com.steven.nightlybudget.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * What the gas card reads. This is a spending log, not a fuel-economy gauge: the app never assumes a
 * fill-up topped the tank, so nothing here is derived per mile or per tank. Gallons, the money spent
 * and the price per gallon all come straight off the receipt.
 */
data class FuelSummary(
    val fills: Int,
    val spentCents: Long,
    val gallonsThousandths: Long,
    val pricePerGallonCents: Long,
    /** Measured miles per gallon between two full tanks, or 0 when it cannot be measured honestly. */
    val mpg: Float = 0f,
    /** Fuel cost of one mile over the same stretch, in cents; 0 until there is an MPG reading. */
    val costPerMileCents: Long = 0L,
) {
    val hasGallons: Boolean get() = gallonsThousandths > 0L
    val hasMpg: Boolean get() = mpg > 0f
}

object Fuel {
    private val odometerPattern = Regex("""^\d{0,7}(\.\d{0,1})?$""")

    /** Up to three decimals, so a pump that sells 8.312 gallons is logged exactly as it reads. */
    private val gallonsPattern = Regex("""^\d{0,4}(\.\d{0,3})?$""")

    fun summary(fillUps: List<FillUp>): FuelSummary {
        val measured = fillUps.filter { it.gallonsThousandths > 0 }
        val gallons = measured.sumOf { it.gallonsThousandths.toLong() }
        val measuredSpent = measured.sumOf { it.costCents }
        val stretch = fullStretch(fillUps)
        return FuelSummary(
            fills = fillUps.size,
            spentCents = fillUps.sumOf { it.costCents },
            gallonsThousandths = gallons,
            pricePerGallonCents = if (gallons <= 0L) 0L else measuredSpent * 1000L / gallons,
            mpg = stretch?.mpg ?: 0f,
            costPerMileCents = stretch?.costPerMileCents ?: 0L,
        )
    }

    private data class Stretch(val mpg: Float, val costPerMileCents: Long)

    /**
     * Miles per gallon between the last two fills the driver marked as full tanks. Anything less is
     * a guess: a partial fill in between would silently understate the gallons, so the stretch is
     * refused rather than approximated, and an odometer is required at both ends.
     */
    private fun fullStretch(fillUps: List<FillUp>): Stretch? {
        val full = fillUps.filter { it.fullTank && it.odometerTenths > 0 }.sortedBy { it.date }
        if (full.size < 2) return null
        val previous = full[full.size - 2]
        val last = full.last()
        val between = fillUps.filter { it.date > previous.date && it.date <= last.date }
        if (between.isEmpty() || between.any { !it.fullTank }) return null
        val milesTenths = last.odometerTenths - previous.odometerTenths
        val gallons = between.sumOf { it.gallonsThousandths.toLong() }
        if (milesTenths <= 0 || gallons <= 0L) return null
        return Stretch(
            mpg = milesTenths * 100f / gallons,
            costPerMileCents = between.sumOf { it.costCents } * 10L / milesTenths,
        )
    }

    /** Pump money dated inside [start]..[end], both ends included. */
    fun spentBetween(fillUps: List<FillUp>, start: LocalDate, end: LocalDate): Long =
        fillUps.sumOf { fill ->
            val date = Dates.parse(fill.date) ?: return@sumOf 0L
            if (date.isBefore(start) || date.isAfter(end)) 0L else fill.costCents
        }

    fun parseOdometer(input: String): Int? = scaled(input, odometerPattern, 1)

    fun parseGallons(input: String): Int? = if (',' in input) null else scaled(input, gallonsPattern, 3)

    /** 1,482,305 tenths of a mile as "148230.5". */
    fun odometerText(tenths: Int): String = "${tenths / 10}.${tenths % 10}"

    /** 8,312 thousandths of a gallon as "8.312"; 8,310 as "8.31"; 12,000 as "12". */
    fun gallonsText(thousandths: Int): String = gallonsText(thousandths.toLong())

    fun gallonsText(thousandths: Long): String {
        val safe = thousandths.coerceAtLeast(0L)
        val whole = safe / 1000L
        val fraction = (safe % 1000L).toInt()
        if (fraction == 0) return whole.toString()
        val digits = fraction.toString().padStart(3, '0').trimEnd('0')
        return "$whole.$digits"
    }

    private fun scaled(input: String, pattern: Regex, decimals: Int): Int? {
        val raw = input.trim().removePrefix("$").trim()
        if (',' in raw && !Regex("""\d{1,3}(,\d{3})+(\.\d{0,3})?""").matches(raw)) return null
        val cleaned = raw.replace(",", "")
        if (cleaned.isEmpty() || cleaned == "." || !pattern.matches(cleaned)) return null
        return try {
            BigDecimal(cleaned).movePointRight(decimals).setScale(0, RoundingMode.HALF_UP).intValueExact()
        } catch (e: NumberFormatException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }
}
