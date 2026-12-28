package com.steven.nightlybudget.domain

import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** One payout a pasted statement line describes, waiting for the driver to confirm it. */
data class PayoutImportRow(
    val date: LocalDate,
    val platform: Account,
    val cents: Long,
    /** The trimmed source line, so the review list can show where the row came from. */
    val line: String,
) {
    fun toPayout(id: String = UUID.randomUUID().toString()): Payout =
        Payout(id = id, date = Dates.key(date), platform = platform, cents = cents)
}

/** What a block of text gave: the rows that look like payouts and how many other lines were skipped. */
data class PayoutImportReading(
    val rows: List<PayoutImportRow> = emptyList(),
    val skippedLines: Int = 0,
) {
    val isEmpty: Boolean get() = rows.isEmpty()

    fun toPayouts(): List<Payout> = rows.map { it.toPayout() }
}

/**
 * Reads payout lines out of pasted statement text or a screenshot's words.
 *
 * This never writes anything: it returns candidates and the screen shows them for the driver to
 * check. A line counts only when it carries a real date and one positive money amount; headers,
 * totals and adjustment lines are skipped instead of guessed at.
 */
object PayoutImport {
    private val isoDate = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val usDate = Regex("""\b(\d{1,2})/(\d{1,2})/(\d{2,4})\b""")
    private val namedDate = Regex(
        """\b(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})\b""",
        RegexOption.IGNORE_CASE,
    )

    /** A money token that carries its own dollar sign: "$812.40", "$1,234", "-$12.00". */
    private val dollarAmount = Regex("""(-?)\$\s?([0-9][0-9,]*(?:\.[0-9]{2})?)""")

    /**
     * A bare decimal amount without a dollar sign. Two decimals are required, so a date, a ride
     * count or an odometer reading is not mistaken for money.
     */
    private val bareAmount = Regex("""(?<![\d/.,])([0-9][0-9,]*(?:\.[0-9]{2}))(?![\d/.,])""")

    private val monthNames = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private val platformWords = mapOf(
        Account.UBER to listOf("uber"),
        Account.LYFT to listOf("lyft"),
        Account.DOORDASH to listOf("doordash", "door dash"),
        Account.SPARK to listOf("walmart", "spark"),
        Account.FLEX to listOf("amazon flex"),
    )

    /**
     * Parses [text] one line at a time. A line that names no app uses the single app named
     * elsewhere in the text; when the text names several apps or none, [fallbackPlatform] is used.
     */
    fun parse(text: String, fallbackPlatform: Account = Account.UBER): PayoutImportReading {
        val fallback = if (fallbackPlatform.gig) fallbackPlatform else Account.UBER
        val namedElsewhere = namedPlatforms(text)
        val defaultPlatform = namedElsewhere.singleOrNull() ?: fallback
        val rows = mutableListOf<PayoutImportRow>()
        var skipped = 0

        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            val date = parseDate(line)
            val cents = parseAmount(line)
            if (date == null || cents == null) {
                skipped++
                return@forEach
            }
            val platform = Account.fromText(line)?.takeIf { it.gig } ?: defaultPlatform
            rows += PayoutImportRow(date = date, platform = platform, cents = cents, line = line)
        }
        return PayoutImportReading(rows = rows, skippedLines = skipped)
    }

    /** Parses ISO (2026-12-22), US (12/22/2026) and named (Dec 22, 2026) dates. */
    fun parseDate(text: String): LocalDate? {
        isoDate.find(text)?.let { match ->
            localDate(
                match.groupValues[1].toIntOrNull(),
                match.groupValues[2].toIntOrNull(),
                match.groupValues[3].toIntOrNull(),
            )?.let { return it }
        }
        usDate.find(text)?.let { match ->
            localDate(
                year = match.groupValues[3].toIntOrNull()?.let { fullYear(it) },
                month = match.groupValues[1].toIntOrNull(),
                day = match.groupValues[2].toIntOrNull(),
            )?.let { return it }
        }
        namedDate.findAll(text).forEach { match ->
            val month = monthNames[match.groupValues[1].take(3).lowercase(Locale.US)]
            localDate(
                year = match.groupValues[3].toIntOrNull(),
                month = month,
                day = match.groupValues[2].toIntOrNull(),
            )?.let { return it }
        }
        return null
    }

    /**
     * The last positive money figure on the line: statements put the net amount at the end of the
     * row ("Gross $1,000.00  Fee $0.00  Net $950.00"). A negative figure is a deduction, not a
     * payout, so the line is not read as one.
     */
    private fun parseAmount(line: String): Long? {
        val dollars = dollarAmount.findAll(line).toList()
        if (dollars.isNotEmpty()) {
            val last = dollars.last()
            if (last.groupValues[1] == "-") return null
            if (isParenthesised(line, last.range.first)) return null
            return Money.parseToCents(last.groupValues[2])?.takeIf { it > 0L }
        }
        val bare = bareAmount.findAll(line).toList()
        if (bare.isEmpty()) return null
        val last = bare.last()
        if (last.range.first > 0 && line[last.range.first - 1] == '-') return null
        if (isParenthesised(line, last.range.first)) return null
        return Money.parseToCents(last.groupValues[1])?.takeIf { it > 0L }
    }

    /** "($12.00)" is an accounting negative, not a payout. */
    private fun isParenthesised(line: String, start: Int): Boolean {
        var index = start - 1
        while (index >= 0 && line[index] == ' ') index--
        if (index < 0 || line[index] != '(') return false
        var end = start
        while (end < line.length && line[end] != ')') end++
        return end < line.length
    }

    private fun localDate(year: Int?, month: Int?, day: Int?): LocalDate? {
        if (year == null || month == null || day == null) return null
        if (year !in 2000..2100) return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    private fun fullYear(value: Int): Int = if (value < 100) 2000 + value else value

    private fun namedPlatforms(text: String): Set<Account> {
        val lower = text.lowercase(Locale.US)
        return platformWords.filterValues { words -> words.any { it in lower } }.keys
    }
}
