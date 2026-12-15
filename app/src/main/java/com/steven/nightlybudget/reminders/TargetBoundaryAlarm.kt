package com.steven.nightlybudget.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.ShiftSchedule
import com.steven.nightlybudget.widget.WidgetUpdater
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Refreshes the active budget date and deadline-sensitive targets even when reminders are disabled. */
object TargetBoundaryAlarm {
    private const val REQUEST_CODE = 1010

    /** The next local cutoff, due time or date-only deadline transition. */
    fun nextBoundaryAtMillis(
        state: AppState,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val candidates = mutableListOf<Long>()

        val cutoff = ShiftSchedule.localDateTimeAtMillis(
            now.toLocalDate(),
            state.settings.cutoffTime,
            zone,
        ).let { if (it <= nowMillis) {
            ShiftSchedule.localDateTimeAtMillis(now.toLocalDate().plusDays(1), state.settings.cutoffTime, zone)
        } else it }
        candidates += cutoff

        state.items.filterNot { it.closed || it.paused }.forEach { item ->
            val due = item.due ?: return@forEach
            val dates = listOf(due, due.plusDays(item.graceDays.coerceAtLeast(0).toLong())).distinct()
            dates.forEach { date ->
                val time = item.dueClock ?: LocalTime.MAX
                val trigger = ShiftSchedule.localDateTimeAtMillis(date, time, zone) + 1L
                if (trigger > nowMillis) candidates += trigger
            }
        }

        return candidates.minOrNull() ?: nowMillis + 30_000L
    }

    fun sync(context: Context, state: AppState, nowMillis: Long = System.currentTimeMillis()) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context)
        val next = nextBoundaryAtMillis(state, nowMillis)
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            }
        }.onFailure { failure ->
            AppLog.record(context, "target boundary alarm", failure)
            runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending) }
                .onFailure { AppLog.record(context, "target boundary fallback alarm", it) }
        }
    }

    private fun pendingIntent(context: Context) = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, TargetBoundaryReceiver::class.java)
            .setAction(TargetBoundaryReceiver.ACTION_REFRESH)
            .setData(android.net.Uri.parse("gigbudget://target-boundary")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    class TargetBoundaryReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != ACTION_REFRESH) return
            val result = goAsync()
            Thread {
                try {
                    val repository = BudgetRepository.get(context)
                    repository.reconcileExpiredShift()
                    val state = repository.state.value
                    TargetBoundaryAlarm.sync(context, state)
                    if (state.settings.onboarded) {
                        WidgetUpdater.request(context)
                        TonightTileService.refresh(context)
                        LiveTonight.sync(context, state)
                    }
                } catch (failure: Throwable) {
                    AppLog.record(context, "target boundary refresh", failure)
                } finally {
                    result.finish()
                }
            }.start()
        }

        companion object {
            const val ACTION_REFRESH = "com.steven.nightlybudget.TARGET_BOUNDARY_REFRESH"
        }
    }
}
