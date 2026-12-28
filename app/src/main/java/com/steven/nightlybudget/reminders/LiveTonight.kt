package com.steven.nightlybudget.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.steven.nightlybudget.MainActivity
import com.steven.nightlybudget.QuickEntryActivity
import com.steven.nightlybudget.R
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.data.ShadeStamp
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.EarningsSources
import com.steven.nightlybudget.domain.ShiftClock
import com.steven.nightlybudget.domain.Tonight
import com.steven.nightlybudget.ui.theme.shadeColors

/**
 * The number that matters, kept in the shade where it is always one glance away. A home-screen
 * widget depends on the launcher asking for a redraw; an ongoing notification does not, and the
 * phone is mounted and visible while driving.
 */
object LiveTonight {
    private const val CHANNEL_ID = "tonight_live"
    const val NOTIFICATION_ID = 44

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.ui_livetonight_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.ui_livetonight_channel_description)
                setShowBadge(false)
            },
        )
    }

    fun sync(context: Context, state: AppState) {
        if (!state.settings.liveNotificationEnabled || !state.settings.onboarded) {
            cancel(context)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            cancel(context)
            return
        }
        ensureChannel(context)
        // Every figure comes from the balances, so money already spent cannot reappear here.
        val nowMillis = System.currentTimeMillis()
        val actualNow = java.time.Instant.ofEpochMilli(nowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val number = Tonight.display(
            state,
            Dates.nightDateAt(state.settings, nowMillis),
            onBreak = state.activeBreakStartedAt != null,
            now = nowMillis,
        )
        // Source proportions come from this night's saved shift entries, never current balances.
        val earningsSources = EarningsSources.forNight(state.shifts, Dates.key(number.date))
        // One number, worked out once: the three lines and the chip figure all quote it.
        val shade = ShadeText.of(number)
        // The stamp is this post's own time, not the last one's: it is written before the builder
        // reads it so the notification cannot describe the figure that was on screen before.
        val postedAt = System.currentTimeMillis()
        ShadeStamp.mark(context, postedAt)
        val stamp = context.getString(R.string.ui_livetonight_stamp, ShadeStamp.format(postedAt))

        val open = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // Android 14 changed what FLAG_ONGOING_EVENT means: an ongoing card that is not a
        // foreground-service notification can be swiped away, and "Clear all" still leaves it. The
        // delete intent is the only notice the app gets, so a dismissal rebuilds the card from the
        // saved document instead of leaving the driver without the number until the next restart.
        val repost = PendingIntent.getBroadcast(
            context,
            6,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_SHADE_DISMISSED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // The fixed app palette keeps the shade's icon and progress bar aligned with the hero.
        val colours = shadeColors(context)
        // The two quick fares follow the apps this driver keeps switched on, most recently used
        // first, so a card never offers Uber to someone who only drives for DoorDash, and an added
        // app the driver logs every night gets a button of its own. The Tip action opens on the
        // first app too; the pad itself can switch to any other app that is on.
        val recentPlatforms = state.platformsByRecentUse()
        val quickPlatforms = recentPlatforms.take(2)
        val tipPlatform = recentPlatforms.firstOrNull()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            // The mask icon, not the coloured launcher drawing: a small icon loses its colours, so
            // the launcher foreground read as a pale blob beside the figure.
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(shade.title)
            .setContentText(shade.body)
            .setContentIntent(open)
            .setColor(colours.accent)
            // The figures are computed when this posts, and an inexact alarm can post them late. A
            // stamp says how old the number is instead of letting a stale one look wrong.
            // A promoted card is narrow and prints its subtext as another line under the body, so
            // "Uber … · Lyft … · as of 6:20 PM" wrapped and the time fell onto a line of its own.
            // The split stays; on a live update the post time is the card's own timestamp instead.
            .setSubText(
                if (Build.VERSION.SDK_INT >= 36) shade.subtext else "${shade.subtext} · $stamp",
            )
            .setWhen(postedAt)
            .setShowWhen(true)
            .apply {
                quickPlatforms.forEachIndexed { index, account ->
                    addAction(
                        quickEntry(context, account, QuickEntryActivity.MODE_FARE, 4 + index),
                    )
                }
                if (tipPlatform != null) {
                    addAction(
                        quickEntry(
                            context,
                            tipPlatform,
                            QuickEntryActivity.MODE_TIP,
                            requestCode = 7,
                            label = context.getString(R.string.ui_livetonight_action_tip),
                        ),
                    )
                }
            }
            .setOngoing(true)
            // A glance in the cradle is the whole point, so the card is readable on the lock screen
            // unless the driver has told Android otherwise. Category progress is what ranks a
            // progress card as an ongoing task of its own rather than a passing alert.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setDeleteIntent(repost)
            // A card put back after a swipe is the same figure, not news: no sound, no re-alert.
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        // Android 16 (API 36) can promote an ongoing notification into a live update: the headline
        // sits on the lock screen and in the status chip while the night runs. The ask is a plain
        // extra in the compat library, so it is written on every version and only the phones that
        // understand it act on it. The manifest's POST_PROMOTED_NOTIFICATIONS is the other half of
        // the requirement — without it this request was silently ignored, which is why the card had
        // never once been promoted.
        builder.setRequestPromotedOngoing(true)
        // The chip prints its whole text only under seven characters, so it carries the figure
        // alone; the sentence stays in the card.
        builder.setShortCriticalText(number.chipLabel)
        // The picture: the app's ink dial, filled to the covered share of the night. It is drawn
        // with the widget's own ring, so it cannot disagree with the bar underneath and it is not a
        // repeat of the headline — the old large icon printed the same figure twice, in a box too
        // small to hold it. A failure here must never cost the card, so it is caught and logged.
        runCatching { builder.setLargeIcon(LiveCard.icon(number.coveredPercent, colours = colours)) }
            .onFailure { AppLog.record(context, "live icon", it) }

        // How much of the night is already covered. Android 16 draws it as the live update's own
        // bar, split where the money is; older versions keep the plain bar. The clock's position is
        // not marked on it: that bar measures money, and a second scale on it read as a glitch.
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching {
                builder.setStyle(LiveCard.style(number, colours, earningsSources))
            }.onFailure { AppLog.record(context, "live card", it) }
        } else {
            // A phone that cannot draw the segmented bar still gets the whole line: with no style
            // the body was cut at the card's width and the rest was never shown.
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(shade.body))
            number.coveredPercent?.let { percent -> builder.setProgress(100, percent, false) }
        }

        val notification = builder.build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }.onFailure { AppLog.record(context, "live notification", it) }
    }

    /**
     * A "log this" button: what the card cannot do itself.
     *
     * The amount used to be typed into the shade through a RemoteInput, and android's promoted-
     * ongoing template silently skips any action that carries one — which is why the live update
     * showed Tip alone. A plain action is kept by every template, so the button opens
     * [QuickEntryActivity]: a transparent, dialog-sized window over the map that takes the amount
     * and closes, rather than the app. The driver never leaves the screen they were on.
     */
    private fun quickEntry(
        context: Context,
        platform: Account,
        mode: String,
        requestCode: Int,
        label: String = platform.label,
    ): NotificationCompat.Action {
        val pending = PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, QuickEntryActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(QuickEntryActivity.EXTRA_MODE, mode)
                putExtra(QuickEntryActivity.EXTRA_PLATFORM, platform.name)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(0, label, pending).build()
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }
}
