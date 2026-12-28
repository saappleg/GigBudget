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
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.PayoutReminder
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.Settings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Arms the payout-day reminder and posts its notification. One alarm at a time: it fires at 9:00
 * on the next day any weekly app pays out, stays silent when no money is pending for those apps,
 * and re-arms for the next payout day.
 */
object PayoutReminderAlarm {
    private const val CHANNEL_ID = "payout_reminder"
    private const val REQUEST_CODE = 1012
    private const val NOTIFICATION_ID = 48

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ui_payoutreminderalarm_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.ui_payoutreminderalarm_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    /** Schedules the next payout-day reminder, or cancels it when the switch is off. */
    fun sync(context: Context, settings: Settings) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = PayoutReminder.next(settings, System.currentTimeMillis())
        if (!settings.payoutReminderEnabled || trigger == null) {
            runCatching { alarmManager.cancel(pendingIntent(context)) }
            if (!settings.payoutReminderEnabled) dismiss(context)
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
            AppLog.record(context, "payout reminder alarm", failure)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }.onFailure { AppLog.record(context, "payout reminder fallback alarm", it) }
        }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, PayoutReminderReceiver::class.java)
            .setAction(PayoutReminderReceiver.ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Posts the reminder for the money waiting on the apps that pay out today. */
    fun show(context: Context, lines: List<Pair<Account, Long>>) {
        if (lines.isEmpty()) return
        ensureChannel(context)
        val total = lines.sumOf { it.second }
        val open = PendingIntent.getActivity(
            context,
            1014,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_REVIEW_PAYOUTS, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = lines.joinToString(" · ") { (account, cents) ->
            "${account.label} ${Money.format(cents)}"
        } + " " + context.getString(R.string.ui_payoutreminderalarm_waiting_suffix)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                context.getString(R.string.ui_payoutreminderalarm_title, Money.format(total)),
            )
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.ui_payoutreminderalarm_action), open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "payout reminder", it) }
    }

    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}

/** Fires at 9:00 on a payout day. Silent when no weekly app paying today holds pending money. */
class PayoutReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_REMIND) return
        runCatching {
            val state = BudgetStore.load(context)
            val settings = state.settings
            if (settings.payoutReminderEnabled) {
                val today = Instant.ofEpochMilli(System.currentTimeMillis())
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                val lines = PayoutReminder.today(settings, today).mapNotNull { platform ->
                    val pending = state.pendingBalance(platform)
                    if (state.payoutTiming(platform) != PayoutTiming.WEEKLY || pending <= 0L) null
                    else platform to pending
                }
                if (lines.isNotEmpty()) PayoutReminderAlarm.show(context, lines)
                AppLog.record(
                    context,
                    "payout reminder",
                    "${Dates.key(today)} · " + lines.joinToString(", ") { "${it.first.label} ${Money.format(it.second)}" },
                )
            }
            PayoutReminderAlarm.sync(context, settings)
        }.onFailure { AppLog.record(context, "payout reminder receiver", it) }
    }

    companion object {
        const val ACTION_REMIND = "com.steven.nightlybudget.PAYOUT_REMINDER"
    }
}
