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
import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Tax
import com.steven.nightlybudget.domain.TaxReading
import com.steven.nightlybudget.domain.TaxReminder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Arms the tax-deadline reminder and posts its notification. One alarm at a time: it fires at 9:00
 * seven days before the next estimated tax deadline, and remembers which deadline it announced so
 * it speaks once per deadline rather than every day.
 */
object TaxReminderAlarm {
    private const val CHANNEL_ID = "tax_reminder"
    private const val REQUEST_CODE = 1013
    private const val NOTIFICATION_ID = 49
    private const val PREFS = "nightly_budget_tax_reminder"
    private const val KEY_LAST_DUE = "last_due"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastHandled(context: Context): String? =
        prefs(context).getString(KEY_LAST_DUE, null)?.takeIf { it.isNotBlank() }

    fun markHandled(context: Context, due: LocalDate) {
        prefs(context).edit().putString(KEY_LAST_DUE, Dates.key(due)).apply()
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ui_taxreminderalarm_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.ui_taxreminderalarm_channel_description)
        }
        manager.createNotificationChannel(channel)
    }

    /** Schedules the next tax reminder, or cancels it when the switch is off or no rate is set. */
    fun sync(context: Context, settings: Settings) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val trigger = TaxReminder.next(
            settings,
            System.currentTimeMillis(),
            lastHandled(context),
        )
        if (!settings.taxReminderEnabled || settings.taxPercent <= 0 || trigger == null) {
            runCatching { alarmManager.cancel(pendingIntent(context)) }
            if (!settings.taxReminderEnabled) dismiss(context)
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
            AppLog.record(context, "tax reminder alarm", failure)
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }.onFailure { AppLog.record(context, "tax reminder fallback alarm", it) }
        }
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, TaxReminderReceiver::class.java)
            .setAction(TaxReminderReceiver.ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Posts the reminder for [due] using the saved tax rate and set-aside. */
    fun show(context: Context, due: LocalDate, reading: TaxReading) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            1015,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val whenLabel = due.format(DomainText.formatter("EEE, MMM d"))
        val body = if (reading.setAsideCents > 0L) {
            context.getString(
                R.string.ui_taxreminderalarm_body_set_aside,
                Money.format(reading.setAsideCents),
                reading.percent,
            )
        } else {
            context.getString(R.string.ui_taxreminderalarm_body_deadline, whenLabel)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.ui_taxreminderalarm_title, whenLabel))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.ui_taxreminderalarm_action_open_plan), open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
            .onFailure { AppLog.record(context, "tax reminder", it) }
    }

    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}

/** Fires seven days before an estimated tax deadline (or shortly after the switch is turned on). */
class TaxReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_REMIND) return
        runCatching {
            val state = BudgetStore.load(context)
            val settings = state.settings
            if (settings.taxReminderEnabled && settings.taxPercent > 0) {
                val today = Instant.ofEpochMilli(System.currentTimeMillis())
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                val due = TaxReminder.dueSoon(state, today)
                if (due != null && TaxReminderAlarm.lastHandled(context) != Dates.key(due)) {
                    TaxReminderAlarm.show(context, due, Tax.reading(state, today))
                    TaxReminderAlarm.markHandled(context, due)
                }
            }
            TaxReminderAlarm.sync(context, settings)
        }.onFailure { AppLog.record(context, "tax reminder receiver", it) }
    }

    companion object {
        const val ACTION_REMIND = "com.steven.nightlybudget.TAX_REMINDER"
    }
}
