package com.steven.nightlybudget.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Bills
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Pace
import com.steven.nightlybudget.domain.PaceStage
import com.steven.nightlybudget.domain.QuickLog
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.widget.NightTicker
import com.steven.nightlybudget.widget.WidgetUpdater
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One evening reminder with the night's target. Deliberately plain: a single inexact daily alarm,
 * no foreground service, and no repeating notification spam if the driver never opens the app.
 */
object Reminders {
    private const val CHANNEL_ID = "nightly_target"
    private const val DEFAULT_START_MINUTE = 18 * 60

    /** How long before the scheduled start the reminder speaks. */
    const val REMINDER_LEAD_MINUTES = 60
    private const val REQUEST_CODE = 1001
    private const val NOTIFICATION_ID = 42

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ui_reminders_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.ui_reminders_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Schedules or cancels the daily alarm to match the setting. It fires an hour before the shift
     * the driver scheduled, so a shift that starts at noon is reminded at 11 AM rather than at an
     * evening hour that belonged to this app's old night-only assumption.
     */
    fun sync(
        context: Context,
        enabled: Boolean,
        startMinuteOfDay: Int = DEFAULT_START_MINUTE,
    ) {
        ensureChannel(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = alarmPendingIntent(context)
        if (!enabled) {
            alarmManager.cancel(pending)
            return
        }
        schedule(context, nextTriggerMillis(reminderMinute(startMinuteOfDay)), pending)
    }

    /** Schedules the reminder against the next weekday-specific shift start. */
    fun sync(context: Context, enabled: Boolean, settings: Settings) {
        ensureChannel(context)
        // The missing-log nudge, payout-day reminder and tax-deadline reminder have their own
        // switches and alarms, so they are kept in step here too.
        runCatching { LogNudgeAlarm.sync(context, settings) }
            .onFailure { AppLog.record(context, "log nudge", it) }
        runCatching { PayoutReminderAlarm.sync(context, settings) }
            .onFailure { AppLog.record(context, "payout reminder", it) }
        runCatching { TaxReminderAlarm.sync(context, settings) }
            .onFailure { AppLog.record(context, "tax reminder", it) }
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = alarmPendingIntent(context)
        if (!enabled) {
            alarmManager.cancel(pending)
            return
        }
        schedule(context, nextShiftTriggerMillis(settings), pending)
    }

    private fun nextShiftTriggerMillis(settings: Settings): Long {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val days = settings.drivingDays.ifEmpty { DayOfWeek.entries.toSet() }
        return (0L..7L).asSequence()
            .map { now.toLocalDate().plusDays(it) }
            .filter { it.dayOfWeek in days }
            .map { date ->
                val start = settings.shiftStartMinuteFor(date)
                ShiftSchedule.localDateTimeAtMillis(
                    date,
                    LocalTime.of(start / 60, start % 60),
                    zone,
                ) - REMINDER_LEAD_MINUTES * 60_000L
            }
            .firstOrNull { it > now.toInstant().toEpochMilli() }
            ?: now.toInstant().toEpochMilli() + 30_000L
    }

    /** The clock minute the reminder speaks: one hour before the scheduled start. */
    fun reminderMinute(startMinuteOfDay: Int): Int =
        (startMinuteOfDay.coerceIn(0, 1_439) - REMINDER_LEAD_MINUTES + 1_440) % 1_440

    /**
     * Arms one daily alarm. When the system allows exact alarms this is a single exact wake-up that
     * the receiver re-arms after it fires, so Doze cannot quietly skip the nightly re-post; otherwise
     * it falls back to the inexact repeat the app has always used.
     */
    internal fun schedule(context: Context, atMillis: Long, pending: PendingIntent) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        runCatching {
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    atMillis,
                    AlarmManager.INTERVAL_DAY,
                    pending,
                )
            }
        }
    }

    private fun nextTriggerMillis(minuteOfDay: Int): Long {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val safe = minuteOfDay.coerceIn(0, 1_439)
        var target = now.with(LocalTime.of(safe / 60, safe % 60))
        if (!target.isAfter(now)) target = target.plusDays(1)
        return target.toInstant().toEpochMilli()
    }

    /** The epoch time this reminder next fires at, shared with the mid-shift alert. */
    fun nextTriggerAt(hour: Int): Long = nextTriggerMillis(hour.coerceIn(0, 23) * 60)

    fun nextTriggerAtMinute(minuteOfDay: Int): Long = nextTriggerMillis(minuteOfDay.coerceIn(0, 1_439))

    /** One scheduler for every alert, so callers never have to know how many alarms there are. */
    fun syncPace(context: Context, enabled: Boolean, hour: Int) = PaceAlert.sync(context, enabled, hour)

    /** The cut-off alarm, which starts the new night in the shade and the widget. */
    fun syncRollover(context: Context, enabled: Boolean, minuteOfDay: Int) =
        RolloverAlert.sync(context, enabled, minuteOfDay)

    fun syncRollover(context: Context, enabled: Boolean, settings: Settings) =
        RolloverAlert.sync(context, enabled, settings)

    /** Removes the evening reminder from the shade, after its own "Skip tonight" action. */
    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun alarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_TICK)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Reads the saved document and posts the evening reminder. Safe to call even when the driver
     * has revoked the notification permission: the post is simply skipped.
     */
    fun show(context: Context) {
        ensureChannel(context)
        val state = BudgetStore.load(context)
        if (!state.settings.remindersEnabled) return

        val nowMillis = System.currentTimeMillis()
        val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val today = Dates.nightDateAt(state.settings, nowMillis)
        val target = TargetEngine.compute(state, today, actualNow.toLocalTime(), actualNow, nowMillis)
        val week = target.weekSummary
        // The reminder is about the night ahead. That is tonight when tonight is a driving night,
        // and the next planned night otherwise; calling tomorrow "Tonight" was wrong every rest day.
        val next = target.week.firstOrNull { it.date == today }?.takeIf { it.isNight }
            ?: target.nextShift
        val remaining = ((next?.totalCents ?: 0L) - (next?.coveredCents ?: 0L)).coerceAtLeast(0L)
        val nightWord = when {
            next == null -> ""
            next.date == today -> context.getString(R.string.ui_reminders_today)
            else -> Dates.relative(next.date, today)
        }

        val title = when {
            next == null -> context.getString(R.string.ui_reminders_no_night)
            remaining <= 0L -> context.getString(R.string.ui_reminders_covered, nightWord)
            else -> context.getString(
                R.string.ui_reminders_to_earn,
                nightWord,
                Money.format(remaining),
            )
        }
        val bills = next?.funded.orEmpty().distinctBy { it.itemId }.size
        // A due date is the one thing the nightly number cannot say out loud: it catches a shortfall
        // up over the following week, so a bill can pass its date while every figure still looks
        // right. The nearest bill is named here, ahead of the night's detail when it is overdue.
        val dueBill = Bills.nextDue(state, today)
        val detail = buildString {
            if (dueBill?.overdue == true) {
                append(dueBill.line)
                append(" · ")
            }
            if (next != null) {
                if (bills > 0) {
                    append(
                        context.getString(
                            if (bills == 1) R.string.ui_reminders_detail_bill
                            else R.string.ui_reminders_detail_bills,
                            bills,
                            Money.format(next.allowanceCents),
                        ),
                    )
                } else {
                    append(
                        context.getString(
                            R.string.ui_reminders_detail_allowance,
                            Money.format(next.allowanceCents),
                        ),
                    )
                }
            } else {
                append(context.getString(R.string.ui_reminders_detail_no_nights))
            }
            if (dueBill != null && !dueBill.overdue) {
                append(" · ")
                append(dueBill.line)
            }
        }
        val second = if (week.nightsLeft > 0) {
            context.getString(
                if (week.nightsLeft == 1) R.string.ui_reminders_nights_left_one
                else R.string.ui_reminders_nights_left_many,
                detail,
                week.nightsLeft,
                Dates.short(week.end),
            )
        } else {
            detail
        }

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val logShift = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_LOG_SHIFT, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val skip = PendingIntent.getBroadcast(
            context,
            3,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_SKIP_TONIGHT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(second)
            .setStyle(NotificationCompat.BigTextStyle().bigText(second))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.ui_reminders_action_log_earnings), logShift)
            .addAction(0, context.getString(R.string.ui_reminders_action_skip_shift), skip)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { PrivateNotifications.post(context, NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "reminder", it) }
    }
}

/**
 * The mid-shift warning. It is a second, separate alarm so the evening reminder keeps its promise:
 * this one only fires when the night is actually behind pace.
 */
object PaceAlert {
    private const val REQUEST_CODE = 1002
    private const val NOTIFICATION_ID = 43

    fun sync(context: Context, enabled: Boolean, minuteOfDay: Int) {
        Reminders.ensureChannel(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        if (!enabled) {
            alarmManager.cancel(pending)
            return
        }
        Reminders.schedule(context, Reminders.nextTriggerAtMinute(minuteOfDay), pending)
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, PaceAlertReceiver::class.java).setAction(PaceAlertReceiver.ACTION_TICK)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Posts nothing unless the night is running and behind pace: a warning that fires on a good night
     * stops being a warning.
     */
    fun show(context: Context) {
        Reminders.ensureChannel(context)
        val state = BudgetStore.load(context)
        if (!state.settings.paceAlertEnabled) return

        val today = Dates.nightDateAt(state.settings)
        // The same two figures the Tonight screen's pace card uses, so the warning cannot contradict
        // the card: the night's target, and how much of it the money on hand already covers.
        val number = Tonight.of(state, today)
        val plan = number.plan ?: return
        if (!plan.isNight || number.targetCents <= 0L) return

        // With a shift running, the warning reads the real clock: an alert that assumed the night
        // started on the hour in Settings could nag a driver who was simply late out.
        val worked = if (state.activeShiftStartedAt != null) {
            ShiftClock.workingMinutes(state, System.currentTimeMillis())
        } else {
            0L
        }
        val pace = if (worked > 0L) {
            Pace.fromClock(
                targetCents = number.targetCents,
                earnedCents = number.coveredCents,
                workedMinutes = worked,
                plannedMinutes = ShiftClock.plannedMinutes(state, today),
            )
        } else {
            val startMinute = state.settings.shiftStartMinuteFor(today)
            Pace.compute(
                targetCents = number.targetCents,
                earnedCents = number.coveredCents,
                startHour = startMinute / 60,
                shiftMinutes = ShiftClock.plannedMinutes(state, today),
                now = LocalTime.now(),
                earlyHourCutoff = state.settings.nightCutoffHour,
                startMinuteOfDay = startMinute,
                earlyCutoffMinuteOfDay = state.settings.cutoffMinuteForBudgetDate(today),
            )
        }
        if (pace.stage != PaceStage.DURING || pace.onPace) return

        val title = context.getString(
            R.string.ui_reminders_pace_title,
            Money.format(pace.remainingCents),
            Money.format(pace.neededPerHourCents),
        )
        val body = context.getString(
            R.string.ui_reminders_pace_body,
            pace.minutesLeft,
            Money.format(-pace.aheadCents),
            Money.format(state.settings.minPerHourCents),
        )

        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, "nightly_target")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { PrivateNotifications.post(context, NOTIFICATION_ID, notification) }
    }
}

/**
 * The cut-off hour is when the app starts calling a new night tonight, so it is also the moment the
 * shade and the widget have to move. One short notification says which night is now running and
 * what it asks for, instead of the switch happening silently.
 */
object RolloverAlert {
    private const val CHANNEL_ID = "new_night"
    private const val REQUEST_CODE = 1003
    private const val NOTIFICATION_ID = 45

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.ui_reminders_channel_new_night),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.ui_reminders_channel_new_night_description)
            },
        )
    }

    fun sync(context: Context, enabled: Boolean, hour: Int) {
        ensureChannel(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        if (!enabled) {
            alarmManager.cancel(pending)
            return
        }
        Reminders.schedule(context, Reminders.nextTriggerAt(hour), pending)
    }

    fun sync(context: Context, enabled: Boolean, settings: Settings) {
        ensureChannel(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        if (!enabled) {
            alarmManager.cancel(pending)
            return
        }
        val next = ShiftSchedule.nextBudgetBoundaryAfterMillis(settings = settings)
        Reminders.schedule(context, next, pending)
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, RolloverReceiver::class.java).setAction(RolloverReceiver.ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Posts nothing on a rest night: a reminder about a night nobody drives is noise. */
    fun show(context: Context) {
        val state = BudgetStore.load(context)
        if (!state.settings.remindersEnabled) return
        ensureChannel(context)
        val nowMillis = System.currentTimeMillis()
        val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val night = Dates.nightDateAt(state.settings, nowMillis)
        val target = TargetEngine.compute(state, night, actualNow.toLocalTime(), actualNow, nowMillis)
        val plan = target.week.firstOrNull { it.date == night } ?: return
        if (!plan.isNight) return
        val remaining = (plan.totalCents - plan.coveredCents).coerceAtLeast(0L)
        val title = if (remaining <= 0L) {
            context.getString(R.string.ui_reminders_new_night_covered)
        } else {
            context.getString(
                R.string.ui_reminders_new_night_to_earn,
                Money.format(remaining),
            )
        }
        val bills = plan.funded.distinctBy { it.itemId }.size
        val body = buildString {
            if (bills > 0) {
                append(
                    context.getString(
                        if (bills == 1) R.string.ui_reminders_new_night_body_bill
                        else R.string.ui_reminders_new_night_body_bills,
                        bills,
                        Money.format(plan.allowanceCents),
                        Dates.short(night),
                    ),
                )
            } else {
                append(
                    context.getString(
                        R.string.ui_reminders_new_night_body_plain,
                        Money.format(plan.allowanceCents),
                        Dates.short(night),
                    ),
                )
            }
        }

        val open = PendingIntent.getActivity(
            context,
            4,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { PrivateNotifications.post(context, NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "new night", it) }
    }
}

class RolloverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TICK) return
        // A receiver that throws takes the whole process down with a "keeps stopping" dialog, and
        // a nightly alarm is the worst place for that to happen. Each step is reported, not fatal.
        runCatching { RolloverAlert.show(context) }
            .onFailure { AppLog.record(context, "new night", it) }
        // The date just moved, so every surface that prints it has to be worked out again.
        runCatching {
            val state = BudgetStore.load(context)
            LiveTonight.sync(context, state)
            WidgetUpdater.request(context)
            Reminders.syncRollover(context, state.settings.remindersEnabled, state.settings)
        }.onFailure { AppLog.record(context, "new night", it) }
    }

    companion object {
        const val ACTION_TICK = "com.steven.nightlybudget.NEW_NIGHT_TICK"
    }
}

class PaceAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TICK) return
        runCatching { PaceAlert.show(context) }
            .onFailure { AppLog.record(context, "pace alert", it) }
        // An exact alarm is a one-shot: chain the next one, and refresh the shade while awake so a
        // mid-shift figure is never hours old. Chaining is the part that must not be skipped, so a
        // failed post above never prevents the next alarm from being armed.
        runCatching {
            val state = BudgetStore.load(context)
            Reminders.syncPace(context, state.settings.paceAlertEnabled, state.settings.paceAlertHour)
            LiveTonight.sync(context, state)
        }.onFailure { AppLog.record(context, "pace alert", it) }
    }

    companion object {
        const val ACTION_TICK = "com.steven.nightlybudget.PACE_ALERT_TICK"
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        // A crash in a background receiver is a "Gig Budget keeps stopping" dialog over the
        // driver's map. Nothing this receiver does is worth that, so a failure is written to the
        // problem log and the process carries on.
        runCatching {
            when (action) {
                ACTION_TICK -> {
                    Reminders.show(context)
                    // The evening alarm is the night's first wake-up, so the shade is re-posted here:
                    // without it a notification left over from yesterday would still be on screen.
                    val state = BudgetStore.load(context)
                    LiveTonight.sync(context, state)
                    // Re-arm the next daily wake-up, because an exact alarm fires only once.
                    Reminders.sync(
                        context,
                        state.settings.remindersEnabled,
                        state.settings,
                    )
                }
                ACTION_SKIP_TONIGHT -> {
                    val state = BudgetStore.load(context)
                    if (state.settings.securityLockEnabled) {
                        context.startActivity(Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    } else {
                        BudgetRepository.get(context).setSkipped(Dates.nightDateAt(state.settings), true)
                        Reminders.dismiss(context)
                    }
                }
                // Android 14 lets an ongoing card be swiped away. The document decides whether the
                // card should exist at all, so a shade turned off in Settings stays off; otherwise
                // the number goes straight back where the driver looks for it.
                ACTION_SHADE_DISMISSED -> {
                    val state = BudgetStore.load(context)
                    LiveTonight.sync(context, state)
                }
                ACTION_QUICK_LOG -> quickLog(context, intent)
            }
        }.onFailure { AppLog.record(context, action, it) }
    }

    /**
     * Adds one fare to tonight's shift. The toast repeats the new night total, so the driver sees the
     * rides adding up without opening the app. On Android versions without inline replies the text is
     * missing, so the app's own shift dialog opens instead.
     */
    private fun quickLog(context: Context, intent: Intent) {
        val repository = BudgetRepository.get(context)
        if (repository.state.value.settings.securityLockEnabled) {
            context.startActivity(Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_LOG_SHIFT, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return
        }
        val platform = intent.getStringExtra(EXTRA_PLATFORM)
            ?.let { name -> repository.state.value.gigAccounts().firstOrNull { it.name == name } }
            ?: return
        val typed = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(EXTRA_REPLY)
            ?.toString()
        val entry = QuickLog.entry(typed)
        if (entry == null) {
            runCatching {
                context.startActivity(
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_LOG_SHIFT, true)
                    },
                )
            }
            return
        }
        if (!repository.quickLog(platform, entry.fareCents, entry.tipCents)) {
            android.widget.Toast.makeText(context, R.string.gigbudget_save_failed, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val today = Dates.key(Dates.nightDateAt(repository.state.value.settings))
        val tonight = repository.state.value.shifts.filter { it.date == today }
        val total = tonight.sumOf { it.earningsCents }
        val tips = tonight.sumOf { it.tipsCents }
        val logged = buildString {
            append(platform.label)
            if (entry.fareCents > 0L) append(" +${Money.format(entry.fareCents)}")
            if (entry.tipCents > 0L) {
                append(" ")
                append(
                    context.getString(
                        R.string.ui_reminders_toast_tip,
                        Money.format(entry.tipCents),
                    ),
                )
            }
            append(" ")
            append(
                context.getString(
                    R.string.ui_reminders_toast_tonight,
                    Money.format(total),
                ),
            )
            if (tips > 0L) {
                append(" ")
                append(
                    context.getString(
                        R.string.ui_reminders_toast_tips,
                        Money.format(tips),
                    ),
                )
            }
        }
        Toast.makeText(context, logged, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val ACTION_TICK = "com.steven.nightlybudget.REMINDER_TICK"
        const val ACTION_SKIP_TONIGHT = "com.steven.nightlybudget.SKIP_TONIGHT"
        const val ACTION_QUICK_LOG = "com.steven.nightlybudget.QUICK_LOG"
        const val ACTION_SHADE_DISMISSED = "com.steven.nightlybudget.SHADE_DISMISSED"
        const val EXTRA_PLATFORM = "com.steven.nightlybudget.EXTRA_PLATFORM"
        const val EXTRA_REPLY = "com.steven.nightlybudget.EXTRA_REPLY"
    }
}

/**
 * Puts the app back after anything that is allowed to forget it: a reboot, an app update, a clock
 * or time-zone change, and the driver finally granting exact alarms.
 *
 * Alarms do not survive a reboot, and Android drops every alarm an app had armed when the app is
 * updated — so an evening reminder could go quiet for good on a phone that was only ever updated,
 * which is every phone this app is installed on. A notification is cleared by the same events, so
 * the live card and the widget are rebuilt here too rather than waiting for the app to be opened.
 */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in RESTORED) return
        val repository = runCatching { BudgetRepository.get(context) }
            .onFailure { AppLog.record(context, "restore after $action", it) }
            .getOrNull()
        repository?.let {
            runCatching { it.reloadFromDisk() }
                .onFailure { error -> AppLog.record(context, "reload after $action", error) }
            runCatching { it.reconcileExpiredShift() }
                .onFailure { error -> AppLog.record(context, "restore shift end after $action", error) }
        }
        val state = runCatching { BudgetStore.load(context) }
            .onFailure { AppLog.record(context, "restore after $action", it) }
            .getOrNull() ?: return
        // Each surface is rebuilt on its own: one that cannot (a launcher that refuses a redraw,
        // say) must not stop the others, and above all must not stop the alarms being re-armed.
        runCatching {
            ShiftEndAlarm.sync(context, state)
            TargetBoundaryAlarm.sync(context, state)
            Reminders.sync(context, state.settings.remindersEnabled, state.settings)
            Reminders.syncPace(context, state.settings.paceAlertEnabled, state.settings.paceAlertHour)
            Reminders.syncRollover(
                context,
                state.settings.remindersEnabled,
                state.settings,
            )
            BillReminderAlarm.sync(context, state)
            WeeklyRecapAlarm.sync(context, state.settings)
        }.onFailure { AppLog.record(context, "restore after $action", it) }
        runCatching { LiveTonight.sync(context, state) }
            .onFailure { AppLog.record(context, "restore after $action", it) }
        runCatching { WidgetUpdater.request(context) }
            .onFailure { AppLog.record(context, "restore after $action", it) }
        runCatching { NightTicker.sync(context) }
            .onFailure { AppLog.record(context, "restore after $action", it) }
        runCatching { TonightTileService.refresh(context) }
            .onFailure { AppLog.record(context, "restore after $action", it) }
    }

    companion object {
        /**
         * The broadcasts that invalidate what the app armed. `SCHEDULE_EXACT_ALARM_PERMISSION_
         * STATE_CHANGED` is the one Android sends when the driver allows exact alarms: without it
         * the alarms stay inexact (or missing) until the app is next opened.
         */
        val RESTORED = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
