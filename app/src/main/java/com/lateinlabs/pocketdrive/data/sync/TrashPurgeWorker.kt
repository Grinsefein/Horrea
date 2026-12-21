package com.lateinlabs.pocketdrive.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.lateinlabs.pocketdrive.data.repository.DriveRepository

/**
 * Daily WorkManager job that automatically removes Trash and Spam items older than 30 days
 * from local Room storage, disk cache, and the connected self-hosted server (when online).
 */
class TrashPurgeWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = executePurge(applicationContext)

    companion object {
        const val DEFAULT_RETENTION_DAYS = 30

        internal suspend fun executePurge(
            applicationContext: Context,
            retentionDays: Int? = null
        ): ListenableWorker.Result {
            return runCatching {
                val repo = DriveRepository(applicationContext)
                repo.autoPurgeExpiredTrashAndSpam(retentionDays)
                ListenableWorker.Result.success()
            }.getOrElse {
                ListenableWorker.Result.retry()
            }
        }
    }
}
