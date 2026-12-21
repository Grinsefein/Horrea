package com.lateinlabs.pocketdrive.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object DriveSyncScheduler {
    private const val UNIQUE_SYNC_WORK = "pocketdrive_sync_work"
    private const val UNIQUE_AUTO_BACKUP_WORK = "pocketdrive_auto_backup_work"
    const val UNIQUE_OFFLINE_CACHE_WORK = "pocketdrive_offline_cache_work"
    const val UNIQUE_OFFLINE_CACHE_PERIODIC_WORK = "pocketdrive_offline_cache_periodic_work"
    const val UNIQUE_TRASH_PURGE_WORK = "pocketdrive_trash_purge_work"
    const val UNIQUE_TRASH_PURGE_PERIODIC_WORK = "pocketdrive_trash_purge_periodic_work"

    private fun ensureInitialized(appCtx: Context) {
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(appCtx, Configuration.Builder().build())
        }
    }

    private fun buildConstraints(requireNetwork: Boolean, wifiOnly: Boolean): Constraints {
        return Constraints.Builder()
            .apply {
                if (requireNetwork) {
                    setRequiredNetworkType(
                        if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
                    )
                }
            }
            .build()
    }

    fun enqueueSync(
        context: Context,
        requireNetwork: Boolean = true,
        wifiOnly: Boolean = false
    ): androidx.work.Operation? {
        val appCtx = context.applicationContext
        return runCatching {
            ensureInitialized(appCtx)
            val request = OneTimeWorkRequestBuilder<DriveSyncWorker>()
                .setConstraints(buildConstraints(requireNetwork = requireNetwork, wifiOnly = wifiOnly))
                .build()

            WorkManager.getInstance(appCtx)
                .enqueueUniqueWork(
                    UNIQUE_SYNC_WORK,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    request
                )
        }.getOrNull()
    }

    fun enqueueOfflineCacheRefresh(
        context: Context,
        wifiOnly: Boolean = false
    ): androidx.work.Operation? {
        val appCtx = context.applicationContext
        return runCatching {
            ensureInitialized(appCtx)
            val request = OneTimeWorkRequestBuilder<OfflineCacheWorker>()
                .setConstraints(buildConstraints(requireNetwork = true, wifiOnly = wifiOnly))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(appCtx)
                .enqueueUniqueWork(
                    UNIQUE_OFFLINE_CACHE_WORK,
                    ExistingWorkPolicy.KEEP,
                    request
                )
        }.getOrNull()
    }

    fun schedulePeriodicOfflineCache(
        context: Context,
        enabled: Boolean,
        wifiOnly: Boolean
    ): androidx.work.Operation? {
        val appCtx = context.applicationContext
        return runCatching {
            ensureInitialized(appCtx)
            val wm = WorkManager.getInstance(appCtx)
            if (!enabled) {
                wm.cancelUniqueWork(UNIQUE_OFFLINE_CACHE_PERIODIC_WORK)
            } else {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
                val request = PeriodicWorkRequestBuilder<OfflineCacheWorker>(6, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_OFFLINE_CACHE_PERIODIC_WORK,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
            }
        }.getOrNull()
    }

    fun cancelOfflineCacheWork(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            ensureInitialized(appCtx)
            val wm = WorkManager.getInstance(appCtx)
            wm.cancelUniqueWork(UNIQUE_OFFLINE_CACHE_WORK)
            wm.cancelUniqueWork(UNIQUE_OFFLINE_CACHE_PERIODIC_WORK)
        }
    }

    fun enqueueTrashPurgeNow(context: Context): androidx.work.Operation? {
        val appCtx = context.applicationContext
        return runCatching {
            ensureInitialized(appCtx)
            val request = OneTimeWorkRequestBuilder<TrashPurgeWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(appCtx)
                .enqueueUniqueWork(
                    UNIQUE_TRASH_PURGE_WORK,
                    ExistingWorkPolicy.KEEP,
                    request
                )
        }.getOrNull()
    }

    fun schedulePeriodicTrashPurge(
        context: Context,
        enabled: Boolean
    ): androidx.work.Operation? {
        val appCtx = context.applicationContext
        return runCatching {
            ensureInitialized(appCtx)
            val wm = WorkManager.getInstance(appCtx)
            if (!enabled) {
                wm.cancelUniqueWork(UNIQUE_TRASH_PURGE_PERIODIC_WORK)
            } else {
                val constraints = Constraints.Builder()
                    .setRequiresBatteryNotLow(true)
                    .build()
                val request = PeriodicWorkRequestBuilder<TrashPurgeWorker>(24, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_TRASH_PURGE_PERIODIC_WORK,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
            }
        }.getOrNull()
    }

    fun scheduleAutomaticBackup(
        context: Context,
        enabled: Boolean,
        wifiOnly: Boolean
    ): androidx.work.Operation? {
        val appCtx = context.applicationContext
        return runCatching {
            ensureInitialized(appCtx)
            val wm = WorkManager.getInstance(appCtx)
            if (!enabled) {
                wm.cancelUniqueWork(UNIQUE_AUTO_BACKUP_WORK)
            } else {
                val request = PeriodicWorkRequestBuilder<DriveSyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(buildConstraints(requireNetwork = true, wifiOnly = wifiOnly))
                    .build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_AUTO_BACKUP_WORK,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
            }
        }.getOrNull()
    }
}
