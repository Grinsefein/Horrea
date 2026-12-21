package com.lateinlabs.pocketdrive.data.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.notifications.DriveNotificationHelper
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runFolderBackup(applicationContext).fold(
            onSuccess = { Result.success() },
            onFailure = { if (runAttemptCount < 2) Result.retry() else Result.failure() }
        )
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "pocketdrive_folder_auto_backup"
        private const val IMMEDIATE_WORK_NAME = "pocketdrive_folder_auto_backup_now"
        private const val BACKUP_FOLDER_NAME = "Device Backup"

        fun schedulePeriodic(context: Context, policy: SyncNetworkPolicy) {
            val networkType = if (policy == SyncNetworkPolicy.WIFI_ONLY) {
                NetworkType.UNMETERED
            } else {
                NetworkType.CONNECTED
            }
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        }

        fun enqueueNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<AutoBackupWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        /**
         * Scans the persisted SAF backup folder URI, skips unchanged files already recorded in
         * the backup manifest, imports new/modified files into the "Device Backup" folder,
         * and updates the manifest + timestamp.
         */
        suspend fun runFolderBackup(context: Context): kotlin.Result<Int> = withContext(Dispatchers.IO) {
            runCatching {
                val repo = DriveRepository(context)
                val config = repo.prefs.getConfig()
                if (config.readOnlyMode || config.backupFolderUri.isBlank()) {
                    return@runCatching 0
                }
                val treeUri = Uri.parse(config.backupFolderUri)
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )

                val manifest = repo.prefs.getBackupManifest().toMutableMap()
                val dao = AppDatabase.getInstance(context).driveDao()
                val existingBackupFolder = dao.getAllFilesSnapshot().firstOrNull {
                    it.isFolder && !it.isTrashed && !it.isSpam && it.parentId == null && it.name == BACKUP_FOLDER_NAME
                }
                var backupFolderId = existingBackupFolder?.id
                var backedUpCount = 0

                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val childId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "file" else "file"
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        val lastMod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                        val fingerprint = "$size:$lastMod:$name"

                        if (manifest[childId] == fingerprint) continue

                        if (backupFolderId == null) {
                            backupFolderId = repo.createFolder(BACKUP_FOLDER_NAME, null).id
                        }
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        runCatching {
                            repo.importFromUri(childUri, backupFolderId).getOrThrow()
                            manifest[childId] = fingerprint
                            backedUpCount++
                        }
                    }
                }

                repo.prefs.saveBackupManifestAndTimestamp(manifest, System.currentTimeMillis())

                if (backedUpCount > 0 && config.notifySyncAndBackup) {
                    DriveNotificationHelper.notifySyncCompleted(
                        context = context,
                        config = config,
                        summary = "Backed up $backedUpCount new file${if (backedUpCount == 1) "" else "s"} from ${config.backupFolderLabel.ifBlank { "selected folder" }}."
                    )
                }
                backedUpCount
            }
        }
    }
}
