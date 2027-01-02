package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.temporal.TemporalAdjusters

/** One night's earnings as read from an earnings screenshot. */
data class ScannedShift(
    val date: LocalDate,
    val platform: Account,
    val cents: Long,
    /** Minutes after midnight when the screen named a time, or -1 when it did not. */
    val atMinute: Int = -1,
) {
    val hasTime: Boolean get() = atMinute in 0..1439
}

/** The shift row these earnings become. An empty [id] marks an unsaved draft. */
fun ScannedShift.toShift(id: String = ""): Shift = Shift(
    id = id,
    date = Dates.key(date),
    uberCents = if (platform == Account.UBER) cents else 0L,
    lyftCents = if (platform == Account.LYFT) cents else 0L,
    gigCents = if (platform.gig && platform != Account.UBER && platform != Account.LYFT) {
        mapOf(platform to cents)
    } else {
        emptyMap()
    },
    // A screen that named a time gives the night one fare with that time, which is what lets the
    // hour-of-night reading include it. No time means no entry: the total still lands either way.
    fares = if (hasTime) {
        listOf(
            FareEntry(
                id = "fare-${Dates.key(date)}-${platform.name}",
                atMinute = atMinute,
                platform = platform,
                cents = cents,
            ),
        )
    } else {
        emptyList()
    },
)

/**
 * Reads an earnings summary screenshot, either as one total or as a row per night when the screen
 * lists a breakdown. Dates come from a weekday name ("Mon $84.20") or a month/day ("Mar 1 $75.00"),
 * and each row is tied to its most recent matching day. Header lines such as "Week of Feb 24" and
 * "Total" lines are not turned into nights, so a summary cannot double-import itself.
 */
object ShiftScanner {
    private const val MIN_CENTS = 100L
    private const val MAX_CENTS = 500_000L

    private val money = Regex("""\$\s?(\d{1,5}(?:[.,]\d{1,2})?)(?![\d.,])""")
    private val weekday = Regex(
        """\b(mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)(?:day|sday|nesday|rsday|urday)?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val monthDay = Regex(
        """\b(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val numericDay = Regex("""\b(\d{1,2})/(\d{1,2})(?:/\d{2,4})?\b""")
    private val summaryLine = Regex(
        """\b(total|earnings?|net|payout|week|summary|statement|balance)\b""",
        RegexOption.IGNORE_CASE,
    )
    /** "11:42 PM", and a bare "9 PM" for screens that round the time off. */
    private val clock = Regex("""\b(\d{1,2}):(\d{2})\s*([ap])\.?m\.?\b""", RegexOption.IGNORE_CASE)
    private val clockBare = Regex("""\b(\d{1,2})\s*([ap])\.?m\.?\b""", RegexOption.IGNORE_CASE)
    private val clock24 = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val thousands = Regex("""(?<=\d),(?=\d{3}\b)""")

    fun parse(text: String, today: LocalDate): List<ScannedShift> {
        if (text.isBlank()) return emptyList()
        val flat = text.replace('\u00A0', ' ')
            .replace('\u2022', '\n')
            .replace(thousands, "")
        val platform = Account.fromText(flat) ?: Account.UBER

        val days = mutableListOf<ScannedShift>()
        var summaryCents = 0L

        for (line in flat.lines()) {
            val amounts = money.findAll(line).mapNotNull { cents(it.groupValues[1]) }
                .filter { it in MIN_CENTS..MAX_CENTS }
                .toList()
            if (amounts.isEmpty()) continue

            val dates = datesIn(line, today)
            // A range such as "Feb 24 - Mar 2" is a header, not a night.
            if (dates.size > 1) continue
            val amount = amounts.max()

            if (dates.size == 1 && !summaryLine.containsMatchIn(line)) {
                days += ScannedShift(dates.single(), platform, amount, timeIn(line) ?: -1)
            } else if (summaryLine.containsMatchIn(line)) {
                summaryCents = maxOf(summaryCents, amount)
            }
        }

        val byDate = days.groupBy { it.date }
            .map { (date, rows) -> rows.maxBy { it.cents }.copy(date = date) }
            .sortedBy { it.date }
        if (byDate.size >= 2) return byDate
        if (summaryCents > 0L) return listOf(ScannedShift(today, platform, summaryCents))
        if (byDate.size == 1) return byDate

        // No dates and no summary wording: trust the largest single figure on the screen.
        val total = money.findAll(flat).mapNotNull { cents(it.groupValues[1]) }
            .filter { it in MIN_CENTS..MAX_CENTS }
            .maxOrNull()
            ?: return emptyList()
        return listOf(ScannedShift(today, platform, total))
    }

    private fun datesIn(line: String, today: LocalDate): List<LocalDate> {
        val found = mutableListOf<LocalDate>()
        weekday.find(line)?.let { match -> dayOfWeek(match.groupValues[1])?.let { found += previousOrSame(today, it) } }
        monthDay.find(line)?.let { match ->
            month(match.groupValues[1])?.let { month ->
                match.groupValues[2].toIntOrNull()?.let { day ->
                    runCatching { LocalDate.of(today.year, month, day) }.getOrNull()?.let { date ->
                        found += if (date.isAfter(today.plusDays(1))) date.minusYears(1) else date
                    }
                }
            }
        }
        if (found.isEmpty()) {
            numericDay.find(line)?.let { match ->
                val month = match.groupValues[1].toIntOrNull()
                val day = match.groupValues[2].toIntOrNull()
                if (month != null && day != null) {
                    runCatching { LocalDate.of(today.year, month, day) }.getOrNull()?.let { date ->
                        found += if (date.isAfter(today.plusDays(1))) date.minusYears(1) else date
                    }
                }
            }
        }
        // "Mon, Mar 2" names the same day twice; two matches must not look like a date range.
        return found.distinct()
    }

    /**
     * The clock time a row names, in minutes after midnight. "11:42 PM" and "9 PM" are read as the
     * driver reads them; a bare "21:30" is taken as the 24-hour time it plainly is.
     */
    private fun timeIn(line: String): Int? {
        clock.find(line)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: return null
            val suffix = match.groupValues[3].lowercase()
            return minuteOfDay(hour, minute, suffix)
        }
        clockBare.find(line)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            return minuteOfDay(hour, 0, match.groupValues[2].lowercase())
        }
        clock24.find(line)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: return null
            return hour * 60 + minute
        }
        return null
    }

    private fun minuteOfDay(hour: Int, minute: Int, suffix: String): Int? {
        if (minute !in 0..59) return null
        val resolved = if (suffix.isEmpty()) {
            hour
        } else {
            if (hour !in 1..12) return null
            (hour % 12) + if (suffix == "p") 12 else 0
        }
        if (resolved !in 0..23) return null
        return resolved * 60 + minute
    }

    private fun previousOrSame(today: LocalDate, day: DayOfWeek): LocalDate =
        today.with(TemporalAdjusters.previousOrSame(day))

    private fun dayOfWeek(raw: String): DayOfWeek? = when (raw.take(3).lowercase()) {
        "mon" -> DayOfWeek.MONDAY
        "tue" -> DayOfWeek.TUESDAY
        "wed" -> DayOfWeek.WEDNESDAY
        "thu" -> DayOfWeek.THURSDAY
        "fri" -> DayOfWeek.FRIDAY
        "sat" -> DayOfWeek.SATURDAY
        "sun" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun month(raw: String): Month? = when (raw.take(3).lowercase()) {
        "jan" -> Month.JANUARY
        "feb" -> Month.FEBRUARY
        "mar" -> Month.MARCH
        "apr" -> Month.APRIL
        "may" -> Month.MAY
        "jun" -> Month.JUNE
        "jul" -> Month.JULY
        "aug" -> Month.AUGUST
        "sep" -> Month.SEPTEMBER
        "oct" -> Month.OCTOBER
        "nov" -> Month.NOVEMBER
        "dec" -> Month.DECEMBER
        else -> null
    }

    private fun cents(raw: String): Long? = Money.parseToCents(raw.replace(',', '.'))
}
