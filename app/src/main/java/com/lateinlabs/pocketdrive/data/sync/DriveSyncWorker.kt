package com.lateinlabs.pocketdrive.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.ServerPreferences
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.data.local.SyncOpType
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.notifications.DriveNotificationHelper
import com.lateinlabs.pocketdrive.data.remote.CopyFileRequest
import com.lateinlabs.pocketdrive.data.remote.CreateFolderRequest
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import com.lateinlabs.pocketdrive.data.remote.DriveApiService
import com.lateinlabs.pocketdrive.data.remote.FileDto
import com.lateinlabs.pocketdrive.data.remote.PatchFileRequest
import com.lateinlabs.pocketdrive.data.remote.UploadInitRequest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream

import androidx.room.withTransaction
import androidx.work.ListenableWorker
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

class DriveSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = executeSync(applicationContext, runAttemptCount)

    companion object {
        private const val CHUNK_THRESHOLD_BYTES = 4L * 1024L * 1024L
        private const val CHUNK_SIZE_BYTES = 2 * 1024 * 1024
        private val syncMutex = Mutex()

        internal suspend fun executeSync(
            applicationContext: Context,
            runAttemptCount: Int = 0
        ): ListenableWorker.Result = syncMutex.withLock {
            val prefs = ServerPreferences(applicationContext)
            val config = prefs.getConfig()
            if (config.activeMode != StorageMode.SELF_HOSTED ||
                config.serverUrl.isBlank() ||
                config.authToken.isBlank()
            ) {
                return@withLock ListenableWorker.Result.success()
            }

        val db = AppDatabase.getInstance(applicationContext)
        val dao = db.driveDao()
        val cacheDao = db.offlineCacheDao()
        val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, applicationContext)

        // Recover any ops left in RUNNING state if the OS killed a previous worker
        dao.getPendingSyncOps()
            .filter { it.status == SyncOpStatus.RUNNING.name }
            .forEach { op ->
                dao.updateSyncOpStatus(op.opId, SyncOpStatus.QUEUED.name, op.retryCount, op.lastError)
            }

        var encounteredRetryableError = false
        var pushedOpsCount = 0
        val failedFileIds = mutableSetOf<String>()

        // In read-only mode, never push local writes/deletes to the server; only pull updates.
        while (!config.readOnlyMode) {
            val pendingOps = dao.getPendingSyncOps()
                .filter { it.status != SyncOpStatus.FAILED.name && it.fileId !in failedFileIds }
            if (pendingOps.isEmpty()) break

            var madeProgress = false
            for (op in pendingOps) {
                if (op.fileId in failedFileIds) continue
                val payload = runCatching { JSONObject(op.payloadJson) }.getOrElse { JSONObject() }
                val sourceId = payload.optString("sourceId")
                if (op.operationType == SyncOpType.COPY.name && sourceId in failedFileIds) {
                    continue
                }

                dao.updateSyncOpStatus(op.opId, SyncOpStatus.RUNNING.name, op.retryCount, null)
                try {
                    when (SyncOpType.valueOf(op.operationType)) {
                        SyncOpType.CREATE_FOLDER -> {
                            val item = dao.getById(op.fileId)
                            if (item != null) {
                                val remote = api.createFolder(
                                    CreateFolderRequest(
                                        id = item.id,
                                        name = item.name,
                                        parentId = item.parentId
                                    )
                                )
                                dao.upsert(
                                    item.copy(
                                        remoteVersion = remote.version,
                                        syncStatus = SyncStatus.SYNCED.name,
                                        updatedAt = remote.updatedAt
                                    )
                                )
                            }
                        }

                        SyncOpType.UPLOAD -> {
                            val item = dao.getById(op.fileId)
                            val file = item?.localCachePath?.let { File(it) }
                            if (item != null && file != null && file.exists()) {
                                val remote = if (file.length() > CHUNK_THRESHOLD_BYTES) {
                                    uploadChunked(api, item, file)
                                } else {
                                    uploadSingle(api, item, file)
                                }
                                dao.upsert(
                                    item.copy(
                                        sizeBytes = remote.sizeBytes,
                                        remoteVersion = remote.version,
                                        syncStatus = SyncStatus.SYNCED.name,
                                        updatedAt = remote.updatedAt
                                    )
                                )
                            }
                        }

                        SyncOpType.UPDATE_CONTENT -> {
                            val item = dao.getById(op.fileId)
                            val file = item?.localCachePath?.let { File(it) }
                            if (item != null && file != null && file.exists()) {
                                val text = file.readText()
                                val body = text.toRequestBody("text/plain; charset=utf-8".toMediaTypeOrNull())
                                val forceOverwrite = payload.optBoolean("forceOverwrite", false)
                                val ifMatch = if (forceOverwrite) null else "\"${item.remoteVersion}\""
                                try {
                                    val remote = api.updateFileContent(item.id, body, ifMatchVersion = ifMatch)
                                    dao.upsert(
                                        item.copy(
                                            sizeBytes = remote.sizeBytes,
                                            remoteVersion = remote.version,
                                            syncStatus = SyncStatus.SYNCED.name,
                                            updatedAt = remote.updatedAt
                                        )
                                    )
                                } catch (httpErr: retrofit2.HttpException) {
                                    if (httpErr.code() == 409) {
                                        dao.upsert(item.copy(syncStatus = SyncStatus.CONFLICT.name))
                                    } else {
                                        throw httpErr
                                    }
                                }
                            }
                        }

                        SyncOpType.COPY -> {
                            val copyName = payload.optString("name", op.fileName)
                            if (sourceId.isNotBlank()) {
                                val remote = api.copyFile(sourceId, CopyFileRequest(id = op.fileId, name = copyName))
                                dao.getById(op.fileId)?.let {
                                    dao.upsert(
                                        it.copy(
                                            remoteVersion = remote.version,
                                            syncStatus = SyncStatus.SYNCED.name,
                                            updatedAt = remote.updatedAt
                                        )
                                    )
                                }
                            }
                        }

                        SyncOpType.RENAME -> {
                            val newName = payload.optString("name", op.fileName)
                            val remote = api.patchFile(op.fileId, PatchFileRequest(name = newName))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.MOVE -> {
                            val targetParentId = if (payload.isNull("parentId")) null else payload.optString("parentId")
                            val remote = api.patchFile(op.fileId, PatchFileRequest(parentId = targetParentId ?: ""))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.STAR -> {
                            val starred = payload.optBoolean("isStarred", false)
                            val remote = api.patchFile(op.fileId, PatchFileRequest(isStarred = starred))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.SPAM -> {
                            val remote = api.patchFile(op.fileId, PatchFileRequest(isSpam = true))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.UNSPAM -> {
                            val remote = api.patchFile(op.fileId, PatchFileRequest(isSpam = false))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.TRASH -> {
                            val remote = api.patchFile(op.fileId, PatchFileRequest(isTrashed = true))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.RESTORE -> {
                            val remote = api.patchFile(op.fileId, PatchFileRequest(isTrashed = false))
                            dao.getById(op.fileId)?.let {
                                dao.upsert(it.copy(remoteVersion = remote.version, syncStatus = SyncStatus.SYNCED.name))
                            }
                        }

                        SyncOpType.DELETE_FOREVER -> {
                            try {
                                api.deleteFile(op.fileId)
                            } catch (httpErr: HttpException) {
                                // 404 means the item is already absent on the server
                                if (httpErr.code() != 404) throw httpErr
                            }
                        }
                    }
                    dao.deleteSyncOp(op.opId)
                    pushedOpsCount++
                    madeProgress = true
                } catch (e: Exception) {
                    val nextRetries = op.retryCount + 1
                    dao.updateSyncOpStatus(
                        opId = op.opId,
                        status = SyncOpStatus.FAILED.name,
                        retryCount = nextRetries,
                        lastError = e.message ?: "Sync failed"
                    )
                    failedFileIds += op.fileId
                    encounteredRetryableError = true
                }
            }
            if (!madeProgress) break
        }

        val stillPending = dao.getPendingSyncOps()
        if (!encounteredRetryableError && stillPending.none { it.status == SyncOpStatus.FAILED.name }) {
            try {
                val remoteList = api.listFiles(all = true).items
                val remoteIds = remoteList.map { it.id }.toSet()
                val staleCacheFiles = mutableListOf<File>()

                db.withTransaction {
                    // Re-read pending ops inside the transaction so items created during listFiles() are preserved
                    val activePendingFileIds = dao.getPendingSyncOps().map { it.fileId }.toSet()
                    val localById = dao.getAllFilesSnapshot().associateBy { it.id }

                    val merged = remoteList.mapNotNull { remote ->
                        if (remote.id in activePendingFileIds) {
                            // Keep local un-synced mutation untouched until next pass
                            null
                        } else {
                            val existing = localById[remote.id]
                            FileItemEntity(
                                id = remote.id,
                                parentId = remote.parentId,
                                name = remote.name,
                                isFolder = remote.isFolder,
                                mimeType = remote.mimeType,
                                sizeBytes = remote.sizeBytes,
                                isStarred = remote.isStarred,
                                isSpam = remote.isSpam,
                                spamAt = remote.spamAt,
                                isTrashed = remote.isTrashed,
                                trashedAt = remote.trashedAt,
                                isOfflinePinned = existing?.isOfflinePinned ?: false,
                                localCachePath = existing?.localCachePath,
                                syncStatus = SyncStatus.SYNCED.name,
                                shareToken = remote.shareToken,
                                shareUrl = remote.shareUrl,
                                remoteVersion = remote.version,
                                createdAt = remote.createdAt,
                                updatedAt = remote.updatedAt
                            )
                        }
                    }

                    var needsCacheRefresh = false
                    // Remove only synced items deleted remotely that do not have pending local ops
                    for ((localId, localItem) in localById) {
                        if (localId !in remoteIds && localId !in activePendingFileIds) {
                            dao.deleteById(localId)
                            cacheDao.deleteByFileId(localId)
                            localItem.localCachePath?.let { path -> staleCacheFiles += File(path) }
                        }
                    }
                    dao.upsertAll(merged)
                    for (item in merged) {
                        if (!item.isFolder && !item.isTrashed && !item.isSpam) {
                            val existing = localById[item.id]
                            if (existing != null && item.remoteVersion > existing.remoteVersion && !existing.localCachePath.isNullOrBlank()) {
                                cacheDao.markStaleIfVersionBehind(item.id, item.remoteVersion)
                                needsCacheRefresh = true
                            } else if (item.isOfflinePinned && item.localCachePath.isNullOrBlank()) {
                                needsCacheRefresh = true
                            }
                        }
                    }
                    needsCacheRefresh
                }

                staleCacheFiles.forEach { file -> runCatching { file.delete() } }

                if (cacheDao.getPendingForDownload().isNotEmpty()) {
                    DriveSyncScheduler.enqueueOfflineCacheRefresh(
                        context = applicationContext,
                        wifiOnly = config.syncNetworkPolicy == SyncNetworkPolicy.WIFI_ONLY
                    )
                }

                val quota = api.getQuota()
                prefs.updateQuotaAndSync(quota.usedBytes, quota.totalBytes, System.currentTimeMillis())

                if (pushedOpsCount > 0) {
                    val label = if (pushedOpsCount == 1) "Synced 1 change with server" else "Synced $pushedOpsCount changes with server"
                    DriveNotificationHelper.notifySyncCompleted(applicationContext, config, label)
                }

                if (!config.readOnlyMode && dao.getPendingSyncOps().isNotEmpty()) {
                    return@withLock ListenableWorker.Result.retry()
                }
            } catch (_: Exception) {
                return@withLock ListenableWorker.Result.retry()
            }
        }

        return@withLock if (encounteredRetryableError && runAttemptCount < 3) {
            ListenableWorker.Result.retry()
        } else {
            ListenableWorker.Result.success()
        }
    }

        private suspend fun uploadSingle(
            api: DriveApiService,
            item: FileItemEntity,
            file: File
        ): FileDto {
            val reqFile = file.asRequestBody(item.mimeType.toMediaTypeOrNull())
            val part = MultipartBody.Part.createFormData("file", item.name, reqFile)
            val idBody = item.id.toRequestBody("text/plain".toMediaTypeOrNull())
            val nameBody = item.name.toRequestBody("text/plain".toMediaTypeOrNull())
            val parentBody = item.parentId?.toRequestBody("text/plain".toMediaTypeOrNull())
            val mimeBody = item.mimeType.toRequestBody("text/plain".toMediaTypeOrNull())
            return api.uploadFile(part, idBody, nameBody, parentBody, mimeBody)
        }

        private suspend fun uploadChunked(
            api: DriveApiService,
            item: FileItemEntity,
            file: File
        ): FileDto {
            val init = api.uploadInit(
                UploadInitRequest(
                    id = item.id,
                    name = item.name,
                    parentId = item.parentId,
                    mimeType = item.mimeType,
                    totalBytes = file.length()
                )
            )
            val buffer = ByteArray(CHUNK_SIZE_BYTES)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    val body = buffer.toRequestBody("application/octet-stream".toMediaTypeOrNull(), 0, read)
                    api.uploadChunk(init.uploadId, body)
                }
            }
            return api.uploadComplete(init.uploadId)
        }
    }
}
