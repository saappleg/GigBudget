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
import com.steven.nightlybudget.domain.Feasibility
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.WeeklyRecap
import com.steven.nightlybudget.domain.WeeklyRecapReading
import java.time.Instant
import java.time.ZoneId

/**
 * Arms the weekly summary and posts its notification. One alarm at a time: it fires at 10:00 on
 * the driver's payout day and adds up the pay week that just ended, then re-arms for the next
 * payout day.
 */
object WeeklyRecapAlarm {
    private const val CHANNEL_ID = "weekly_recap"
    private const val REQUEST_CODE = 1018
    private const val NOTIFICATION_ID = 51

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ui_weeklyrecapalarm_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.ui_weeklyrecapalarm_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    /** Schedules the next weekly summary, or cancels it when the switch is off. */
    fun sync(context: Context, settings: Settings) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = WeeklyRecap.next(settings, System.currentTimeMillis())
        if (!settings.weeklyRecapEnabled || trigger == null) {
            runCatching { alarmManager.cancel(pendingIntent(context)) }
            if (!settings.weeklyRecapEnabled) dismiss(context)
            return
        }
        ensureChannel(context)
        val pending = pendingIntent(context)
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    trigger,
                    pending,
                )
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }
        }.onFailure { failure ->
            AppLog.record(context, "weekly summary alarm", failure)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }.onFailure { AppLog.record(context, "weekly summary fallback alarm", it) }
        }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, WeeklyRecapReceiver::class.java)
            .setAction(WeeklyRecapReceiver.ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Posts the summary for the finished pay week in [reading]. */
    fun show(context: Context, reading: WeeklyRecapReading) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            1019,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title: String
        val body: String
        if (reading.hasData) {
            title = context.getString(
                R.string.ui_weeklyrecapalarm_title,
                Money.format(reading.earnedCents),
            )
            val nights = if (reading.nights == 1) {
                context.getString(R.string.ui_weeklyrecapalarm_one_night)
            } else {
                context.getString(R.string.ui_weeklyrecapalarm_nights, reading.nights)
            }
            val parts = buildList {
                add(nights)
                if (reading.minutes > 0) {
                    add(
                        context.getString(
                            R.string.ui_weeklyrecapalarm_hours,
                            Feasibility.duration(reading.minutes),
                        ),
                    )
                    add(
                        context.getString(
                            R.string.ui_weeklyrecapalarm_rate,
                            Money.format(reading.perHourCents),
                        ),
                    )
                }
                if (reading.spentCents > 0L) {
                    add(
                        context.getString(
                            R.string.ui_weeklyrecapalarm_spent,
                            Money.format(reading.spentCents),
                        ),
                    )
                }
            }
            body = parts.joinToString(" · ")
        } else {
            title = context.getString(R.string.ui_weeklyrecapalarm_empty_title)
            body = context.getString(
                R.string.ui_weeklyrecapalarm_empty_body,
                Dates.short(reading.start),
                Dates.short(reading.end),
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.ui_weeklyrecapalarm_action), open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "weekly summary", it) }
    }

    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}

/** Fires at 10:00 on the driver's payout day to summarize the finished pay week. */
class WeeklyRecapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_REMIND) return
        runCatching {
            val state = BudgetStore.load(context)
            if (state.settings.weeklyRecapEnabled) {
                val today = Instant.ofEpochMilli(System.currentTimeMillis())
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                val reading = WeeklyRecap.read(state, today)
                WeeklyRecapAlarm.show(context, reading)
                AppLog.record(
                    context,
                    "weekly summary",
                    "${Dates.key(reading.start)}..${Dates.key(reading.end)} · ${reading.nights} nights · " +
                        Money.format(reading.earnedCents),
                )
            }
            WeeklyRecapAlarm.sync(context, state.settings)
        }.onFailure { AppLog.record(context, "weekly summary receiver", it) }
    }

    companion object {
        const val ACTION_REMIND = "com.steven.nightlybudget.WEEKLY_RECAP"
    }
}
