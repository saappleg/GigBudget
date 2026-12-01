package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Dates {
    val iso: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val short: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val withYear: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val clockLabel: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    fun parse(value: String?): LocalDate? {
        if (value.isNullOrBlank()) return null
        return try {
            LocalDate.parse(value, iso)
        } catch (e: Exception) {
            null
        }
    }

    fun key(date: LocalDate): String = date.format(iso)

    /** "HH:mm" for storage, or null when the text is not a time. */
    fun parseTime(value: String?): LocalTime? {
        if (value.isNullOrBlank()) return null
        return try {
            LocalTime.parse(value, clock)
        } catch (e: Exception) {
            null
        }
    }

    fun timeKey(time: LocalTime): String = time.format(clock)

    /** "9:30 PM" for the screen. */
    fun clockLabel(time: LocalTime): String = time.format(clockLabel)

    fun short(date: LocalDate): String = date.format(short)

    fun withYear(date: LocalDate): String = date.format(withYear)

    fun weekdayInitial(day: DayOfWeek): String = day.name.take(1)

    fun relative(date: LocalDate, today: LocalDate): String = when {
        date == today -> "Tonight"
        date == today.plusDays(1) -> "Tomorrow night"
        date.isBefore(today) -> short(date)
        else -> short(date)
    }

    /**
     * Monthly recurrence keeps a month-end due date at the end of every month:
     * Jan 31 -> Feb 28/29 -> Mar 31. Any other day keeps its day number, clamped by the month.
     */
    fun nextMonthly(due: LocalDate): LocalDate = nextMonths(due, 1)

    /** The same day [months] on, keeping a month-end date at the end of whichever month it lands in. */
    fun nextMonths(due: LocalDate, months: Long): LocalDate {
        val wasLastDayOfMonth = due.dayOfMonth == due.lengthOfMonth()
        val next = due.plusMonths(months)
        return if (wasLastDayOfMonth) next.withDayOfMonth(next.lengthOfMonth()) else next
    }

    /** A year on. A Feb 29 renewal lands on Feb 28 in a common year, which Java clamps for us. */
    fun nextYearly(due: LocalDate): LocalDate = due.plusYears(1)

    /**
     * Twice-a-month bills land on the 1st and the 15th. Starting from a day below the 15th the next
     * occurrence is the 15th of the same month; from the 15th onward it is the 1st of the next month.
     */
    fun nextSemiMonthly(due: LocalDate): LocalDate =
        if (due.dayOfMonth < 15) due.withDayOfMonth(15) else due.plusMonths(1).withDayOfMonth(1)

    fun advance(due: LocalDate, recurrence: Recurrence): LocalDate? = when (recurrence) {
        Recurrence.ONE_TIME -> null
        Recurrence.DAILY -> due.plusDays(1)
        Recurrence.WEEKLY -> due.plusWeeks(1)
        Recurrence.BIWEEKLY -> due.plusWeeks(2)
        Recurrence.MONTHLY -> nextMonthly(due)
        Recurrence.QUARTERLY -> nextMonths(due, 3)
        Recurrence.YEARLY -> nextYearly(due)
        Recurrence.SEMIMONTHLY -> nextSemiMonthly(due)
    }

    /**
     * Which night it is. Before the cut-off hour the night that began yesterday is still running,
     * so a 2 a.m. glance sees the night that was driven rather than the calendar's new day; at the
     * cut-off the app starts calling the new night tonight. One rule for the screen, the shade, the
     * widget and a logged fare, so they cannot disagree about the date.
     */
    fun nightDate(cutoffHour: Int, at: LocalDateTime = LocalDateTime.now()): LocalDate {
        val calendar = at.toLocalDate()
        return if (at.hour < cutoffHour.coerceIn(0, 12)) calendar.minusDays(1) else calendar
    }

    /**
     * A rideshare week starts on the driver's payout day, not on Monday. Everything the app calls a
     * week (the weekly total, the history bars) is aligned with the money actually landing.
     */
    fun payWeekStart(date: LocalDate, payoutDay: DayOfWeek): LocalDate =
        date.with(java.time.temporal.TemporalAdjusters.previousOrSame(payoutDay))
}
