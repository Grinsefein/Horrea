package com.lateinlabs.pocketdrive.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.CachedFileEntity
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.OfflineCacheStatus
import com.lateinlabs.pocketdrive.data.local.ServerPreferences
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * WorkManager worker that keeps Room's `cached_files` index synchronized with disk
 * and downloads pinned/stale files in the background so they remain accessible offline.
 */
class OfflineCacheWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = executeCacheSync(applicationContext, runAttemptCount)

    companion object {
        const val MAX_RETRIES = 3
        private val cacheMutex = Mutex()

        internal suspend fun executeCacheSync(
            applicationContext: Context,
            runAttemptCount: Int = 0
        ): ListenableWorker.Result = cacheMutex.withLock {
            withContext(Dispatchers.IO) {
                val db = AppDatabase.getInstance(applicationContext)
                val driveDao = db.driveDao()
                val cacheDao = db.offlineCacheDao()
                val prefs = ServerPreferences(applicationContext)
                val config = prefs.getConfig()
                val vaultDir = File(applicationContext.filesDir, "vault").apply { mkdirs() }

                cleanupStaleTempFiles(vaultDir)

                // Step 1: Reconcile Room cached_files against current files table & disk
                val allFiles = driveDao.getAllFilesSnapshot().associateBy { it.id }
                val existingCache = cacheDao.getAllSnapshot().associateBy { it.fileId }
                val now = System.currentTimeMillis()

                for (entry in existingCache.values) {
                    val fileItem = allFiles[entry.fileId]
                    if (fileItem == null || fileItem.isFolder || fileItem.isTrashed || fileItem.isSpam) {
                        if (config.activeMode == StorageMode.SELF_HOSTED && entry.localPath.isNotBlank()) {
                            runCatching { File(entry.localPath).delete() }
                        }
                        cacheDao.deleteByFileId(entry.fileId)
                        continue
                    }

                    // Recover entries stuck in DOWNLOADING if OS killed previous worker
                    if (entry.status == OfflineCacheStatus.DOWNLOADING.name) {
                        cacheDao.updateStatus(entry.fileId, OfflineCacheStatus.QUEUED.name, entry.retryCount, entry.lastError)
                        continue
                    }

                    val diskFile = entry.localPath.takeIf { it.isNotBlank() }?.let { File(it) }
                    val fileExists = diskFile != null && diskFile.exists()

                    if (entry.status == OfflineCacheStatus.CACHED.name || entry.status == OfflineCacheStatus.STALE.name) {
                        if (!fileExists) {
                            if (fileItem.isOfflinePinned) {
                                cacheDao.upsert(
                                    entry.copy(
                                        localPath = "",
                                        status = OfflineCacheStatus.QUEUED.name,
                                        isPinned = true,
                                        lastError = null
                                    )
                                )
                            } else {
                                cacheDao.deleteByFileId(entry.fileId)
                                driveDao.upsert(fileItem.copy(localCachePath = null))
                            }
                        } else if (entry.cachedVersion < fileItem.remoteVersion &&
                            entry.status == OfflineCacheStatus.CACHED.name &&
                            config.activeMode == StorageMode.SELF_HOSTED
                        ) {
                            // Keep existing offline file readable while flagging it for background refresh
                            cacheDao.markStaleIfVersionBehind(entry.fileId, fileItem.remoteVersion)
                        } else if (entry.isPinned != fileItem.isOfflinePinned) {
                            cacheDao.upsert(entry.copy(isPinned = fileItem.isOfflinePinned))
                        }
                    } else if (entry.isPinned != fileItem.isOfflinePinned) {
                        cacheDao.upsert(entry.copy(isPinned = fileItem.isOfflinePinned))
                    }
                }

                // Backfill any active file that has a cached copy on disk or is pinned but missing from cached_files
                for (item in allFiles.values) {
                    if (item.isFolder || item.isTrashed || item.isSpam) continue
                    if (item.id in existingCache) continue
                    val diskFile = item.localCachePath?.takeIf { it.isNotBlank() }?.let { File(it) }
                    if (diskFile != null && diskFile.exists()) {
                        cacheDao.upsert(
                            CachedFileEntity(
                                fileId = item.id,
                                localPath = diskFile.absolutePath,
                                mimeType = item.mimeType,
                                sizeBytes = diskFile.length(),
                                sha256 = sha256OfFile(diskFile),
                                cachedVersion = item.remoteVersion,
                                isPinned = item.isOfflinePinned || config.activeMode == StorageMode.LOCAL_VAULT,
                                status = OfflineCacheStatus.CACHED.name,
                                downloadedAt = item.updatedAt,
                                lastAccessedAt = if (item.lastAccessedAt > 0L) item.lastAccessedAt else item.updatedAt
                            )
                        )
                    } else if (item.isOfflinePinned && config.activeMode == StorageMode.SELF_HOSTED) {
                        cacheDao.upsert(
                            CachedFileEntity(
                                fileId = item.id,
                                localPath = "",
                                mimeType = item.mimeType,
                                sizeBytes = item.sizeBytes,
                                cachedVersion = item.remoteVersion,
                                isPinned = true,
                                status = OfflineCacheStatus.QUEUED.name,
                                lastAccessedAt = now
                            )
                        )
                    }
                }

                // In Local Vault mode files are already authoritative local files — nothing to download remotely
                if (config.activeMode != StorageMode.SELF_HOSTED ||
                    config.serverUrl.isBlank() ||
                    config.authToken.isBlank()
                ) {
                    return@withContext ListenableWorker.Result.success()
                }

                // Step 2: Download all QUEUED, STALE, and retryable FAILED entries atomically
                val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, applicationContext)
                val pending = cacheDao.getPendingForDownload()
                var encounteredRetryableError = false

                for (entry in pending) {
                    val fileItem = driveDao.getById(entry.fileId)
                    if (fileItem == null || fileItem.isFolder || fileItem.isTrashed || fileItem.isSpam) {
                        cacheDao.deleteByFileId(entry.fileId)
                        continue
                    }
                    if (entry.status == OfflineCacheStatus.FAILED.name && entry.retryCount >= MAX_RETRIES) {
                        continue
                    }
                    // Skip downloading stale items whose local version has unsynced edits/conflicts
                    if (fileItem.syncStatus != SyncStatus.SYNCED.name) {
                        continue
                    }

                    val hadReadableCopy = entry.localPath.isNotBlank() && File(entry.localPath).exists()
                    cacheDao.updateStatus(
                        fileId = entry.fileId,
                        status = if (hadReadableCopy) OfflineCacheStatus.STALE.name else OfflineCacheStatus.DOWNLOADING.name,
                        retryCount = entry.retryCount,
                        lastError = null
                    )

                    val tempFile = File(vaultDir, "${entry.fileId}.cache.tmp")
                    val targetFile = File(vaultDir, entry.fileId)
                    try {
                        val response = api.downloadFile(
                            id = entry.fileId,
                            quality = DownloadQuality.ORIGINAL.apiValue,
                            maxDim = null
                        )
                        if (!response.isSuccessful) {
                            throw HttpException(response)
                        }
                        val body = response.body() ?: error("Empty download response")
                        val digest = MessageDigest.getInstance("SHA-256")
                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    digest.update(buffer, 0, read)
                                    output.write(buffer, 0, read)
                                }
                                output.flush()
                            }
                        }

                        // Atomic replace so a failed/killed download never corrupts the existing offline copy
                        if (targetFile.exists()) {
                            targetFile.delete()
                        }
                        if (!tempFile.renameTo(targetFile)) {
                            tempFile.copyTo(targetFile, overwrite = true)
                            tempFile.delete()
                        }

                        val checksum = digest.digest().joinToString("") { "%02x".format(it) }
                        val finishedAt = System.currentTimeMillis()
                        val diskSize = targetFile.length()

                        cacheDao.upsert(
                            CachedFileEntity(
                                fileId = entry.fileId,
                                localPath = targetFile.absolutePath,
                                mimeType = fileItem.mimeType,
                                sizeBytes = diskSize,
                                sha256 = checksum,
                                cachedVersion = fileItem.remoteVersion,
                                isPinned = fileItem.isOfflinePinned,
                                status = OfflineCacheStatus.CACHED.name,
                                retryCount = 0,
                                lastError = null,
                                downloadedAt = finishedAt,
                                lastAccessedAt = if (entry.lastAccessedAt > 0L) entry.lastAccessedAt else finishedAt
                            )
                        )
                        driveDao.upsert(
                            fileItem.copy(
                                localCachePath = targetFile.absolutePath,
                                sizeBytes = diskSize
                            )
                        )
                    } catch (httpErr: HttpException) {
                        runCatching { tempFile.delete() }
                        val isMissing = httpErr.code() == 404
                        val nextRetries = if (isMissing) MAX_RETRIES else entry.retryCount + 1
                        val fallbackStatus = if (hadReadableCopy && !isMissing) {
                            OfflineCacheStatus.STALE.name
                        } else {
                            OfflineCacheStatus.FAILED.name
                        }
                        cacheDao.updateStatus(
                            fileId = entry.fileId,
                            status = fallbackStatus,
                            retryCount = nextRetries,
                            lastError = if (isMissing) "File removed from server" else "HTTP ${httpErr.code()}"
                        )
                        if (!isMissing && nextRetries < MAX_RETRIES) {
                            encounteredRetryableError = true
                        }
                    } catch (e: Exception) {
                        runCatching { tempFile.delete() }
                        val nextRetries = entry.retryCount + 1
                        val fallbackStatus = if (hadReadableCopy) {
                            OfflineCacheStatus.STALE.name
                        } else {
                            OfflineCacheStatus.FAILED.name
                        }
                        cacheDao.updateStatus(
                            fileId = entry.fileId,
                            status = fallbackStatus,
                            retryCount = nextRetries,
                            lastError = e.message ?: "Offline download failed"
                        )
                        if (nextRetries < MAX_RETRIES) {
                            encounteredRetryableError = true
                        }
                    }
                }

                // Step 3: Enforce LRU cache cap on non-pinned entries only
                val limit = config.lruCacheLimitBytes
                if (limit > 0L) {
                    val pendingSyncIds = driveDao.getPendingSyncOps().map { it.fileId }.toSet()
                    val candidates = cacheDao.getEvictionCandidates()
                    var totalBytes = candidates.sumOf { candidate ->
                        val f = candidate.localPath.takeIf { it.isNotBlank() }?.let { File(it) }
                        if (f != null && f.exists()) f.length() else 0L
                    }
                    for (candidate in candidates) {
                        if (totalBytes <= limit) break
                        if (candidate.fileId in pendingSyncIds) continue
                        val fileItem = driveDao.getById(candidate.fileId)
                        if (fileItem != null && fileItem.syncStatus != SyncStatus.SYNCED.name) continue
                        val f = candidate.localPath.takeIf { it.isNotBlank() }?.let { File(it) }
                        if (f != null && f.exists()) {
                            val size = f.length()
                            if (runCatching { f.delete() }.getOrDefault(false)) {
                                totalBytes -= size
                                cacheDao.deleteByFileId(candidate.fileId)
                                fileItem?.let { driveDao.upsert(it.copy(localCachePath = null)) }
                            }
                        } else {
                            cacheDao.deleteByFileId(candidate.fileId)
                            fileItem?.let { driveDao.upsert(it.copy(localCachePath = null)) }
                        }
                    }
                }

                if (encounteredRetryableError && runAttemptCount < MAX_RETRIES) {
                    ListenableWorker.Result.retry()
                } else {
                    ListenableWorker.Result.success()
                }
            }
        }

        private fun cleanupStaleTempFiles(vaultDir: File) {
            val staleCutoff = System.currentTimeMillis() - 60_000L
            vaultDir.listFiles { f -> f.name.endsWith(".cache.tmp") && f.lastModified() < staleCutoff }
                ?.forEach { runCatching { it.delete() } }
        }

        fun sha256OfFile(file: File): String? {
            if (!file.exists() || !file.isFile) return null
            return runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                DigestInputStream(FileInputStream(file), digest).use { stream ->
                    val buffer = ByteArray(16 * 1024)
                    while (stream.read(buffer) > 0) {
                        // digest updates automatically
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }
    }
}
