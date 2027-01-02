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
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.BillReminder
import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.DueReminderBill
import com.steven.nightlybudget.domain.Money
import java.time.Instant
import java.time.ZoneId

/**
 * Arms the bill reminder and posts its notification. One alarm at a time: it fires at 9:00 three
 * days before the next open bill is due, names what is still owed, and remembers which payment it
 * announced so it speaks once per payment rather than every day.
 */
object BillReminderAlarm {
    private const val CHANNEL_ID = "bill_reminder"
    private const val REQUEST_CODE = 1016
    private const val NOTIFICATION_ID = 50
    private const val PREFS = "nightly_budget_bill_reminder"
    private const val KEY_LAST_HANDLED = "last_handled"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastHandled(context: Context): String? =
        prefs(context).getString(KEY_LAST_HANDLED, null)?.takeIf { it.isNotBlank() }

    fun handled(context: Context): Set<String> =
        prefs(context).getStringSet("handled", emptySet()).orEmpty().toSet() + listOfNotNull(lastHandled(context))

    fun markHandled(context: Context, bill: DueReminderBill) {
        prefs(context).edit().putStringSet("handled", (handled(context) + bill.key).toList().takeLast(512).toSet())
            .remove(KEY_LAST_HANDLED).apply()
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ui_billreminderalarm_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.ui_billreminderalarm_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    /** Schedules the next bill reminder, or cancels it when the switch is off or nothing is due. */
    fun sync(context: Context, state: AppState) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = BillReminder.nextExcluding(state, System.currentTimeMillis(), handled(context))
        if (!state.settings.billReminderEnabled || trigger == null) {
            runCatching { alarmManager.cancel(pendingIntent(context)) }
            if (!state.settings.billReminderEnabled) dismiss(context)
            return
        }
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            !NotificationManagerCompat.from(context).areNotificationsEnabled() ||
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
        ) {
            runCatching { alarmManager.cancel(pendingIntent(context)) }
            dismiss(context)
            return
        }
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
            AppLog.record(context, "bill reminder alarm", failure)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }.onFailure { AppLog.record(context, "bill reminder fallback alarm", it) }
        }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, BillReminderReceiver::class.java)
            .setAction(BillReminderReceiver.ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Posts the reminder for [bill], naming the payment and what is still owed. */
    fun show(context: Context, bill: DueReminderBill): Boolean {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            1017,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when (bill.days) {
            0L -> context.getString(R.string.ui_billreminderalarm_title_today, bill.item.name)
            1L -> context.getString(R.string.ui_billreminderalarm_title_tomorrow, bill.item.name)
            else -> context.getString(
                R.string.ui_billreminderalarm_title_days,
                bill.item.name,
                bill.days.toInt(),
            )
        }
        val body = context.getString(
            R.string.ui_billreminderalarm_body,
            Money.format(bill.amountCents),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.ui_billreminderalarm_action), open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(CHANNEL_ID)?.importance ==
            NotificationManager.IMPORTANCE_NONE
        ) return false
        return runCatching { PrivateNotifications.post(context, NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "bill reminder", it) }.getOrDefault(false)
    }

    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}

/** Fires at 9:00 three days before a bill is due (or once shortly after the switch is turned on). */
class BillReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_REMIND) return
        runCatching {
            val state = BudgetStore.load(context)
            if (state.settings.billReminderEnabled) {
                val today = Instant.ofEpochMilli(System.currentTimeMillis())
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                val bill = BillReminder.dueSoonExcluding(state, today, BillReminderAlarm.handled(context))
                if (bill != null && BillReminderAlarm.show(context, bill)) {
                    BillReminderAlarm.markHandled(context, bill)
                    AppLog.record(
                        context,
                        "bill reminder",
                        "${bill.key} · ${Money.format(bill.amountCents)} · ${DomainText.t("${bill.days} days", "${bill.days} días")}",
                    )
                }
            }
            BillReminderAlarm.sync(context, state)
        }.onFailure { AppLog.record(context, "bill reminder receiver", it) }
    }

    companion object {
        const val ACTION_REMIND = "com.steven.nightlybudget.BILL_REMINDER"
    }
}
