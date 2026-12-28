package com.steven.nightlybudget.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The payout-day reminder: one notification at 9:00 on a day a weekly app pays out, listing the
 * money that is still pending for the apps that pay that day.
 *
 * Pure date maths only, so the next trigger and the apps that share a day can be tested on the JVM.
 * [com.steven.nightlybudget.reminders.PayoutReminderAlarm] owns the alarm and the notification.
 */
object PayoutReminder {
    /** The local hour the reminder speaks on a payout day. */
    const val HOUR = 9

    /** Weekly apps whose own payout day is [day]. Instant apps have no scheduled deposit. */
    fun platformsOn(settings: Settings, day: DayOfWeek): List<Account> =
        (Account.GIGS + settings.customAccounts.filter { it.gig })
            .filter { timing(settings, it) == PayoutTiming.WEEKLY }
            .filter { settings.payoutDayFor(it) == day }

    /** The next payout-day reminder in epoch millis, or null when the reminder is off. */
    fun next(
        settings: Settings,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (!settings.payoutReminderEnabled) return null
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = now.toLocalDate()
        for (offset in 0..7) {
            val date = today.plusDays(offset.toLong())
            if (platformsOn(settings, date.dayOfWeek).isEmpty()) continue
            val at = date.atTime(HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            if (at > nowMillis) return at
        }
        return null
    }

    /** The weekly apps that pay out on [today]. */
    fun today(settings: Settings, today: LocalDate): List<Account> =
        platformsOn(settings, today.dayOfWeek)

    private fun timing(settings: Settings, account: Account): PayoutTiming =
        settings.payoutTimings[account]
            ?: if (settings.pendingEnabled) PayoutTiming.WEEKLY else PayoutTiming.INSTANT
}
