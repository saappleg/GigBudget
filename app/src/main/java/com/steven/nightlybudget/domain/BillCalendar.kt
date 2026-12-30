package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One bill payment placed on a calendar day. */
data class CalendarBill(val item: BudgetItem, val due: LocalDate) {
    /** Stable id for this bill payment, so importing the file twice does not double the dates. */
    val uid: String get() = "${item.id}-${DateTimeFormatter.BASIC_ISO_DATE.format(due)}@gigbudget"

    /** "Power due · $120.00", in the app's language. */
    val summary: String
        get() = DomainText.t(
            "${item.name} due · ${Money.format(item.amountDueCents)}",
            "${item.name} vence · ${Money.format(item.amountDueCents)}",
        )
}

/**
 * Builds a calendar (.ics) file of bill due dates for the next [MONTHS_AHEAD] months.
 *
 * Each payment is an all-day event on its own due date, built from the same repeat schedule the
 * bill cards read, so a bill that was told to stop never adds a date it will not reach. Open bills
 * with money still owed only: a paused or settled bill adds nothing. The driver shares the file
 * through the phone's own share sheet; the app never asks for a calendar permission.
 */
object BillCalendar {
    /** How far ahead the file places dates. */
    const val MONTHS_AHEAD = 12L

    /**
     * Most events one file carries. A daily bill adds 366 dates in a year, so this is high
     * enough for any single bill to cover the whole window.
     */
    const val MAX_EVENTS = 500

    fun events(state: AppState, today: LocalDate): List<CalendarBill> {
        val lastDay = today.plusMonths(MONTHS_AHEAD)
        return state.items
            .asSequence()
            .filter { !it.closed && !it.paused && it.amountDueCents > 0L }
            .flatMap { item ->
                val dates = if (Repeat.isRepeat(item)) {
                    Repeat.schedule(item, MAX_EVENTS).map { it.date }
                } else {
                    listOfNotNull(item.due)
                }
                dates.asSequence()
                    .filter { !it.isBefore(today) && !it.isAfter(lastDay) }
                    .map { date -> CalendarBill(item, date) }
            }
            .sortedWith(compareBy({ it.due }, { it.item.name }))
            .take(MAX_EVENTS)
            .toList()
    }

    /**
     * The file itself. Every event is an all-day date; RFC 5545 treats the end date as exclusive,
     * so it is the day after the due date. Text is escaped and lines are folded at 74 characters,
     * which keeps long bill names readable in every calendar app.
     */
    fun ics(state: AppState, today: LocalDate, now: Instant = Instant.now()): String {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC)
            .format(now)
        val day = DateTimeFormatter.BASIC_ISO_DATE
        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//Gig Budget//Bill due dates//EN",
            "CALSCALE:GREGORIAN",
            "X-WR-CALNAME:" + escape(DomainText.t("Gig Budget bills", "Facturas de Gig Budget")),
        )
        events(state, today).forEach { event ->
            lines += "BEGIN:VEVENT"
            lines += "UID:${event.uid}"
            lines += "DTSTAMP:$stamp"
            lines += "DTSTART;VALUE=DATE:${day.format(event.due)}"
            lines += "DTEND;VALUE=DATE:${day.format(event.due.plusDays(1))}"
            lines += "SUMMARY:" + escape(event.summary)
            lines += "DESCRIPTION:" + escape(
                DomainText.t(
                    "${Money.format(event.item.amountDueCents)} is owed. From Gig Budget.",
                    "Se deben ${Money.format(event.item.amountDueCents)}. De Gig Budget.",
                ),
            )
            lines += "END:VEVENT"
        }
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n") { fold(it) } + "\r\n"
    }

    /** Escapes the characters RFC 5545 gives a meaning to inside a text value. */
    private fun escape(text: String): String = text
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace("\r", "\\n")

    /** Folds a content line at 74 octets with a leading space on each continuation. */
    private fun fold(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 74) return line
        return buildString {
            var used = 0
            var first = true
            var index = 0
            while (index < line.length) {
                val codePoint = line.codePointAt(index)
                val text = String(Character.toChars(codePoint))
                val bytes = text.toByteArray(Charsets.UTF_8).size
                val limit = if (first) 74 else 73
                if (used > 0 && used + bytes > limit) {
                    append("\r\n ")
                    first = false
                    used = 0
                }
                append(text)
                used += bytes
                index += Character.charCount(codePoint)
            }
        }
    }
}
