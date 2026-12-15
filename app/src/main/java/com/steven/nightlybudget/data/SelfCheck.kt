package com.steven.nightlybudget.data

import android.app.AlarmManager
import android.app.Notification
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.steven.nightlybudget.BuildConfig
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.reminders.LiveTonight
import com.steven.nightlybudget.reminders.Reminders
import com.steven.nightlybudget.reminders.ShiftEndAlarm
import com.steven.nightlybudget.reminders.TargetBoundaryAlarm
import com.steven.nightlybudget.reminders.TonightTileService
import com.steven.nightlybudget.widget.BudgetWidgetReceiver
import com.steven.nightlybudget.widget.WidgetUpdater

/**
 * The handful of things that silently break on a real phone: a notification permission never
 * granted, an exact alarm the system refuses, a battery optimiser that kills the ticker, or a
 * widget the launcher was never told to draw. None of them throw; they just leave the app quiet.
 *
 * Each check therefore says what it found and, where Android allows it, offers the one settings page
 * that fixes it — so a driver can repair the app from the app instead of guessing.
 */
data class SelfCheckItem(
    val name: String,
    val state: State,
    val detail: String,
    /** The settings page that fixes this, when there is one the app may open. */
    val fix: Intent? = null,
) {
    enum class State { OK, ATTENTION, INFO }
}

object SelfCheck {
    fun run(context: Context, state: AppState): List<SelfCheckItem> = buildList {
        add(notifications(context))
        add(exactAlarms(context))
        add(battery(context))
        add(widget(context))
        add(shade(context))
        add(liveUpdate(context))
        add(saveFile(context))
        add(restorePoints(context))
        add(release())
    }

    /**
     * Does every repair the app is allowed to do on its own: re-post the shade, redraw the widget,
     * re-schedule the alarms, refresh the tile, and keep a restore point of the state as it was
     * repaired. Permissions still have to be granted by the driver, so this reports what is left.
     */
    fun repair(context: Context, state: AppState): String {
        val before = run(context, state).count { it.state == SelfCheckItem.State.ATTENTION }
        runCatching {
            WidgetUpdater.request(context)
            LiveTonight.sync(context, state)
            Reminders.sync(context, state.settings.remindersEnabled, state.settings.startMinuteOfDay)
            Reminders.syncPace(context, state.settings.paceAlertEnabled, state.settings.paceAlertHour)
            Reminders.syncRollover(context, state.settings.remindersEnabled, state.settings.cutoffMinuteOfDay)
            ShiftEndAlarm.sync(context, state)
            TargetBoundaryAlarm.sync(context, state)
            TonightTileService.refresh(context)
            BudgetStore.snapshot(context, state, "health-repair")
        }.onFailure { AppLog.record(context, "health repair", it) }
        val after = run(context, state).count { it.state == SelfCheckItem.State.ATTENTION }
        AppLog.record(context, "health", "repair · before=$before after=$after")
        return if (after == 0) {
            "Everything the app can fix is fixed. Nothing is waiting on you."
        } else {
            "Re-posted the shade, redrew the widget and re-armed the alarms. " +
                "$after still ${if (after == 1) "needs" else "need"} you — the Fix buttons open the right page."
        }
    }

    /** The same findings as text, so a broken morning can be pasted instead of photographed. */
    fun report(context: Context, state: AppState): String = buildString {
        appendLine("Gig Budget ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}")
        appendLine("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
        run(context, state).forEach { item ->
            appendLine("${item.state.name.padEnd(9)} ${item.name}: ${item.detail}")
        }
    }.trim()

    private fun notifications(context: Context): SelfCheckItem {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return SelfCheckItem(
            name = "Notifications",
            state = if (enabled) SelfCheckItem.State.OK else SelfCheckItem.State.ATTENTION,
            detail = if (enabled) {
                "Allowed. The evening reminder and the ongoing number can post."
            } else {
                "Blocked for this app, so nothing can post. Allow them in the app's notification settings."
            },
            fix = if (enabled) null else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }

    private fun exactAlarms(context: Context): SelfCheckItem {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return SelfCheckItem(
                name = "Exact alarms",
                state = SelfCheckItem.State.OK,
                detail = "Not restricted on this version of Android.",
            )
        }
        val manager = context.getSystemService(AlarmManager::class.java)
        val allowed = manager?.canScheduleExactAlarms() == true
        return SelfCheckItem(
            name = "Exact alarms",
            state = if (allowed) SelfCheckItem.State.OK else SelfCheckItem.State.ATTENTION,
            detail = if (allowed) {
                "Allowed. The evening reminder and the roll-over land on the minute."
            } else {
                "Not allowed, so reminders arrive whenever the system feels like it. Allow alarms and reminders."
            },
            fix = if (allowed) null else Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData(Uri.parse("package:${context.packageName}")),
        )
    }

    private fun battery(context: Context): SelfCheckItem {
        val power = context.getSystemService(PowerManager::class.java)
        val exempt = power?.isIgnoringBatteryOptimizations(context.packageName) == true
        return SelfCheckItem(
            name = "Battery optimisation",
            state = if (exempt) SelfCheckItem.State.OK else SelfCheckItem.State.INFO,
            detail = if (exempt) {
                "Exempt. The widget and shade can keep following the clock with the app closed."
            } else {
                "Optimised. That is fine while the app is open; the widget may lag overnight. Exempt it if the number goes stale."
            },
            fix = if (exempt) null else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    }

    private fun widget(context: Context): SelfCheckItem {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager?.getAppWidgetIds(
            ComponentName(context, BudgetWidgetReceiver::class.java),
        ) ?: IntArray(0)
        return SelfCheckItem(
            name = "Home screen widget",
            state = if (ids.isEmpty()) SelfCheckItem.State.INFO else SelfCheckItem.State.OK,
            detail = when {
                ids.isEmpty() -> "Not placed. Add it from the launcher's widget picker if you want the number on the home screen."
                ids.size == 1 -> "One placed, and the app redraws it on every change."
                else -> "${ids.size} placed, and the app redraws them on every change."
            },
        )
    }

    private fun shade(context: Context): SelfCheckItem {
        val label = ShadeStamp.label(context)
        return SelfCheckItem(
            name = "Ongoing notification",
            state = if (label == null) SelfCheckItem.State.INFO else SelfCheckItem.State.OK,
            detail = label?.let { "Last posted $it." }
                ?: "Not posted yet. It appears once the app has been opened with the notification switched on.",
        )
    }

    /**
     * Whether the card can be a live update: Android 16 promotes an ongoing notification to the top
     * of the shade, the lock screen and the status chip, and the driver can switch that off for this
     * app in its own notification settings. A missing promotion is not a fault, so it is said
     * plainly rather than counted as one.
     */
    private fun liveUpdate(context: Context): SelfCheckItem {
        if (Build.VERSION.SDK_INT < 36) {
            return SelfCheckItem(
                name = "Live update",
                state = SelfCheckItem.State.INFO,
                detail = "This version of Android has no live updates. The card still posts as an ongoing notification.",
            )
        }
        val compat = NotificationManagerCompat.from(context)
        val allowed = compat.canPostPromotedNotifications()
        val posted = runCatching {
            compat.activeNotifications
                .firstOrNull { it.id == LiveTonight.NOTIFICATION_ID }
                ?.notification
        }.getOrNull()
        val promoted = posted != null && posted.flags and Notification.FLAG_PROMOTED_ONGOING != 0
        // The app's own card, judged by Android's own rule. If the request, the style or the title
        // ever went missing, the system would ignore the promotion without an error and the card
        // would quietly go back to being an ordinary one — this is the line that would say so.
        val promotable = if (Build.VERSION.SDK_INT >= 36 && posted != null) {
            runCatching { posted.hasPromotableCharacteristics() }.getOrDefault(true)
        } else {
            posted != null
        }
        return SelfCheckItem(
            name = "Live update",
            state = when {
                !allowed -> SelfCheckItem.State.ATTENTION
                promoted -> SelfCheckItem.State.OK
                posted != null && !promotable -> SelfCheckItem.State.ATTENTION
                else -> SelfCheckItem.State.INFO
            },
            detail = when {
                !allowed ->
                    "Turned off for this app, so the card stays a plain ongoing notification. Allow live updates in its notification settings."
                promoted ->
                    "Promoted: at the top of the shade, on the lock screen and in the status chip."
                posted != null && !promotable ->
                    "The card is posted but Android will not promote it: it needs a title, an allowed style and the promotion request. This is a fault in the app, not a setting."
                posted == null ->
                    "Allowed, but the card is not posted right now. Switch the live notification on in Settings."
                else ->
                    "Allowed. The system promotes the card while it is posted and nothing else outranks it."
            },
            fix = if (allowed) null else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }

    private fun saveFile(context: Context): SelfCheckItem {
        val bytes = BudgetStore.documentBytes(context)
        return SelfCheckItem(
            name = "Budget file",
            state = if (bytes < 0) SelfCheckItem.State.ATTENTION else SelfCheckItem.State.OK,
            detail = if (bytes < 0) {
                "No file yet: nothing has been saved on this phone."
            } else {
                "$bytes bytes in this app's private storage. Android backup is off."
            },
        )
    }

    private fun restorePoints(context: Context): SelfCheckItem {
        val count = BudgetStore.snapshots(context).size
        return SelfCheckItem(
            name = "Restore points",
            state = if (count == 0) SelfCheckItem.State.INFO else SelfCheckItem.State.OK,
            detail = if (count == 0) {
                "None yet. One is written every time the app opens."
            } else {
                "$count kept, newest first, each read back before it was kept."
            },
        )
    }

    private fun release(): SelfCheckItem = SelfCheckItem(
        name = "Build",
        state = SelfCheckItem.State.INFO,
        detail = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
            if (BuildConfig.DEBUG) "debug build" else "signed release build",
    )
}
