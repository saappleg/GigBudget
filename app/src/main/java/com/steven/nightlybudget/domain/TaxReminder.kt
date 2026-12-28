package com.steven.nightlybudget.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The tax-deadline reminder: one notification at 9:00 seven days before each estimated tax
 * deadline, and only while the driver has set a tax rate. If the switch is turned on inside that
 * last week, the reminder speaks once shortly after instead of waiting for the next deadline.
 *
 * Pure date maths only; [com.steven.nightlybudget.reminders.TaxReminderAlarm] owns the alarm, the
 * notification and the note of which deadline was already announced.
 */
object TaxReminder {
    /** How many days before the deadline the reminder speaks. */
    const val DAYS_BEFORE = 7

    /** The local hour the reminder speaks. */
    const val HOUR = 9

    /** How soon an already-open window speaks after the switch is turned on. */
    const val SOON_MILLIS = 15_000L

    /** The next trigger in epoch millis, or null when the reminder is off. */
    fun next(
        settings: Settings,
        nowMillis: Long,
        lastHandledDue: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!settings.taxReminderEnabled || settings.taxPercent <= 0) return null
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = now.toLocalDate()
        val due = Tax.nextDue(today)
        val key = Dates.key(due)
        val remindAt = due.minusDays(DAYS_BEFORE.toLong()).atTime(HOUR, 0)
            .atZone(zone).toInstant().toEpochMilli()
        if (lastHandledDue != key) {
            if (remindAt > nowMillis) return remindAt
            if (!today.isAfter(due)) return nowMillis + SOON_MILLIS
        }
        val later = Tax.nextDue(due.plusDays(1))
        return later.minusDays(DAYS_BEFORE.toLong()).atTime(HOUR, 0)
            .atZone(zone).toInstant().toEpochMilli()
    }

    /** The deadline that is inside its reminder week on [today], or null when none is near. */
    fun dueSoon(state: AppState, today: LocalDate): LocalDate? {
        if (!state.settings.taxReminderEnabled || state.settings.taxPercent <= 0) return null
        val due = Tax.nextDue(today)
        val days = ChronoUnit.DAYS.between(today, due)
        return due.takeIf { days in 0..DAYS_BEFORE.toLong() }
    }
}
