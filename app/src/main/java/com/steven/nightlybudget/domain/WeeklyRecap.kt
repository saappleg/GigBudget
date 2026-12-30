package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One finished pay week as the weekly summary reads it. */
data class WeeklyRecapReading(
    val start: LocalDate,
    val end: LocalDate,
    val nights: Int,
    val earnedCents: Long,
    val minutes: Int,
    val spentCents: Long,
) {
    /** What the night paid per worked hour across the week, or 0 when no hours were logged. */
    val perHourCents: Long get() = if (minutes <= 0) 0L else earnedCents * 60L / minutes
    val hasData: Boolean get() = nights > 0
}

/**
 * The weekly summary: one notification at 10:00 on the driver's payout day, adding up the pay
 * week that just ended — nights, earnings, tips, hours, rate and what was spent.
 *
 * The week is the driver's own pay week, the same one History and the weekly total read. Pure
 * date and sum maths only; [com.steven.nightlybudget.reminders.WeeklyRecapAlarm] owns the alarm
 * and the notification.
 */
object WeeklyRecap {
    /** The local hour the summary speaks on the payout day. */
    const val HOUR = 10

    /** The next payout-day summary in epoch millis, or null when the switch is off. */
    fun next(
        settings: Settings,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!settings.weeklyRecapEnabled) return null
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = now.toLocalDate()
        for (offset in 0..7) {
            val date = today.plusDays(offset.toLong())
            if (date.dayOfWeek != settings.payoutDay) continue
            val at = date.atTime(HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            if (at > nowMillis) return at
        }
        return null
    }

    /**
     * The pay week that ended the day before [on], the day the summary speaks. A summary delayed
     * past midnight still describes the same finished week, because the pay week only turns on
     * the next payout day.
     */
    fun weekEndingBefore(settings: Settings, on: LocalDate): Pair<LocalDate, LocalDate> {
        val currentStart = Dates.payWeekStart(on, settings.payoutDay)
        return currentStart.minusDays(7) to currentStart.minusDays(1)
    }

    /** The finished pay week's totals, read from the logged nights only. */
    fun read(state: AppState, on: LocalDate): WeeklyRecapReading {
        val (start, end) = weekEndingBefore(state.settings, on)
        val week = state.shifts.filter { shift ->
            val day = Dates.parse(shift.date) ?: return@filter false
            !day.isBefore(start) && !day.isAfter(end)
        }
        // A row that only holds costs (a meal logged before the night) is spending on the week,
        // never a night worked, the same way every night count in the app reads it.
        val worked = week.filterNot { it.costOnly }
        return WeeklyRecapReading(
            start = start,
            end = end,
            nights = worked.size,
            earnedCents = worked.sumOf { it.earningsCents.coerceAtLeast(0L) },
            minutes = worked.sumOf { it.minutes.coerceAtLeast(0) },
            spentCents = week.sumOf { it.expensesCents.coerceAtLeast(0L) },
        )
    }
}
