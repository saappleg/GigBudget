package com.steven.nightlybudget.domain

/**
 * Reads an odometer figure from the words an on-device text recogniser finds in a dashboard photo.
 *
 * A dashboard is full of numbers (speed, clock, temperature, trip meter), so nothing here is
 * trusted as exact: the driver checks the field before saving. A line that names the odometer wins;
 * otherwise the largest mileage-sized figure is offered. Speed, clock and temperature have too few
 * digits to be offered at all.
 */
object OdometerScanner {
    /** A reading under 100 miles or over 999,999 miles is another number on the dash. */
    private const val MIN_TENTHS = 1_000
    private const val MAX_TENTHS = 9_999_999

    /** A grouped figure (148,230) or a 4–6 digit figure with an optional tenth (148230.5). */
    private val number = Regex(
        """(?<![\d.,])(?:\d{1,3}(?:,\d{3})+|\d{4,6})(?:\.\d)?(?!\d)""",
    )

    /** Tenths of a mile from a dashboard photo's text, or null when nothing plausible is present. */
    fun tenths(text: String): Int? {
        if (text.isBlank()) return null
        val onOdometerLine = text.lines()
            .filter { line -> line.uppercase().contains("ODO") }
            .flatMap { candidates(it) }
            .firstOrNull()
        if (onOdometerLine != null) return onOdometerLine
        return text.lines()
            .flatMap { candidates(it) }
            .maxOrNull()
    }

    private fun candidates(line: String): List<Int> =
        number.findAll(line).mapNotNull { match ->
            val tenths = Fuel.parseOdometer(match.value.replace(",", "")) ?: return@mapNotNull null
            tenths.takeIf { it in MIN_TENTHS..MAX_TENTHS }
        }.toList()
}
