package com.steven.nightlybudget.reminders

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.BudgetStore

/** Hide financial details and direct actions outside the authenticated app when locking is on. */
object PrivateNotifications {
    fun post(context: Context, id: Int, notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        val locked = runCatching { BudgetStore.load(context).settings.securityLockEnabled }.getOrDefault(true)
        val visible = if (!locked) notification else {
            val channel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                notification.channelId ?: "nightly_target"
            } else "nightly_target"
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.gigbudget_private_notification))
                .setContentIntent(open)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setOngoing(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
                .setAutoCancel(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
                .build()
        }
        return try {
            manager.notify(id, visible)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
