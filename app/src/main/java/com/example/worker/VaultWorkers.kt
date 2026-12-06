package com.example.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.remote.VaultRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Periodic encrypted backup worker.
 * Android WorkManager batches background work for battery optimization, so exact clock execution is not guaranteed.
 */
class VaultBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val user = Firebase.auth.currentUser ?: return Result.success()
        val repo = VaultRepository(applicationContext)
        val profile = repo.observeUserProfile(user.uid).first()
        if (profile != null && !profile.autoBackupEnabled) {
            return Result.success()
        }
        val backupResult = repo.createEncryptedBackup(notes = "Scheduled periodic encrypted backup")
        return if (backupResult.isSuccess) Result.success() else Result.retry()
    }
}

/**
 * Periodic daily financial email report worker invoking the Cloud Function when enabled.
 */
class DailyReportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val user = Firebase.auth.currentUser ?: return Result.success()
        val repo = VaultRepository(applicationContext)
        val profile = repo.observeUserProfile(user.uid).first() ?: return Result.success()
        if (!profile.dailyReportEnabled) return Result.success()
        val recipient = profile.reportEmail?.takeIf { it.isNotBlank() } ?: user.email ?: return Result.success()
        val res = repo.triggerDailyReportEmail(recipient)
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}

object VaultWorkScheduler {
    private const val BACKUP_WORK_NAME = "neon_vault_periodic_backup"
    private const val REPORT_WORK_NAME = "neon_vault_daily_report"

    fun schedulePeriodicBackup(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(BACKUP_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<VaultBackupWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            BACKUP_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleDailyReport(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(REPORT_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<DailyReportWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            REPORT_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun enqueueImmediateBackup(context: Context) {
        val request = OneTimeWorkRequestBuilder<VaultBackupWorker>().build()
        WorkManager.getInstance(context).enqueue(request)
    }
}
