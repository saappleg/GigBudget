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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.ShiftSchedule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The end-of-shift reminder for a night nobody logged. Forecasts, close-outs and statements all
 * read the logged nights, so a missing night quietly thins every figure built on it.
 *
 * Pure date maths only: no Android types here, so the next trigger and the "is it logged?" rule
 * can be tested on the JVM. [LogNudgeAlarm] owns the alarm and the notification.
 */
object LogNudge {
    /** How long after the scheduled shift end the nudge speaks, so a late log is never nagged. */
    const val DELAY_MINUTES = 30

    /** The next scheduled shift end, plus the delay, and the budget night it belongs to. */
    data class Trigger(
        val night: LocalDate,
        val endAtMillis: Long,
        val triggerAtMillis: Long,
    )

    /**
     * The first scheduled shift whose end, plus [DELAY_MINUTES], is still ahead of [nowMillis].
     * Uses each weekday's own shift window and returns null when the nudge is switched off.
     */
    fun next(
        settings: Settings,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Trigger? {
        if (!settings.logNudgeEnabled) return null
        val days = settings.drivingDays.ifEmpty { DayOfWeek.entries.toSet() }
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return (-1L..8L).asSequence()
            .map { offset -> today.plusDays(offset) }
            .filter { night -> night.dayOfWeek in days }
            .map { night ->
                val end = ShiftSchedule.nightEndAtMillis(night, settings, zone)
                Trigger(
                    night = night,
                    endAtMillis = end,
                    triggerAtMillis = end + DELAY_MINUTES * 60_000L,
                )
            }
            .filter { trigger -> trigger.triggerAtMillis > nowMillis }
            .minByOrNull { trigger -> trigger.triggerAtMillis }
    }

    /**
     * True when no shift is saved for [date]. A cost-only row (food or a toll logged on a night the
     * driver did not work) is not a logged night, so it does not silence the nudge.
     */
    fun needsNudge(shifts: List<Shift>, date: LocalDate): Boolean {
        val key = Dates.key(date)
        return shifts.none { shift -> shift.date == key && !shift.costOnly }
    }
}

/**
 * Arms the missing-log nudge and posts its notification. One alarm at a time: it fires after the
 * next scheduled shift end, stays silent when that night already has a shift, and re-arms for the
 * following one.
 */
object LogNudgeAlarm {
    private const val CHANNEL_ID = "log_nudge"
    private const val REQUEST_CODE = 1009
    private const val NOTIFICATION_ID = 46

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ui_lognudge_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.ui_lognudge_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    /** Schedules the next nudge to match the setting, or cancels it and its notification when off. */
    fun sync(context: Context, settings: Settings) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = LogNudge.next(settings, System.currentTimeMillis())
        if (!settings.logNudgeEnabled || trigger == null) {
            runCatching { alarmManager.cancel(pendingIntent(context)) }
            dismiss(context)
            return
        }
        ensureChannel(context)
        val pending = pendingIntent(context, trigger.night, trigger.triggerAtMillis)
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    trigger.triggerAtMillis,
                    pending,
                )
            } else {
                // Without exact alarms a one-shot window still fires close to the end of the shift;
                // the receiver re-arms for the next scheduled night.
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    trigger.triggerAtMillis,
                    pending,
                )
            }
        }.onFailure { failure ->
            AppLog.record(context, "log nudge alarm", failure)
            runCatching {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    trigger.triggerAtMillis,
                    pending,
                )
            }.onFailure { AppLog.record(context, "log nudge fallback alarm", it) }
        }
    }

    private fun pendingIntent(
        context: Context,
        night: LocalDate? = null,
        triggerAtMillis: Long = 0L,
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, LogNudgeReceiver::class.java)
            .setAction(LogNudgeReceiver.ACTION_NUDGE)
            .putExtra(LogNudgeReceiver.EXTRA_NIGHT, night?.let(Dates::key))
            .putExtra(LogNudgeReceiver.EXTRA_TRIGGER, triggerAtMillis),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Posts the nudge for [night]; skipped when the driver blocked notifications. */
    fun show(context: Context, night: LocalDate) {
        ensureChannel(context)
        val label = Dates.short(night)
        val open = PendingIntent.getActivity(
            context,
            1010,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_LOG_SHIFT, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(R.string.ui_lognudge_body, label)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.ui_lognudge_title, label))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.widget_log_shift), open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "log nudge", it) }
    }

    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}

/** Fires after a scheduled shift ends. Silent when that night already has a shift. */
class LogNudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_NUDGE) return
        runCatching {
            val night = intent.getStringExtra(EXTRA_NIGHT)?.let(Dates::parse)
                ?: return@runCatching
            val state = BudgetStore.load(context)
            val settings = state.settings
            if (settings.logNudgeEnabled && LogNudge.needsNudge(state.shifts, night)) {
                LogNudgeAlarm.show(context, night)
            }
            // The alarm is one-shot: chain the next scheduled shift end, even when this one was quiet.
            LogNudgeAlarm.sync(context, settings)
        }.onFailure { AppLog.record(context, "log nudge receiver", it) }
    }

    companion object {
        const val ACTION_NUDGE = "com.steven.nightlybudget.LOG_NUDGE"
        const val EXTRA_NIGHT = "com.steven.nightlybudget.LOG_NUDGE_NIGHT"
        const val EXTRA_TRIGGER = "com.steven.nightlybudget.LOG_NUDGE_TRIGGER"
    }
}
