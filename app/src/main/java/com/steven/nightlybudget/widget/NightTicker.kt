package com.steven.nightlybudget.widget

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.data.NightlyMathCheck
import com.steven.nightlybudget.reminders.LiveTonight
import java.util.concurrent.TimeUnit

/**
 * A launcher redraws a widget when it feels like it, and the app goes unopened on most nights. This
 * keeps the widget and the shade following the clock while the app stays shut: a quiet hourly pass
 * that works both out again from the saved document and writes nothing.
 */
class NightWidgetWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val repository = BudgetRepository.get(applicationContext)
        repository.reconcileExpiredShift()
        val state = repository.state.value
        NightlyMathCheck.run(applicationContext, state, force = true, source = NightlyMathCheck.Source.SCHEDULED)
        if (state.settings.onboarded) {
            WidgetUpdater.request(applicationContext)
            LiveTonight.sync(applicationContext, state)
        }
        return Result.success()
    }
}

object NightTicker {
    private const val WORK_NAME = "nightly-widget-tick"

    /** Idempotent: one unique request, so every app open does not queue another ticker. */
    fun sync(context: Context) {
        runCatching {
            val request = PeriodicWorkRequestBuilder<NightWidgetWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }.onFailure { AppLog.record(context, "widget tick", it) }
    }
}
