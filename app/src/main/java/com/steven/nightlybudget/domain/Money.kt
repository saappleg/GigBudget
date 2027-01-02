package com.steven.nightlybudget.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * All money in this app is integer cents. Nothing is ever stored as a floating point value.
 */
object Money {
    private val pattern = Regex("""^\d{0,9}(\.\d{0,2})?$""")

    fun format(cents: Long): String {
        val negative = cents < 0
        val abs = if (negative) -cents else cents
        val dollars = abs / 100
        val rest = abs % 100
        val grouped = dollars.toString().reversed().chunked(3).joinToString(",").reversed()
        return buildString {
            if (negative) append('-')
            append('$')
            append(grouped)
            append('.')
            append(rest.toString().padStart(2, '0'))
        }
    }

    /**
     * Money cut to what a seven-character status chip can hold: whole dollars below a thousand,
     * one decimal above it ("$84", "$1.3k", "$12k"). Used only where space, not precision, is the
     * point — every screen that shows an amount to act on keeps [format]'s cents.
     */
    fun compact(cents: Long): String {
        val negative = cents < 0L
        val abs = if (negative) -cents else cents
        val dollars = abs / 100L
        val body = when {
            dollars < 1_000L ->
                if (abs % 100L == 0L) "$dollars" else "$dollars.${(abs % 100L).toString().padStart(2, '0')}"
            // Rounded at half a unit, so 999,500 does not print as "1000k".
            dollars < 999_500L -> shortScale(dollars, 1_000L) + "k"
            else -> shortScale(dollars, 1_000_000L) + "m"
        }
        return (if (negative) "-$" else "$") + body
    }

    /** "1.3" for 1,250 at a scale of a thousand; "12" for 12,000. */
    private fun shortScale(dollars: Long, scale: Long): String {
        val tenths = (dollars * 10L + scale / 2L) / scale
        return if (tenths % 10L == 0L) "${tenths / 10L}" else "${tenths / 10L}.${tenths % 10L}"
    }

    /** Money with its direction, for a before-and-after line: "+$12.00" or "-$12.00". */
    fun signed(cents: Long): String = (if (cents > 0L) "+" else "") + format(cents)

    /** Editable form without the currency symbol, e.g. "16.00". */
    fun plain(cents: Long): String {
        val negative = cents < 0
        val abs = if (negative) -cents else cents
        val value = "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
        return if (negative) "-$value" else value
    }

    /** Returns null for anything that is not a non-negative amount with at most two decimals. */
    fun parseToCents(input: String): Long? {
        val raw = input.trim().removePrefix("$").trim()
        // Commas are accepted only in complete US thousands groups. Reject ambiguous
        // decimal commas so a pasted amount cannot silently grow by a factor of 100.
        if (',' in raw && !Regex("""\d{1,3}(,\d{3})+(\.\d{1,2})?""").matches(raw)) return null
        val cleaned = raw.replace(",", "")
        if (cleaned.isEmpty()) return null
        if (!pattern.matches(cleaned)) return null
        if (cleaned == ".") return null
        return try {
            BigDecimal(cleaned).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
        } catch (e: NumberFormatException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }

    fun percent(part: Long, whole: Long): Float {
        if (whole <= 0L) return if (part > 0L) 1f else 0f
        return (part.toDouble() / whole.toDouble()).toFloat().coerceIn(0f, 1f)
    }
}
