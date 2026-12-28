package com.steven.nightlybudget.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.steven.nightlybudget.domain.ProFeature
import java.util.concurrent.TimeUnit

/**
 * The weekly sealed copy used to wait for the next app open. This daily pass writes it when the
 * week is up, so a week without opening the app still leaves a fresh copy in the chosen folder. It
 * works both ways out from the saved document, like the widget's hourly tick, and writes only when
 * the folder and passphrase are set and the copy is due.
 */
class BackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val context = applicationContext
        if (!BackupFolder.isSetUp(context)) return Result.success()
        if (!BackupFolder.isDue(context)) return Result.success()
        val state = BudgetStore.load(context)
        // The weekly sealed copy is a Pro option. A lapsed or free budget stops writing new copies
        // but keeps every copy already in the folder readable.
        if (!state.settings.entitlements.grants(ProFeature.ENCRYPTED_SYNC)) return Result.success()
        return runCatching {
            if (BackupFolder.write(context, state)) Result.success()
            else Result.retry()
        }.onFailure { AppLog.record(context, "weekly backup", it) }.getOrDefault(Result.retry())
    }
}

object BackupScheduler {
    private const val WORK_NAME = "nightly-backup-weekly"

    /**
     * Idempotent: one unique daily check. It is enqueued when a folder and passphrase are set and
     * cancelled when either is removed. Wrapped in runCatching so a unit test or a phone without
     * WorkManager never fails because of a schedule change.
     */
    fun sync(context: Context) {
        runCatching {
            val app = context.applicationContext
            val workManager = WorkManager.getInstance(app)
            val allowed = BackupFolder.isSetUp(app) && runCatching {
                BudgetStore.load(app).settings.entitlements.grants(ProFeature.ENCRYPTED_SYNC)
            }.getOrDefault(false)
            if (!allowed) {
                workManager.cancelUniqueWork(WORK_NAME)
                return@runCatching
            }
            val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }.onFailure { AppLog.record(context, "backup schedule", it) }
    }
}
