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
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.DomainText
import java.time.Instant
import java.time.ZoneId

/** Exact local alarm for the selected shift end, with an inexact fallback and startup recovery. */
object ShiftEndAlarm {
    private const val REQUEST_CODE = 1007

    fun sync(context: Context, state: AppState) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        val started = state.activeShiftStartedAt
        val deadline = state.activeShiftEndAtMillis
        val session = state.activeShiftSessionId
        if (started == null || deadline <= 0L || session.isNullOrBlank()) {
            manager.cancel(pending)
            return
        }
        val scheduled = pendingIntent(context, session, deadline)
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, scheduled)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, scheduled)
            }
        }.onFailure { failure ->
            AppLog.record(context, "shift end alarm", failure)
            runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, scheduled) }
                .onFailure { AppLog.record(context, "shift end fallback alarm", it) }
        }
    }

    private fun pendingIntent(
        context: Context,
        sessionId: String? = null,
        deadline: Long = 0L,
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, ShiftEndReceiver::class.java)
            .setAction(ShiftEndReceiver.ACTION_END)
            .setData(android.net.Uri.parse("gigbudget://shift-end"))
            .putExtra(ShiftEndReceiver.EXTRA_SESSION_ID, sessionId)
            .putExtra(ShiftEndReceiver.EXTRA_DEADLINE, deadline),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun showEndedNotification(context: Context, deadline: Long) {
        val channelId = "shift_end"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    context.getString(R.string.ui_shiftendalarm_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.ui_shiftendalarm_channel_description)
                },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            1008,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val time = DomainText.formatter("h:mm a")
            .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(deadline))
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.ui_shiftendalarm_title, time))
            .setContentText(context.getString(R.string.ui_shiftendalarm_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(context).notify(1008, notification) }
            .onFailure { AppLog.record(context, "shift end notification", it) }
    }

    class ShiftEndReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != ACTION_END) return
            val expectedSession = intent.getStringExtra(EXTRA_SESSION_ID)
            val expectedDeadline = intent.getLongExtra(EXTRA_DEADLINE, 0L)
            val result = goAsync()
            Thread {
                try {
                    val repository = BudgetRepository.get(context)
                    val state = repository.state.value
                    if (state.activeShiftSessionId != expectedSession ||
                        state.activeShiftEndAtMillis != expectedDeadline || expectedDeadline <= 0L
                    ) return@Thread
                    if (System.currentTimeMillis() < expectedDeadline) {
                        sync(context, state)
                        return@Thread
                    }
                    repository.stopShift(expectedSession, expectedDeadline)
                    val ended = repository.state.value
                    if (ended.pendingShiftCloseOut) showEndedNotification(context, expectedDeadline)
                } catch (failure: Throwable) {
                    AppLog.record(context, "shift end receiver", failure)
                } finally {
                    result.finish()
                }
            }.start()
        }

        companion object {
            const val ACTION_END = "com.steven.nightlybudget.SHIFT_END"
            const val EXTRA_SESSION_ID = "shift_session_id"
            const val EXTRA_DEADLINE = "shift_end_deadline"
        }
    }
}
