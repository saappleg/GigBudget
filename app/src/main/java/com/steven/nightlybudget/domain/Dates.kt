package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneId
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
        return if (at.hour < cutoffHour.coerceIn(0, 23)) calendar.minusDays(1) else calendar
    }

    /** Minute-precision version used by the saved cutoff setting and current device clock. */
    fun nightDateAt(cutoffMinuteOfDay: Int): LocalDate =
        nightDateAt(cutoffMinuteOfDay, System.currentTimeMillis())

    /** Fixed local clock overload for deterministic callers that do not need a DST offset. */
    fun nightDateAt(cutoffMinuteOfDay: Int, at: LocalDateTime): LocalDate {
        val zone = ZoneId.systemDefault()
        return nightDateAt(cutoffMinuteOfDay, at.atZone(zone).toInstant().toEpochMilli(), zone)
    }

    /** Uses the actual instant so the repeated fall-back hour cannot move the budget date twice. */
    fun nightDateAt(
        cutoffMinuteOfDay: Int,
        atMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate {
        val cutoff = cutoffMinuteOfDay.coerceIn(0, 1_439)
        val at = Instant.ofEpochMilli(atMillis).atZone(zone)
        val cutoffTime = LocalTime.of(cutoff / 60, cutoff % 60)
        val boundary = ShiftSchedule.localDateTimeAtMillis(at.toLocalDate(), cutoffTime, zone)
        return if (atMillis < boundary) at.toLocalDate().minusDays(1) else at.toLocalDate()
    }

    /** Settings-aware budget date, including weekday-specific shift-end cutoffs when selected. */
    fun nightDateAt(
        settings: Settings,
        atMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate = ShiftSchedule.budgetNightDateAt(settings, atMillis, zone)

    /** Local wall-clock overload for deterministic calculations. */
    fun nightDateAt(settings: Settings, at: LocalDateTime): LocalDate {
        val zone = ZoneId.systemDefault()
        return nightDateAt(settings, at.atZone(zone).toInstant().toEpochMilli(), zone)
    }

    /**
     * A rideshare week starts on the driver's payout day, not on Monday. Everything the app calls a
     * week (the weekly total, the history bars) is aligned with the money actually landing.
     */
    fun payWeekStart(date: LocalDate, payoutDay: DayOfWeek): LocalDate =
        date.with(java.time.temporal.TemporalAdjusters.previousOrSame(payoutDay))
}
