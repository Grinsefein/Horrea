package com.lateinlabs.pocketdrive.data.repository

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.lateinlabs.pocketdrive.data.local.ActivityEventEntity
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import com.lateinlabs.pocketdrive.data.local.CachedFileEntity
import com.lateinlabs.pocketdrive.data.local.CommentEntity
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.DriveNodeKind
import com.lateinlabs.pocketdrive.data.local.DriveRole
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.FileVersionEntity
import com.lateinlabs.pocketdrive.data.local.OfflineCacheStatus
import com.lateinlabs.pocketdrive.data.local.OfflineCacheSummary
import com.lateinlabs.pocketdrive.data.local.PermissionEntity
import com.lateinlabs.pocketdrive.data.local.ResolvedPermission
import com.lateinlabs.pocketdrive.data.local.SavedAccount
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import com.lateinlabs.pocketdrive.data.local.ServerPreferences
import com.lateinlabs.pocketdrive.data.local.ShareQuality
import com.lateinlabs.pocketdrive.data.local.SharedDriveEntity
import com.lateinlabs.pocketdrive.data.local.SortOption
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.local.SyncOpEntity
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.data.local.SyncOpType
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.data.network.NetworkQualityManager
import com.lateinlabs.pocketdrive.data.network.NetworkStatusSnapshot
import com.lateinlabs.pocketdrive.data.notifications.DriveNotificationHelper
import com.lateinlabs.pocketdrive.data.security.DriveSecurityHelper
import com.lateinlabs.pocketdrive.data.remote.AppChallengeExchangeRequest
import com.lateinlabs.pocketdrive.data.remote.AuthRequest
import com.lateinlabs.pocketdrive.data.remote.BackendConfig
import com.lateinlabs.pocketdrive.data.remote.BatchFileRequest
import com.lateinlabs.pocketdrive.data.remote.CreateShareRequest
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import com.lateinlabs.pocketdrive.data.remote.PairExchangeRequest
import com.lateinlabs.pocketdrive.data.remote.PendingBrowserAuth
import com.lateinlabs.pocketdrive.data.remote.PublicShareInfoResponse
import com.lateinlabs.pocketdrive.data.remote.PublicShareItemDto
import com.lateinlabs.pocketdrive.data.remote.QrPairPayload
import com.lateinlabs.pocketdrive.data.remote.UpdateProfileRequest
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import com.lateinlabs.pocketdrive.data.sync.AutoBackupWorker
import com.lateinlabs.pocketdrive.data.sync.DriveSyncScheduler
import com.lateinlabs.pocketdrive.data.sync.OfflineCacheWorker
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import androidx.room.withTransaction

enum class ConflictChoice {
    KEEP_MINE,
    KEEP_SERVER,
    KEEP_BOTH
}

data class FileVersionSummary(
    val id: String,
    val fileId: String,
    val version: Int,
    val sizeBytes: Long,
    val mimeType: String,
    val createdAt: Long,
    val isRemote: Boolean = false
)

class DriveRepository(private val context: Context) {

    companion object {
        fun sanitizeFileName(rawName: String?, fallback: String = "Untitled"): String {
            val cleaned = (rawName ?: "")
                .replace(Regex("[\\r\\n\\u0000/\\\\]"), "_")
                .trim()
            if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return fallback
            if (cleaned.length <= 200) return cleaned
            val extIdx = cleaned.lastIndexOf('.')
            if (extIdx > 0 && cleaned.length - extIdx <= 16) {
                val ext = cleaned.substring(extIdx)
                return cleaned.take(200 - ext.length) + ext
            }
            return cleaned.take(200)
        }

        fun wouldCreateCycle(
            folderId: String,
            targetParentId: String?,
            parentLookup: (String) -> String?
        ): Boolean {
            if (targetParentId == null) return false
            var cursor: String? = targetParentId
            val visited = mutableSetOf<String>()
            while (cursor != null) {
                if (cursor == folderId) return true
                if (!visited.add(cursor)) return true
                cursor = parentLookup(cursor)
            }
            return false
        }

        fun filterEffectivelyActive(items: List<FileItemEntity>): List<FileItemEntity> {
            val byId = items.associateBy { it.id }
            return items.filter { item ->
                if (item.isTrashed || item.isSpam) return@filter false
                var cursor = item.parentId
                val seen = mutableSetOf<String>()
                while (cursor != null) {
                    if (!seen.add(cursor)) break
                    val parent = byId[cursor] ?: break
                    if (parent.isTrashed || parent.isSpam) return@filter false
                    cursor = parent.parentId
                }
                true
            }
        }

        /**
         * Parses either a full share URL (e.g. http://host:8443/s/<token>) or a raw token
         * combined with [fallbackBaseUrl].
         */
        fun parsePublicShareInput(rawInput: String, fallbackBaseUrl: String = ""): Pair<String, String> {
            val trimmed = rawInput.trim()
            require(trimmed.isNotEmpty()) { "Enter a public share link or token." }

            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                val parsed = trimmed.toHttpUrlOrNull() ?: error("Invalid share link URL.")
                val segments = parsed.pathSegments.filter { it.isNotBlank() }
                val sIdx = segments.indexOf("s")
                val token = when {
                    sIdx >= 0 && sIdx + 1 < segments.size -> segments[sIdx + 1]
                    segments.isNotEmpty() -> segments.last()
                    else -> ""
                }.trim()
                require(token.isNotBlank()) { "Share link does not contain a valid token." }
                val origin = "${parsed.scheme}://${parsed.host}" +
                    if ((parsed.scheme == "http" && parsed.port != 80) || (parsed.scheme == "https" && parsed.port != 443)) {
                        ":${parsed.port}"
                    } else {
                        ""
                    }
                return origin to token
            }

            val cleanToken = trimmed.removePrefix("/s/").removePrefix("s/").substringBefore('?').trim()
            require(cleanToken.isNotBlank()) { "Invalid share token." }
            require(fallbackBaseUrl.isNotBlank()) {
                "Paste the full share URL (e.g. http://192.168.1.50:8443/s/token) or configure a server URL first."
            }
            val normalizedBase = DriveApiClientFactory.normalizeBaseUrl(fallbackBaseUrl).trimEnd('/')
            return normalizedBase to cleanToken
        }
    }

    private val db = AppDatabase.getInstance(context)
    private val dao = db.driveDao()
    private val cacheDao = db.offlineCacheDao()
    val prefs = ServerPreferences(context)

    private val vaultDir: File by lazy {
        File(context.filesDir, "vault").apply { mkdirs() }
    }

    val configFlow: Flow<ServerConfig> = prefs.configFlow
    val allActiveFlow: Flow<List<FileItemEntity>> = dao.observeAllActive()
    val recentFlow: Flow<List<FileItemEntity>> = dao.observeRecent()
    val starredFlow: Flow<List<FileItemEntity>> = dao.observeStarred()
    val sharedFlow: Flow<List<FileItemEntity>> = dao.observeShared()
    val offlineFlow: Flow<List<FileItemEntity>> = dao.observeOffline()
    val offlineCacheEntriesFlow: Flow<List<CachedFileEntity>> = cacheDao.observeAll()
    val offlineCacheSummaryFlow: Flow<OfflineCacheSummary> = cacheDao.observeAll().map {
        OfflineCacheSummary.fromEntries(it)
    }
    val spamFlow: Flow<List<FileItemEntity>> = dao.observeSpam()
    val trashedFlow: Flow<List<FileItemEntity>> = dao.observeTrashed()
    val allFoldersFlow: Flow<List<FileItemEntity>> = dao.observeAllFolders()
    val localUsedBytesFlow: Flow<Long> = dao.observeLocalUsedBytes()
    val syncOpsFlow: Flow<List<SyncOpEntity>> = dao.observeSyncOps()
    val pendingSyncCountFlow: Flow<Int> = dao.observePendingSyncCount()
    val sharedDrivesFlow: Flow<List<SharedDriveEntity>> = dao.observeSharedDrives()
    val recentActivityFlow: Flow<List<ActivityEventEntity>> = dao.observeRecentActivity()

    suspend fun getOfflineCacheEntry(fileId: String): CachedFileEntity? = cacheDao.getByFileId(fileId)

    suspend fun scheduleOrRefreshOfflineCache(periodic: Boolean = false) {
        val config = prefs.getConfig()
        val wifiOnly = config.syncNetworkPolicy == SyncNetworkPolicy.WIFI_ONLY
        if (config.activeMode == StorageMode.SELF_HOSTED) {
            if (periodic) {
                DriveSyncScheduler.schedulePeriodicOfflineCache(context, enabled = true, wifiOnly = wifiOnly)
            }
            DriveSyncScheduler.enqueueOfflineCacheRefresh(context, wifiOnly = wifiOnly)
        } else {
            DriveSyncScheduler.schedulePeriodicOfflineCache(context, enabled = false, wifiOnly = wifiOnly)
        }
    }

    suspend fun getItem(id: String): FileItemEntity? = dao.getById(id)

    suspend fun setThemeMode(mode: ThemeMode) = prefs.setThemeMode(mode)
    suspend fun setColorPreset(preset: ThemeColorPreset) = prefs.setColorPreset(preset)
    suspend fun setHapticsEnabled(enabled: Boolean) = prefs.setHapticsEnabled(enabled)
    suspend fun setAppLanguage(language: AppLanguage) = prefs.setAppLanguage(language)
    suspend fun setShareQuality(quality: ShareQuality) = prefs.setShareQuality(quality)
    suspend fun setDownloadQualityWifi(quality: DownloadQuality) = prefs.setDownloadQualityWifi(quality)
    suspend fun setDownloadQualityMetered(quality: DownloadQuality) = prefs.setDownloadQualityMetered(quality)
    suspend fun setRespectSystemDataSaver(enabled: Boolean) = prefs.setRespectSystemDataSaver(enabled)
    suspend fun setReadOnlyMode(enabled: Boolean) = prefs.setReadOnlyMode(enabled)
    suspend fun setNotificationCategories(sync: Boolean, sharing: Boolean, storage: Boolean) =
        prefs.setNotificationCategories(sync, sharing, storage)
    suspend fun setLruCacheLimitBytes(bytes: Long) {
        prefs.setLruCacheLimitBytes(bytes)
        enforceLruCacheLimit()
    }
    suspend fun setFilesOriginUrl(rawUrl: String): Result<String> {
        val validated = DriveSecurityHelper.validateFilesOriginUrl(rawUrl)
        validated.onSuccess { prefs.setFilesOriginUrl(it) }
        return validated
    }
    suspend fun setSignedUrlsEnabled(enabled: Boolean) = prefs.setSignedUrlsEnabled(enabled)
    suspend fun setMimeSniffingStrict(enabled: Boolean) = prefs.setMimeSniffingStrict(enabled)

    fun currentNetworkStatus(): NetworkStatusSnapshot = NetworkQualityManager.currentNetworkStatus(context)
    fun observeNetworkStatus(): Flow<NetworkStatusSnapshot> = NetworkQualityManager.observeNetworkStatus(context)
    fun effectiveDownloadQuality(
        config: ServerConfig,
        snapshot: NetworkStatusSnapshot = currentNetworkStatus()
    ): DownloadQuality = NetworkQualityManager.resolveDownloadQuality(config, snapshot)

    suspend fun setAutoBackupEnabled(enabled: Boolean) {
        prefs.setAutoBackupEnabled(enabled)
        val config = prefs.getConfig()
        val wifiOnly = config.syncNetworkPolicy == SyncNetworkPolicy.WIFI_ONLY
        DriveSyncScheduler.scheduleAutomaticBackup(context, enabled, wifiOnly)
        if (enabled && config.backupFolderUri.isNotBlank()) {
            AutoBackupWorker.schedulePeriodic(context, config.syncNetworkPolicy)
        } else {
            AutoBackupWorker.cancelPeriodic(context)
        }
        if (enabled && config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank() && !config.readOnlyMode) {
            DriveSyncScheduler.enqueueSync(context, requireNetwork = true, wifiOnly = wifiOnly)
        }
    }

    suspend fun setBackupFolder(uri: String, label: String) {
        prefs.setBackupFolder(uri, label)
        val config = prefs.getConfig()
        if (config.autoBackupEnabled && uri.isNotBlank()) {
            AutoBackupWorker.schedulePeriodic(context, config.syncNetworkPolicy)
            AutoBackupWorker.enqueueNow(context)
        }
    }

    suspend fun runAutoBackupNow(): Result<Int> = AutoBackupWorker.runFolderBackup(context)

    suspend fun setAutoPurgeEnabled(enabled: Boolean) {
        prefs.setAutoPurgeEnabled(enabled)
        DriveSyncScheduler.schedulePeriodicTrashPurge(context, enabled)
        if (enabled) {
            DriveSyncScheduler.enqueueTrashPurgeNow(context)
        }
    }

    suspend fun setTrashRetentionDays(days: Int) {
        val safeDays = days.coerceIn(1, 365)
        prefs.setTrashRetentionDays(safeDays)
        val config = prefs.getConfig()
        if (config.autoPurgeEnabled) {
            DriveSyncScheduler.schedulePeriodicTrashPurge(context, true)
            DriveSyncScheduler.enqueueTrashPurgeNow(context)
        }
    }

    suspend fun autoPurgeExpiredTrashAndSpam(maxAgeDays: Int? = null): Int = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        if (!config.autoPurgeEnabled || config.readOnlyMode) return@withContext 0
        val effectiveDays = (maxAgeDays ?: config.trashRetentionDays).coerceIn(1, 365)
        val cutoff = System.currentTimeMillis() - effectiveDays.toLong() * 24L * 60L * 60L * 1000L
        val expired = dao.getExpiredTrashAndSpam(cutoff)
        var localPurged = 0
        if (expired.isNotEmpty()) {
            db.withTransaction {
                expired.forEach { item ->
                    if (dao.getById(item.id) != null) {
                        deleteLocalTree(item.id)
                        localPurged++
                    }
                }
            }
        }
        // Always ask the connected server to purge expired items even if local DB had none
        if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
            runCatching {
                DriveApiClientFactory.create(config.serverUrl, config.authToken, context).purgeExpiredTrash(effectiveDays)
            }
        }
        localPurged
    }

    suspend fun setSyncNetworkPolicy(policy: SyncNetworkPolicy) {
        prefs.setSyncNetworkPolicy(policy)
        val config = prefs.getConfig()
        val wifiOnly = policy == SyncNetworkPolicy.WIFI_ONLY
        if (config.activeMode == StorageMode.SELF_HOSTED) {
            DriveSyncScheduler.schedulePeriodicOfflineCache(
                context = context,
                enabled = true,
                wifiOnly = wifiOnly
            )
        }
        if (config.autoBackupEnabled) {
            DriveSyncScheduler.scheduleAutomaticBackup(
                context = context,
                enabled = true,
                wifiOnly = wifiOnly
            )
            if (config.backupFolderUri.isNotBlank()) {
                AutoBackupWorker.schedulePeriodic(context, policy)
            }
        }
    }

    suspend fun setViewLayout(layout: ViewLayout) = prefs.setViewLayout(layout)
    suspend fun setSortOption(option: SortOption) = prefs.setSortOption(option)

    private fun assertWritable(config: ServerConfig) {
        if (config.readOnlyMode) {
            throw IllegalStateException("Read-only mode is enabled — only reading from server is allowed")
        }
    }

    private fun enqueueRemoteSync(config: ServerConfig, requireNetwork: Boolean = true) {
        DriveSyncScheduler.enqueueSync(
            context = context,
            requireNetwork = requireNetwork,
            wifiOnly = config.syncNetworkPolicy == SyncNetworkPolicy.WIFI_ONLY
        )
    }

    suspend fun importFromUri(
        uri: Uri,
        parentId: String?,
        overrideName: String? = null,
        onProgress: ((bytesRead: Long, totalBytes: Long, displayName: String) -> Unit)? = null
    ): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val resolver = context.contentResolver
            var displayName: String? = overrideName?.takeIf { it.isNotBlank() }
            var reportedSize = -1L

            if (displayName == null) {
                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0) {
                            reportedSize = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }

            if (displayName.isNullOrBlank()) {
                displayName = uri.lastPathSegment?.takeIf { it.isNotBlank() }
            }

            val finalDisplayName = sanitizeFileName(displayName, "Uploaded_${System.currentTimeMillis()}")

            val declaredMime = resolver.getType(uri)
                ?: MimeTypeMap.getFileExtensionFromUrl(finalDisplayName)
                    ?.lowercase()
                    ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
                ?: "application/octet-stream"

            val id = UUID.randomUUID().toString()
            val destFile = File(vaultDir, id)
            try {
                onProgress?.invoke(0L, reportedSize.coerceAtLeast(0L), finalDisplayName)
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var copied = 0L
                        var lastEmit = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            if (onProgress != null && (copied - lastEmit >= 32 * 1024L || (reportedSize > 0L && copied >= reportedSize))) {
                                onProgress(copied, reportedSize.coerceAtLeast(copied), finalDisplayName)
                                lastEmit = copied
                            }
                        }
                        output.flush()
                        onProgress?.invoke(copied, reportedSize.coerceAtLeast(copied), finalDisplayName)
                    }
                } ?: error("Couldn't read selected file")
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                throw t
            }

            val headerBytes = runCatching {
                destFile.inputStream().use { input ->
                    val buf = ByteArray(512)
                    val read = input.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            }.getOrDefault(ByteArray(0))
            val detectedMime = DriveSecurityHelper.sniffSafeMimeType(
                fileName = finalDisplayName,
                declaredMime = declaredMime,
                bytes = headerBytes,
                strict = config.mimeSniffingStrict
            )

            val actualSize = if (destFile.length() > 0L) destFile.length() else reportedSize.coerceAtLeast(0L)
            val now = System.currentTimeMillis()
            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

            val entity = FileItemEntity(
                id = id,
                parentId = parentId,
                name = finalDisplayName,
                isFolder = false,
                mimeType = detectedMime,
                sizeBytes = actualSize,
                isOfflinePinned = true,
                localCachePath = destFile.absolutePath,
                syncStatus = if (isRemote) SyncStatus.PENDING_UPLOAD.name else SyncStatus.SYNCED.name,
                createdAt = now,
                updatedAt = now,
                lastAccessedAt = now
            )
            db.withTransaction {
                dao.upsert(entity)
                if (isRemote) {
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = entity.id,
                            fileName = entity.name,
                            operationType = SyncOpType.UPLOAD.name
                        )
                    )
                }
            }

            if (isRemote) {
                enqueueRemoteSync(config)
            }
            entity
        }
    }

    suspend fun createFolder(name: String, parentId: String?): FileItemEntity = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val cleanName = sanitizeFileName(name, "Untitled folder")
        val now = System.currentTimeMillis()
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

        val folder = FileItemEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            name = cleanName,
            isFolder = true,
            mimeType = "inode/directory",
            sizeBytes = 0L,
            syncStatus = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
            createdAt = now,
            updatedAt = now
        )
        db.withTransaction {
            dao.upsert(folder)
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = folder.id,
                        fileName = folder.name,
                        operationType = SyncOpType.CREATE_FOLDER.name
                    )
                )
            }
        }

        if (isRemote) {
            enqueueRemoteSync(config)
        }
        folder
    }

    suspend fun createTextNote(name: String, content: String, parentId: String?): FileItemEntity = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val sanitized = sanitizeFileName(name, "Note.md")
        val normalizedName = if (sanitized.contains('.')) sanitized else "$sanitized.md"
        val id = UUID.randomUUID().toString()
        val file = File(vaultDir, id)
        file.writeText(content)

        val now = System.currentTimeMillis()
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
        val mime = if (normalizedName.endsWith(".md", true)) "text/markdown" else "text/plain"

        val entity = FileItemEntity(
            id = id,
            parentId = parentId,
            name = normalizedName,
            isFolder = false,
            mimeType = mime,
            sizeBytes = file.length(),
            isOfflinePinned = true,
            localCachePath = file.absolutePath,
            syncStatus = if (isRemote) SyncStatus.PENDING_UPLOAD.name else SyncStatus.SYNCED.name,
            createdAt = now,
            updatedAt = now
        )
        db.withTransaction {
            dao.upsert(entity)
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = entity.id,
                        fileName = entity.name,
                        operationType = SyncOpType.UPLOAD.name
                    )
                )
            }
        }

        if (isRemote) {
            enqueueRemoteSync(config)
        }
        entity
    }

    private fun versionsDir(): File = File(context.filesDir, "vault_versions").apply { mkdirs() }

    private suspend fun snapshotLocalVersion(item: FileItemEntity, sourceFile: File) {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return
        val versionId = UUID.randomUUID().toString()
        val snapshotFile = File(versionsDir(), "${item.id}_v${item.remoteVersion}_${versionId.take(8)}.ver")
        runCatching { sourceFile.copyTo(snapshotFile, overwrite = true) }.onSuccess {
            dao.insertFileVersion(
                FileVersionEntity(
                    id = versionId,
                    fileId = item.id,
                    version = item.remoteVersion,
                    sizeBytes = snapshotFile.length(),
                    mimeType = item.mimeType,
                    localSnapshotPath = snapshotFile.absolutePath,
                    createdAt = System.currentTimeMillis()
                )
            )
            // Keep latest 10 local versions per file
            val allVersions = dao.getFileVersions(item.id)
            if (allVersions.size > 10) {
                allVersions.drop(10).forEach { old ->
                    old.localSnapshotPath?.let { runCatching { File(it).delete() } }
                    dao.deleteFileVersion(old.id)
                }
            }
        }
    }

    suspend fun updateTextContent(fileId: String, newContent: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val item = dao.getById(fileId) ?: error("File not found")
            val destFile = item.localCachePath?.let { File(it) } ?: File(vaultDir, item.id)
            // Snapshot previous content before overwriting so Version History always works
            if (destFile.exists()) {
                val previous = runCatching { destFile.readText() }.getOrNull()
                if (previous != null && previous != newContent) {
                    snapshotLocalVersion(item, destFile)
                }
            }
            destFile.writeText(newContent)

            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
            val nextVersion = item.remoteVersion + if (isRemote) 0 else 1
            db.withTransaction {
                dao.upsert(
                    item.copy(
                        sizeBytes = destFile.length(),
                        localCachePath = destFile.absolutePath,
                        remoteVersion = nextVersion,
                        syncStatus = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                if (isRemote) {
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = item.id,
                            fileName = item.name,
                            operationType = SyncOpType.UPDATE_CONTENT.name
                        )
                    )
                }
            }
            if (isRemote) {
                enqueueRemoteSync(config)
            }
            Unit
        }
    }

    suspend fun listFileVersions(fileId: String): Result<List<FileVersionSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            val local = dao.getFileVersions(fileId).map {
                FileVersionSummary(
                    id = it.id,
                    fileId = it.fileId,
                    version = it.version,
                    sizeBytes = it.sizeBytes,
                    mimeType = it.mimeType,
                    createdAt = it.createdAt,
                    isRemote = false
                )
            }
            val remote = if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
                runCatching {
                    DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
                        .listFileVersions(fileId)
                        .versions
                        .map {
                            FileVersionSummary(
                                id = it.id,
                                fileId = it.fileId,
                                version = it.version,
                                sizeBytes = it.sizeBytes,
                                mimeType = it.mimeType,
                                createdAt = it.createdAt,
                                isRemote = true
                            )
                        }
                }.getOrDefault(emptyList())
            } else emptyList()

            (remote + local)
                .distinctBy { "${it.version}_${it.sizeBytes}" }
                .sortedByDescending { it.createdAt }
        }
    }

    suspend fun restoreFileVersion(fileId: String, version: FileVersionSummary): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val item = dao.getById(fileId) ?: error("File not found")
            val destFile = item.localCachePath?.let { File(it) } ?: File(vaultDir, item.id)
            if (version.isRemote && config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
                val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
                val restoredRemote = api.restoreFileVersion(fileId, version.id)
                val updated = item.copy(
                    sizeBytes = restoredRemote.sizeBytes,
                    mimeType = restoredRemote.mimeType,
                    remoteVersion = restoredRemote.version,
                    syncStatus = SyncStatus.SYNCED.name,
                    updatedAt = restoredRemote.updatedAt
                )
                dao.upsert(updated)
                runCatching { downloadToVaultCache(updated, forceOriginal = true) }
                updated
            } else {
                val localVer = dao.getFileVersionById(version.id) ?: error("Saved version not found")
                val src = localVer.localSnapshotPath?.let { File(it) }?.takeIf { it.exists() }
                    ?: error("Version snapshot missing on device")
                if (destFile.exists()) {
                    snapshotLocalVersion(item, destFile)
                }
                src.copyTo(destFile, overwrite = true)
                val updated = item.copy(
                    sizeBytes = destFile.length(),
                    mimeType = localVer.mimeType,
                    localCachePath = destFile.absolutePath,
                    remoteVersion = item.remoteVersion + 1,
                    updatedAt = System.currentTimeMillis()
                )
                dao.upsert(updated)
                updated
            }
        }
    }

    suspend fun resolveConflict(
        fileId: String,
        choice: ConflictChoice,
        localContent: String
    ): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val item = dao.getById(fileId) ?: error("File not found")
            when (choice) {
                ConflictChoice.KEEP_MINE -> {
                    val destFile = item.localCachePath?.let { File(it) } ?: File(vaultDir, item.id)
                    if (destFile.exists()) snapshotLocalVersion(item, destFile)
                    destFile.writeText(localContent)
                    val updated = item.copy(
                        sizeBytes = destFile.length(),
                        localCachePath = destFile.absolutePath,
                        syncStatus = if (config.activeMode == StorageMode.SELF_HOSTED) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                    dao.upsert(updated)
                    if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
                        dao.deleteSyncOpsForFile(item.id)
                        dao.insertSyncOp(
                            SyncOpEntity(
                                fileId = item.id,
                                fileName = item.name,
                                operationType = SyncOpType.UPDATE_CONTENT.name,
                                payloadJson = JSONObject().put("forceOverwrite", true).toString()
                            )
                        )
                        enqueueRemoteSync(config)
                    }
                    updated
                }
                ConflictChoice.KEEP_SERVER -> {
                    dao.deleteSyncOpsForFile(item.id)
                    val downloaded = downloadToVaultCache(item, forceOriginal = true)
                    val updated = item.copy(
                        sizeBytes = downloaded.length(),
                        localCachePath = downloaded.absolutePath,
                        syncStatus = SyncStatus.SYNCED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                    dao.upsert(updated)
                    updated
                }
                ConflictChoice.KEEP_BOTH -> {
                    val dot = item.name.lastIndexOf('.')
                    val copyName = if (dot > 0) {
                        "${item.name.substring(0, dot)} (Local Copy)${item.name.substring(dot)}"
                    } else {
                        "${item.name} (Local Copy)"
                    }
                    createTextNote(copyName, localContent, item.parentId)
                }
            }
        }
    }

    suspend fun makeCopy(fileId: String): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val source = dao.getById(fileId) ?: error("File not found")
            if (source.isFolder) error("Folder duplication is not supported")
            val copyId = UUID.randomUUID().toString()
            val copyName = "Copy of ${source.name}"
            val srcCached = source.localCachePath?.let { File(it) }?.takeIf { it.exists() }
            val destFile = if (srcCached != null) {
                File(vaultDir, copyId).also { srcCached.copyTo(it, overwrite = true) }
            } else null

            val now = System.currentTimeMillis()
            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

            val copyEntity = source.copy(
                id = copyId,
                name = copyName,
                isStarred = false,
                shareToken = null,
                shareUrl = null,
                localCachePath = destFile?.absolutePath,
                isOfflinePinned = destFile != null && source.isOfflinePinned,
                syncStatus = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
                createdAt = now,
                updatedAt = now
            )
            dao.upsert(copyEntity)

            if (isRemote) {
                val payload = JSONObject()
                    .put("sourceId", source.id)
                    .put("name", copyName)
                    .toString()
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = copyEntity.id,
                        fileName = copyName,
                        operationType = SyncOpType.COPY.name,
                        payloadJson = payload
                    )
                )
                enqueueRemoteSync(config)
            }
            copyEntity
        }
    }

    suspend fun renameItem(fileId: String, newName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val trimmed = newName.trim()
            require(trimmed.isNotEmpty()) { "Name cannot be empty" }
            val clean = sanitizeFileName(trimmed, "")
            require(clean.isNotEmpty()) { "Invalid file name" }
            val item = dao.getById(fileId) ?: error("Item not found")
            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

            db.withTransaction {
                dao.upsert(
                    item.copy(
                        name = clean,
                        syncStatus = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                if (isRemote) {
                    val payload = JSONObject().put("name", clean).toString()
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = fileId,
                            fileName = clean,
                            operationType = SyncOpType.RENAME.name,
                            payloadJson = payload
                        )
                    )
                }
            }
            if (isRemote) {
                enqueueRemoteSync(config)
            }
            clean
        }
    }

    suspend fun moveItem(fileId: String, targetParentId: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val item = dao.getById(fileId) ?: error("Item not found")
            if (targetParentId != null) {
                val targetFolder = dao.getById(targetParentId)
                if (targetFolder == null || !targetFolder.isFolder || targetFolder.isTrashed) {
                    error("Destination folder is unavailable")
                }
            }
            if (item.isFolder && targetParentId != null) {
                if (targetParentId == item.id || isDescendantFolder(targetParentId, item.id)) {
                    error("Can't move a folder into itself or a subfolder")
                }
            }
            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
            db.withTransaction {
                dao.upsert(
                    item.copy(
                        parentId = targetParentId,
                        syncStatus = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                if (isRemote) {
                    val payload = JSONObject().apply {
                        if (targetParentId == null) put("parentId", JSONObject.NULL) else put("parentId", targetParentId)
                    }.toString()
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = fileId,
                            fileName = item.name,
                            operationType = SyncOpType.MOVE.name,
                            payloadJson = payload
                        )
                    )
                }
            }
            if (isRemote) {
                enqueueRemoteSync(config)
            }
            Unit
        }
    }

    suspend fun batchAction(ids: List<String>, action: String, targetParentId: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val config = prefs.getConfig()
                assertWritable(config)
                val distinctIds = ids.distinct()
                if (distinctIds.isEmpty()) return@runCatching
                val now = System.currentTimeMillis()
                val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

                if (action == "move" && targetParentId != null) {
                    val targetFolder = dao.getById(targetParentId)
                    if (targetFolder == null || !targetFolder.isFolder || targetFolder.isTrashed) {
                        error("Destination folder is unavailable")
                    }
                }

                val affectedIds = mutableListOf<String>()
                val affectedNames = mutableMapOf<String, String>()
                val orderedIds = if (action == "restore") {
                    val idSet = distinctIds.toSet()
                    val selectedMap = distinctIds.mapNotNull { id -> dao.getById(id)?.let { id to it } }.toMap()
                    distinctIds.sortedBy { id ->
                        val item = selectedMap[id]
                        if (item?.parentId != null && item.parentId in idSet) 1 else 0
                    }
                } else {
                    distinctIds
                }

                db.withTransaction {
                    for (id in orderedIds) {
                        val item = dao.getById(id) ?: continue
                        when (action) {
                            "star" -> {
                                dao.upsert(item.copy(isStarred = true, updatedAt = now))
                                affectedIds += id
                                affectedNames[id] = item.name
                            }
                            "unstar" -> {
                                dao.upsert(item.copy(isStarred = false, updatedAt = now))
                                affectedIds += id
                                affectedNames[id] = item.name
                            }
                            "trash" -> {
                                setLocalTreeTrashed(id, trashed = true, now = now)
                                affectedIds += id
                                affectedNames[id] = item.name
                            }
                            "restore" -> {
                                setLocalTreeTrashed(id, trashed = false, now = now)
                                affectedIds += id
                                affectedNames[id] = item.name
                            }
                            "spam" -> {
                                setLocalTreeSpam(id, spam = true, now = now)
                                affectedIds += id
                                affectedNames[id] = item.name
                            }
                            "unspam" -> {
                                setLocalTreeSpam(id, spam = false, now = now)
                                affectedIds += id
                                affectedNames[id] = item.name
                            }
                            "move" -> {
                                if (!(item.isFolder && targetParentId != null && (targetParentId == item.id || isDescendantFolder(targetParentId, item.id)))) {
                                    dao.upsert(item.copy(parentId = targetParentId, updatedAt = now))
                                    affectedIds += id
                                    affectedNames[id] = item.name
                                }
                            }
                            "delete" -> {
                                affectedNames[id] = item.name
                                deleteLocalTree(id)
                                affectedIds += id
                            }
                        }
                    }
                }

                if (isRemote && affectedIds.isNotEmpty()) {
                    runCatching {
                        val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
                        api.batchAction(BatchFileRequest(ids = affectedIds, action = action, parentId = targetParentId))
                    }.onFailure {
                        db.withTransaction {
                            for (id in affectedIds) {
                                dao.getById(id)?.let { current ->
                                    dao.upsert(current.copy(syncStatus = SyncStatus.PENDING_MUTATION.name))
                                }
                                val opType = when (action) {
                                    "star", "unstar" -> SyncOpType.STAR
                                    "trash" -> SyncOpType.TRASH
                                    "restore" -> SyncOpType.RESTORE
                                    "spam" -> SyncOpType.SPAM
                                    "unspam" -> SyncOpType.UNSPAM
                                    "move" -> SyncOpType.MOVE
                                    "delete" -> SyncOpType.DELETE_FOREVER
                                    else -> null
                                } ?: continue
                                val payload = when (action) {
                                    "star" -> JSONObject().put("isStarred", true).toString()
                                    "unstar" -> JSONObject().put("isStarred", false).toString()
                                    "move" -> JSONObject().apply {
                                        if (targetParentId == null) put("parentId", JSONObject.NULL) else put("parentId", targetParentId)
                                    }.toString()
                                    else -> "{}"
                                }
                                dao.insertSyncOp(
                                    SyncOpEntity(
                                        fileId = id,
                                        fileName = affectedNames[id] ?: dao.getById(id)?.name ?: id,
                                        operationType = opType.name,
                                        payloadJson = payload
                                    )
                                )
                            }
                        }
                        enqueueRemoteSync(config)
                    }
                }
                Unit
            }
        }

    private suspend fun collectSubtreeIds(rootId: String): List<String> {
        val result = mutableListOf<String>()
        val queue = ArrayDeque<String>()
        val seen = mutableSetOf<String>()
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!seen.add(current)) continue
            result += current
            val children = dao.getChildrenSync(current)
            children.forEach { queue.add(it.id) }
        }
        return result
    }

    private suspend fun setLocalTreeTrashed(itemId: String, trashed: Boolean, now: Long) {
        val root = dao.getById(itemId) ?: return
        val isRemote = prefs.getConfig().let { it.activeMode == StorageMode.SELF_HOSTED && it.authToken.isNotBlank() }
        val status = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name

        if (trashed) {
            val ids = if (root.isFolder) collectSubtreeIds(itemId) else listOf(itemId)
            for (id in ids) {
                dao.getById(id)?.let { item ->
                    dao.upsert(
                        item.copy(
                            isTrashed = true,
                            trashedAt = item.trashedAt ?: now,
                            syncStatus = if (id == itemId) status else item.syncStatus,
                            updatedAt = now
                        )
                    )
                }
            }
        } else {
            val parentStillTrashed = root.parentId?.let { pid ->
                val p = dao.getById(pid)
                p == null || p.isTrashed || p.isSpam
            } ?: false
            dao.upsert(
                root.copy(
                    parentId = if (parentStillTrashed) null else root.parentId,
                    isTrashed = false,
                    trashedAt = null,
                    syncStatus = status,
                    updatedAt = now
                )
            )
            if (root.isFolder) {
                val descendants = collectSubtreeIds(itemId).drop(1)
                for (id in descendants) {
                    dao.getById(id)?.let { item ->
                        dao.upsert(item.copy(isTrashed = false, trashedAt = null, updatedAt = now))
                    }
                }
            }
        }
    }

    private suspend fun setLocalTreeSpam(itemId: String, spam: Boolean, now: Long) {
        val root = dao.getById(itemId) ?: return
        val isRemote = prefs.getConfig().let { it.activeMode == StorageMode.SELF_HOSTED && it.authToken.isNotBlank() }
        val status = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name

        if (spam) {
            val ids = if (root.isFolder) collectSubtreeIds(itemId) else listOf(itemId)
            for (id in ids) {
                dao.getById(id)?.let { item ->
                    dao.upsert(
                        item.copy(
                            isSpam = true,
                            spamAt = item.spamAt ?: now,
                            isTrashed = false,
                            trashedAt = null,
                            syncStatus = if (id == itemId) status else item.syncStatus,
                            updatedAt = now
                        )
                    )
                }
            }
        } else {
            val parentStillBlocked = root.parentId?.let { pid ->
                val p = dao.getById(pid)
                p == null || p.isTrashed || p.isSpam
            } ?: false
            dao.upsert(
                root.copy(
                    parentId = if (parentStillBlocked) null else root.parentId,
                    isSpam = false,
                    spamAt = null,
                    syncStatus = status,
                    updatedAt = now
                )
            )
            if (root.isFolder) {
                val descendants = collectSubtreeIds(itemId).drop(1)
                for (id in descendants) {
                    dao.getById(id)?.let { item ->
                        dao.upsert(item.copy(isSpam = false, spamAt = null, updatedAt = now))
                    }
                }
            }
        }
    }

    private suspend fun isDescendantFolder(candidateId: String, ancestorId: String): Boolean {
        var cursor: String? = candidateId
        val seen = mutableSetOf<String>()
        while (cursor != null) {
            if (cursor == ancestorId) return true
            if (!seen.add(cursor)) break
            cursor = dao.getById(cursor)?.parentId
        }
        return false
    }

    suspend fun toggleStar(fileId: String): Boolean? = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val item = dao.getById(fileId) ?: return@withContext null
        val nextStarred = !item.isStarred
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

        db.withTransaction {
            dao.upsert(
                item.copy(
                    isStarred = nextStarred,
                    syncStatus = if (isRemote) SyncStatus.PENDING_MUTATION.name else SyncStatus.SYNCED.name,
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (isRemote) {
                val payload = JSONObject().put("isStarred", nextStarred).toString()
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = fileId,
                        fileName = item.name,
                        operationType = SyncOpType.STAR.name,
                        payloadJson = payload
                    )
                )
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
        nextStarred
    }

    suspend fun moveToTrash(fileId: String): Boolean = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val item = dao.getById(fileId) ?: return@withContext false
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
        val now = System.currentTimeMillis()

        db.withTransaction {
            setLocalTreeTrashed(fileId, trashed = true, now = now)
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = fileId,
                        fileName = item.name,
                        operationType = SyncOpType.TRASH.name
                    )
                )
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
        true
    }

    data class TrashRestoreResult(
        val restored: Boolean,
        val restoredToRootFallback: Boolean = false,
        val itemName: String = ""
    )

    data class BatchRestoreResult(
        val restoredCount: Int,
        val restoredToRootCount: Int
    )

    suspend fun batchRestoreFromTrashDetailed(ids: List<String>): Result<BatchRestoreResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val distinctIds = ids.distinct()
                if (distinctIds.isEmpty()) return@runCatching BatchRestoreResult(0, 0)
                val idSet = distinctIds.toSet()
                val itemsById = distinctIds.mapNotNull { id -> dao.getById(id)?.let { id to it } }.toMap()
                val roots = distinctIds.filter { id ->
                    val parentId = itemsById[id]?.parentId
                    parentId == null || parentId !in idSet
                }
                val fallbackCount = roots.count { id ->
                    val parentId = itemsById[id]?.parentId
                    parentId != null && run {
                        val p = dao.getById(parentId)
                        p == null || p.isTrashed || p.isSpam
                    }
                }
                batchAction(distinctIds, "restore").getOrThrow()
                BatchRestoreResult(
                    restoredCount = itemsById.size,
                    restoredToRootCount = fallbackCount
                )
            }
        }

    suspend fun restoreFromTrash(fileId: String): Boolean =
        restoreFromTrashDetailed(fileId).restored

    suspend fun restoreFromTrashDetailed(fileId: String): TrashRestoreResult = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val item = dao.getById(fileId) ?: return@withContext TrashRestoreResult(restored = false)
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
        val originalParentId = item.parentId
        val parentUnavailable = originalParentId != null && run {
            val parent = dao.getById(originalParentId)
            parent == null || parent.isTrashed || parent.isSpam
        }

        db.withTransaction {
            setLocalTreeTrashed(fileId, trashed = false, now = System.currentTimeMillis())
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = fileId,
                        fileName = item.name,
                        operationType = SyncOpType.RESTORE.name
                    )
                )
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
        TrashRestoreResult(
            restored = true,
            restoredToRootFallback = parentUnavailable,
            itemName = item.name
        )
    }

    suspend fun restoreAllFromTrash(): Int = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val trashed = dao.getAllFilesSnapshot().filter { it.isTrashed }
        if (trashed.isEmpty()) return@withContext 0
        val trashedIds = trashed.map { it.id }.toSet()
        // Restore top-level trashed roots first so nested children keep their parent folder relationship
        val roots = trashed.filter { it.parentId == null || it.parentId !in trashedIds }
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
        val now = System.currentTimeMillis()

        db.withTransaction {
            roots.forEach { item ->
                setLocalTreeTrashed(item.id, trashed = false, now = now)
                if (isRemote) {
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = item.id,
                            fileName = item.name,
                            operationType = SyncOpType.RESTORE.name
                        )
                    )
                }
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
        trashed.size
    }

    suspend fun deleteForever(fileId: String) = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val item = dao.getById(fileId) ?: return@withContext
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

        db.withTransaction {
            deleteLocalTree(item.id)
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = fileId,
                        fileName = item.name,
                        operationType = SyncOpType.DELETE_FOREVER.name
                    )
                )
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
    }

    private suspend fun deleteLocalTree(id: String) {
        val item = dao.getById(id) ?: return
        if (item.isFolder) {
            val children = dao.getChildrenSync(id)
            children.forEach { deleteLocalTree(it.id) }
        } else {
            item.localCachePath?.let { path ->
                runCatching { File(path).delete() }
            }
            dao.getFileVersions(id).forEach { ver ->
                ver.localSnapshotPath?.let { p -> runCatching { File(p).delete() } }
            }
            dao.deleteVersionsForFile(id)
            cacheDao.deleteByFileId(id)
        }
        dao.deleteSyncOpsForFile(id)
        dao.deleteById(id)
    }

    suspend fun markAsSpam(fileId: String): Boolean = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val item = dao.getById(fileId) ?: return@withContext false
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
        val now = System.currentTimeMillis()

        db.withTransaction {
            setLocalTreeSpam(fileId, spam = true, now = now)
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = fileId,
                        fileName = item.name,
                        operationType = SyncOpType.SPAM.name
                    )
                )
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
        true
    }

    suspend fun removeFromSpam(fileId: String): Boolean = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        val item = dao.getById(fileId) ?: return@withContext false
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

        db.withTransaction {
            setLocalTreeSpam(fileId, spam = false, now = System.currentTimeMillis())
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = fileId,
                        fileName = item.name,
                        operationType = SyncOpType.UNSPAM.name
                    )
                )
            }
        }
        if (isRemote) {
            enqueueRemoteSync(config)
        }
        true
    }

    suspend fun emptySpam() = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        db.withTransaction {
            val snapshot = dao.getAllFilesSnapshot().filter { it.isSpam }
            snapshot.forEach { deleteLocalTree(it.id) }
        }
        if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
            runCatching {
                DriveApiClientFactory.create(config.serverUrl, config.authToken, context).emptySpam()
            }
        }
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        assertWritable(config)
        db.withTransaction {
            val snapshot = dao.getAllFilesSnapshot().filter { it.isTrashed }
            snapshot.forEach { deleteLocalTree(it.id) }
        }
        if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
            runCatching {
                DriveApiClientFactory.create(config.serverUrl, config.authToken, context).emptyTrash()
            }
        }
    }

    suspend fun toggleOfflinePin(fileId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val item = dao.getById(fileId) ?: error("Item not found")
            if (item.isFolder) error("Folders can't be pinned offline directly")
            val config = prefs.getConfig()
            val nextPinned = !item.isOfflinePinned
            var cachedPath = item.localCachePath
            val now = System.currentTimeMillis()

            if (nextPinned) {
                val existingEntry = cacheDao.getByFileId(fileId)
                val existingFile = cachedPath?.takeIf { it.isNotBlank() }?.let { File(it) }
                    ?: existingEntry?.localPath?.takeIf { it.isNotBlank() }?.let { File(it) }

                if (existingFile != null && existingFile.exists()) {
                    cachedPath = existingFile.absolutePath
                    cacheDao.upsert(
                        CachedFileEntity(
                            fileId = item.id,
                            localPath = existingFile.absolutePath,
                            mimeType = item.mimeType,
                            sizeBytes = existingFile.length(),
                            sha256 = existingEntry?.sha256 ?: OfflineCacheWorker.sha256OfFile(existingFile),
                            cachedVersion = existingEntry?.cachedVersion ?: item.remoteVersion,
                            isPinned = true,
                            status = if (config.activeMode == StorageMode.SELF_HOSTED &&
                                existingEntry != null &&
                                existingEntry.cachedVersion < item.remoteVersion
                            ) OfflineCacheStatus.STALE.name else OfflineCacheStatus.CACHED.name,
                            downloadedAt = existingEntry?.downloadedAt?.takeIf { it > 0L } ?: now,
                            lastAccessedAt = now
                        )
                    )
                } else {
                    val downloadResult = runCatching { downloadToVaultCache(item) }
                    if (downloadResult.isSuccess) {
                        val downloaded = downloadResult.getOrThrow()
                        cachedPath = downloaded.absolutePath
                        cacheDao.upsert(
                            CachedFileEntity(
                                fileId = item.id,
                                localPath = downloaded.absolutePath,
                                mimeType = item.mimeType,
                                sizeBytes = downloaded.length(),
                                sha256 = OfflineCacheWorker.sha256OfFile(downloaded),
                                cachedVersion = item.remoteVersion,
                                isPinned = true,
                                status = OfflineCacheStatus.CACHED.name,
                                downloadedAt = now,
                                lastAccessedAt = now
                            )
                        )
                    } else if (config.activeMode == StorageMode.SELF_HOSTED) {
                        // Offline right now: persist the pin and queue a WorkManager download for when network returns
                        cacheDao.upsert(
                            CachedFileEntity(
                                fileId = item.id,
                                localPath = "",
                                mimeType = item.mimeType,
                                sizeBytes = item.sizeBytes,
                                cachedVersion = item.remoteVersion,
                                isPinned = true,
                                status = OfflineCacheStatus.QUEUED.name,
                                lastError = downloadResult.exceptionOrNull()?.message,
                                lastAccessedAt = now
                            )
                        )
                        DriveSyncScheduler.enqueueOfflineCacheRefresh(
                            context = context,
                            wifiOnly = config.syncNetworkPolicy == SyncNetworkPolicy.WIFI_ONLY
                        )
                    } else {
                        throw downloadResult.exceptionOrNull() ?: error("Local file is missing from vault cache")
                    }
                }
            } else if (config.activeMode == StorageMode.SELF_HOSTED) {
                cachedPath?.let { runCatching { File(it).delete() } }
                cacheDao.getByFileId(fileId)?.localPath?.takeIf { it.isNotBlank() }?.let {
                    runCatching { File(it).delete() }
                }
                cacheDao.deleteByFileId(fileId)
                cachedPath = null
            } else {
                cacheDao.getByFileId(fileId)?.let { entry ->
                    cacheDao.upsert(entry.copy(isPinned = false, lastAccessedAt = now))
                }
            }

            dao.upsert(
                item.copy(
                    isOfflinePinned = nextPinned,
                    localCachePath = cachedPath,
                    lastAccessedAt = now
                )
            )
            nextPinned
        }
    }

    suspend fun ensureCachedFile(item: FileItemEntity, forceOriginal: Boolean = false): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val cacheEntry = cacheDao.getByFileId(item.id)
                val candidatePath = item.localCachePath?.takeIf { it.isNotBlank() }
                    ?: cacheEntry?.localPath?.takeIf { it.isNotBlank() }
                val existing = candidatePath?.let { File(it) }
                val config = prefs.getConfig()

                if (existing != null && existing.exists()) {
                    dao.touchLastAccessed(item.id, now)
                    if (cacheEntry != null) {
                        cacheDao.touchLastAccessed(item.id, now)
                        if (config.activeMode == StorageMode.SELF_HOSTED &&
                            cacheEntry.status == OfflineCacheStatus.STALE.name &&
                            NetworkQualityManager.currentNetworkStatus(context).isConnected
                        ) {
                            DriveSyncScheduler.enqueueOfflineCacheRefresh(
                                context = context,
                                wifiOnly = config.syncNetworkPolicy == SyncNetworkPolicy.WIFI_ONLY
                            )
                        }
                    } else {
                        cacheDao.upsert(
                            CachedFileEntity(
                                fileId = item.id,
                                localPath = existing.absolutePath,
                                mimeType = item.mimeType,
                                sizeBytes = existing.length(),
                                sha256 = OfflineCacheWorker.sha256OfFile(existing),
                                cachedVersion = item.remoteVersion,
                                isPinned = item.isOfflinePinned,
                                status = OfflineCacheStatus.CACHED.name,
                                downloadedAt = item.updatedAt,
                                lastAccessedAt = now
                            )
                        )
                    }
                    return@runCatching existing
                }

                val quality = if (forceOriginal) DownloadQuality.ORIGINAL else effectiveDownloadQuality(config)
                val downloaded = downloadToVaultCache(item, forceOriginal = forceOriginal)
                if (forceOriginal || quality == DownloadQuality.ORIGINAL) {
                    cacheDao.upsert(
                        CachedFileEntity(
                            fileId = item.id,
                            localPath = downloaded.absolutePath,
                            mimeType = item.mimeType,
                            sizeBytes = downloaded.length(),
                            sha256 = OfflineCacheWorker.sha256OfFile(downloaded),
                            cachedVersion = item.remoteVersion,
                            isPinned = item.isOfflinePinned,
                            status = OfflineCacheStatus.CACHED.name,
                            downloadedAt = now,
                            lastAccessedAt = now
                        )
                    )
                    dao.upsert(
                        item.copy(
                            localCachePath = downloaded.absolutePath,
                            lastAccessedAt = now
                        )
                    )
                    enforceLruCacheLimit()
                }
                downloaded
            }
        }

    private suspend fun downloadToVaultCache(item: FileItemEntity, forceOriginal: Boolean = false): File {
        val config = prefs.getConfig()
        if (config.activeMode != StorageMode.SELF_HOSTED || config.authToken.isBlank()) {
            error("Local file is missing from vault cache")
        }
        val quality = if (forceOriginal) DownloadQuality.ORIGINAL else effectiveDownloadQuality(config)
        val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
        val response = api.downloadFile(
            id = item.id,
            quality = quality.apiValue,
            maxDim = quality.maxDimensionPx
        )
        if (!response.isSuccessful) {
            error("Download failed (${response.code()})")
        }
        val body = response.body() ?: error("Empty download response")
        val targetDir = if (quality == DownloadQuality.ORIGINAL) {
            vaultDir
        } else {
            File(context.cacheDir, "adaptive_previews").apply { mkdirs() }
        }
        val destFile = if (quality == DownloadQuality.ORIGINAL) {
            File(targetDir, item.id)
        } else {
            File(targetDir, "${item.id}_${quality.apiValue}")
        }
        val tempFile = File(targetDir, "${destFile.name}.tmp")
        try {
            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            if (destFile.exists()) {
                destFile.delete()
            }
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            throw e
        }
        return maybeDownscaleAdaptiveImage(destFile, item.mimeType, quality, item.id)
    }

    private fun maybeDownscaleAdaptiveImage(
        source: File,
        mimeType: String,
        quality: DownloadQuality,
        idSeed: String
    ): File {
        val maxDim = quality.maxDimensionPx ?: return source
        val isCompressible = mimeType == "image/jpeg" || mimeType == "image/png" || mimeType == "image/webp"
        if (!isCompressible) return source
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching source
            if (maxOf(bounds.outWidth, bounds.outHeight) <= maxDim) return@runCatching source

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                source.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize }
            ) ?: return@runCatching source
            val longest = maxOf(decoded.width, decoded.height)
            val scaled = if (longest > maxDim) {
                val ratio = maxDim.toFloat() / longest.toFloat()
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }
            val outDir = File(context.cacheDir, "adaptive_previews").apply { mkdirs() }
            val usePng = mimeType == "image/png" && scaled.hasAlpha()
            val ext = if (usePng) "png" else "jpg"
            val outFile = File(outDir, "${idSeed}_${quality.apiValue}.$ext")
            FileOutputStream(outFile).use { out ->
                scaled.compress(
                    if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                    quality.jpegQuality,
                    out
                )
            }
            scaled.recycle()
            if (source.absolutePath != outFile.absolutePath && source.parentFile?.name == "adaptive_previews") {
                runCatching { source.delete() }
            }
            outFile
        }.getOrDefault(source)
    }

    suspend fun createPublicShareLink(
        fileId: String,
        expiresInHours: Int?,
        password: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            if (config.activeMode != StorageMode.SELF_HOSTED || config.authToken.isBlank()) {
                error("Sign in to PocketDrive to create public web share links.")
            }
            val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
            val cleanPassword = password?.trim()?.takeIf { it.isNotEmpty() }
            val share = api.createShare(
                CreateShareRequest(
                    fileId = fileId,
                    expiresInHours = expiresInHours,
                    password = cleanPassword
                )
            )
            var itemName = "Item"
            dao.getById(fileId)?.let { item ->
                itemName = item.name
                dao.upsert(
                    item.copy(
                        shareToken = share.token,
                        shareUrl = share.publicUrl
                    )
                )
            }
            DriveNotificationHelper.notifySharingEvent(context, config, "Public link ready for $itemName")
            share.publicUrl
        }
    }

    suspend fun revokePublicShareLink(fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
                val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
                api.revokeShare(fileId)
            }
            dao.getById(fileId)?.let { item ->
                dao.upsert(item.copy(shareToken = null, shareUrl = null))
            }
            Unit
        }
    }

    suspend fun exportItemToUri(item: FileItemEntity, destUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val file = ensureCachedFile(item, forceOriginal = true).getOrThrow()
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Unable to open export destination")
            Unit
        }
    }

    data class BatchDownloadResult(
        val savedCount: Int,
        val skippedFolderCount: Int,
        val failedCount: Int,
        val lastError: String? = null
    )

    data class BatchDownloadProgressUpdate(
        val completedCount: Int,
        val totalCount: Int,
        val failedCount: Int,
        val skippedFolderCount: Int,
        val currentFileName: String?,
        val bytesTransferred: Long,
        val totalBytes: Long,
        val activeFileId: String?,
        val activeFileFraction: Float
    )

    suspend fun batchDownloadToDownloads(
        items: List<FileItemEntity>,
        onProgress: ((BatchDownloadProgressUpdate) -> Unit)? = null
    ): Result<BatchDownloadResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                var savedCount = 0
                var skippedFolderCount = 0
                var failedCount = 0
                var lastError: String? = null
                val usedNames = mutableSetOf<String>()
                val distinctItems = items.distinctBy { it.id }
                val totalCount = distinctItems.count { !it.isFolder }.coerceAtLeast(0)
                val totalBytes = distinctItems.filter { !it.isFolder }.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                var cumulativeBytes = 0L

                onProgress?.invoke(
                    BatchDownloadProgressUpdate(
                        completedCount = 0,
                        totalCount = totalCount,
                        failedCount = 0,
                        skippedFolderCount = 0,
                        currentFileName = distinctItems.firstOrNull { !it.isFolder }?.name,
                        bytesTransferred = 0L,
                        totalBytes = totalBytes,
                        activeFileId = distinctItems.firstOrNull { !it.isFolder }?.id,
                        activeFileFraction = 0f
                    )
                )

                for (rawItem in distinctItems) {
                    val target = if (rawItem.isShortcut) {
                        resolveShortcutTarget(rawItem)
                    } else {
                        rawItem
                    }
                    if (target == null || target.isFolder) {
                        skippedFolderCount++
                        continue
                    }

                    onProgress?.invoke(
                        BatchDownloadProgressUpdate(
                            completedCount = savedCount,
                            totalCount = totalCount,
                            failedCount = failedCount,
                            skippedFolderCount = skippedFolderCount,
                            currentFileName = target.name,
                            bytesTransferred = cumulativeBytes,
                            totalBytes = totalBytes,
                            activeFileId = rawItem.id,
                            activeFileFraction = 0.05f
                        )
                    )

                    var copiedForFile = 0L
                    val downloadResult = runCatching {
                        val sourceFile = ensureCachedFile(target, forceOriginal = true).getOrThrow()
                        val fileLength = sourceFile.length().coerceAtLeast(target.sizeBytes.coerceAtLeast(1L))
                        val uniqueName = makeUniqueFileName(target.name, usedNames)
                        val mimeType = target.mimeType.ifBlank { "application/octet-stream" }

                        val copyWithProgress: (java.io.InputStream, java.io.OutputStream) -> Unit = { input, out ->
                            val buffer = ByteArray(16 * 1024)
                            var lastEmit = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                copiedForFile += read
                                if (onProgress != null && (copiedForFile - lastEmit >= 32 * 1024L || copiedForFile >= fileLength)) {
                                    val fraction = (copiedForFile.toFloat() / fileLength.toFloat()).coerceIn(0f, 1f)
                                    onProgress(
                                        BatchDownloadProgressUpdate(
                                            completedCount = savedCount,
                                            totalCount = totalCount,
                                            failedCount = failedCount,
                                            skippedFolderCount = skippedFolderCount,
                                            currentFileName = target.name,
                                            bytesTransferred = (cumulativeBytes + copiedForFile).coerceAtMost(
                                                totalBytes.coerceAtLeast(cumulativeBytes + copiedForFile)
                                            ),
                                            totalBytes = totalBytes.coerceAtLeast(cumulativeBytes + copiedForFile),
                                            activeFileId = rawItem.id,
                                            activeFileFraction = fraction
                                        )
                                    )
                                    lastEmit = copiedForFile
                                }
                            }
                            out.flush()
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val values = ContentValues().apply {
                                put(MediaStore.Downloads.DISPLAY_NAME, uniqueName)
                                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PocketDrive")
                            }
                            val insertedUri = context.contentResolver.insert(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                values
                            ) ?: error("Unable to create Downloads entry for $uniqueName")
                            try {
                                context.contentResolver.openOutputStream(insertedUri)?.use { out ->
                                    sourceFile.inputStream().use { input -> copyWithProgress(input, out) }
                                } ?: error("Unable to write $uniqueName to Downloads")
                            } catch (e: Exception) {
                                runCatching { context.contentResolver.delete(insertedUri, null, null) }
                                throw e
                            }
                        } else {
                            val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
                            val dest = File(dir, uniqueName)
                            sourceFile.inputStream().use { input ->
                                FileOutputStream(dest).use { out -> copyWithProgress(input, out) }
                            }
                        }
                    }

                    cumulativeBytes += if (copiedForFile > 0L) copiedForFile else target.sizeBytes.coerceAtLeast(0L)
                    if (downloadResult.isSuccess) {
                        savedCount++
                    } else {
                        failedCount++
                        lastError = downloadResult.exceptionOrNull()?.message
                    }
                    onProgress?.invoke(
                        BatchDownloadProgressUpdate(
                            completedCount = savedCount,
                            totalCount = totalCount,
                            failedCount = failedCount,
                            skippedFolderCount = skippedFolderCount,
                            currentFileName = target.name,
                            bytesTransferred = cumulativeBytes,
                            totalBytes = totalBytes.coerceAtLeast(cumulativeBytes),
                            activeFileId = rawItem.id,
                            activeFileFraction = 1f
                        )
                    )
                }

                BatchDownloadResult(
                    savedCount = savedCount,
                    skippedFolderCount = skippedFolderCount,
                    failedCount = failedCount,
                    lastError = lastError
                )
            }
        }

    private fun makeUniqueFileName(rawName: String, usedNames: MutableSet<String>): String {
        val clean = sanitizeFileName(rawName).ifBlank { "file" }
        if (usedNames.add(clean.lowercase())) return clean
        val dotIdx = clean.lastIndexOf('.')
        val base = if (dotIdx > 0) clean.substring(0, dotIdx) else clean
        val ext = if (dotIdx > 0) clean.substring(dotIdx) else ""
        var counter = 1
        while (true) {
            val candidate = "$base ($counter)$ext"
            if (usedNames.add(candidate.lowercase())) return candidate
            counter++
        }
    }

    suspend fun prepareFileForSharing(item: FileItemEntity): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cached = ensureCachedFile(item).getOrThrow()
            val quality = prefs.getConfig().shareQuality
            val maxDim = quality.maxDimensionPx ?: return@runCatching cached
            val isCompressibleImage = item.mimeType == "image/jpeg" ||
                item.mimeType == "image/png" ||
                item.mimeType == "image/webp"
            if (!isCompressibleImage) return@runCatching cached

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(cached.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching cached

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(cached.absolutePath, decodeOpts) ?: return@runCatching cached
            val longest = maxOf(decoded.width, decoded.height)
            val scaled = if (longest > maxDim) {
                val ratio = maxDim.toFloat() / longest.toFloat()
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val exportsDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
            val usePng = item.mimeType == "image/png" && scaled.hasAlpha()
            val ext = if (usePng) "png" else "jpg"
            val outFile = File(exportsDir, "${item.id}_${quality.name.lowercase()}.$ext")
            FileOutputStream(outFile).use { out ->
                val format = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                scaled.compress(format, quality.jpegQuality, out)
            }
            scaled.recycle()
            outFile
        }
    }

    suspend fun releaseLocalStorageCache(): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            var freedBytes = 0L

            if (config.activeMode == StorageMode.SELF_HOSTED) {
                val pendingFileIds = dao.getPendingSyncOps().map { it.fileId }.toSet()
                val snapshot = dao.getAllFilesSnapshot()
                val updatedEntities = mutableListOf<FileItemEntity>()
                for (item in snapshot) {
                    val isSafeSyncedCopy = item.syncStatus == SyncStatus.SYNCED.name && item.id !in pendingFileIds
                    val cachePath = item.localCachePath
                    if (!item.isFolder && isSafeSyncedCopy && cachePath != null) {
                        val file = File(cachePath)
                        if (file.exists()) {
                            freedBytes += file.length()
                            runCatching { file.delete() }
                        }
                        updatedEntities += item.copy(localCachePath = null, isOfflinePinned = false)
                    }
                }
                if (updatedEntities.isNotEmpty()) {
                    db.withTransaction {
                        dao.upsertAll(updatedEntities)
                        updatedEntities.forEach { cacheDao.deleteByFileId(it.id) }
                    }
                }
            }

            listOf(
                File(context.cacheDir, "guest_shares"),
                File(context.cacheDir, "shared_exports"),
                File(context.cacheDir, "adaptive_previews")
            ).forEach { dir ->
                if (dir.exists()) {
                    dir.walkBottomUp().forEach { entry ->
                        if (entry.isFile) {
                            freedBytes += entry.length()
                            runCatching { entry.delete() }
                        }
                    }
                }
            }

            val cachedZip = File(context.cacheDir, "pocketdrive-server.zip")
            if (cachedZip.exists()) {
                freedBytes += cachedZip.length()
                runCatching { cachedZip.delete() }
            }

            if (freedBytes > 0L) {
                DriveNotificationHelper.notifyStorageEvent(
                    context = context,
                    config = config,
                    summary = "Released local cache to free storage"
                )
            }
            freedBytes
        }
    }

    fun createBrowserAuthSession(rawUrl: String = BackendConfig.baseUrl): PendingBrowserAuth {
        val random = SecureRandom()
        val verifierBytes = ByteArray(32).also { random.nextBytes(it) }
        val stateBytes = ByteArray(16).also { random.nextBytes(it) }
        val codeVerifier = Base64.encodeToString(
            verifierBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val state = Base64.encodeToString(
            stateBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val challengeBytes = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = Base64.encodeToString(
            challengeBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val normalized = DriveApiClientFactory.normalizeBaseUrl(rawUrl).trimEnd('/')
        val authUrl = Uri.parse("$normalized/auth/app").buildUpon()
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("mode", "register")
            .build()
            .toString()
        return PendingBrowserAuth(
            state = state,
            codeVerifier = codeVerifier,
            codeChallenge = codeChallenge,
            authUrl = authUrl
        )
    }

    suspend fun connectWithCredentials(
        rawUrl: String = BackendConfig.baseUrl,
        username: String,
        password: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val previousConfig = prefs.getConfig()
            val normalizedUrl = DriveApiClientFactory.normalizeBaseUrl(rawUrl).trimEnd('/')
            val api = DriveApiClientFactory.create(normalizedUrl, context = context)
            val health = api.health()
            if (!health.ok) error("PocketDrive is temporarily unavailable")

            val identifier = username.trim()
            require(identifier.isNotEmpty()) { "Enter your email or username" }
            require(password.isNotEmpty()) { "Enter your password" }
            val isEmail = identifier.contains("@")
            val request = AuthRequest(
                password = password,
                username = identifier.takeIf { !isEmail },
                email = identifier.takeIf { isEmail }
            )
            val auth = api.login(request)

            persistAuthenticatedSession(previousConfig, normalizedUrl, auth)
            Unit
        }
    }

    suspend fun completeBrowserAuth(
        code: String,
        state: String,
        expected: PendingBrowserAuth?,
        rawUrl: String = BackendConfig.baseUrl
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(expected != null) { "Browser sign-in session expired. Please try again." }
            require(System.currentTimeMillis() - expected.createdAtMs <= 10 * 60 * 1000L) {
                "Browser sign-in session expired. Please try again."
            }
            require(state.isNotBlank() && state == expected.state) {
                "Sign-in verification failed. Please try again."
            }
            require(code.isNotBlank()) { "Missing sign-in code." }

            val previousConfig = prefs.getConfig()
            val normalizedUrl = DriveApiClientFactory.normalizeBaseUrl(rawUrl).trimEnd('/')
            val api = DriveApiClientFactory.create(normalizedUrl, context = context)
            val auth = api.exchangeAppChallenge(
                AppChallengeExchangeRequest(
                    code = code.trim(),
                    codeVerifier = expected.codeVerifier,
                    state = state.trim()
                )
            )
            persistAuthenticatedSession(previousConfig, normalizedUrl, auth)
            Unit
        }
    }

    suspend fun signInWithCode(
        code: String,
        rawUrl: String = BackendConfig.baseUrl
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = code.trim()
            require(cleaned.length >= 6) { "Enter the one-time sign-in code from PocketDrive Web" }
            val previousConfig = prefs.getConfig()
            val normalizedUrl = DriveApiClientFactory.normalizeBaseUrl(rawUrl).trimEnd('/')
            val api = DriveApiClientFactory.create(normalizedUrl, context = context)
            val auth = api.exchangePairCode(PairExchangeRequest(cleaned))
            persistAuthenticatedSession(previousConfig, normalizedUrl, auth)
            Unit
        }
    }

    suspend fun connectWithQrPayload(rawQrText: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawQrText.trim()
            val previousConfig = prefs.getConfig()
            val adapter = DriveApiClientFactory.moshi.adapter(QrPairPayload::class.java)
            val parsed = runCatching { adapter.fromJson(trimmed) }.getOrNull()
            val targetUrl: String
            val pairCode: String
            if (parsed != null && parsed.type == "pocketdrive_pair" && parsed.pairCode.isNotBlank()) {
                targetUrl = parsed.url.ifBlank { BackendConfig.baseUrl }
                pairCode = parsed.pairCode
            } else {
                error("QR code is not a PocketDrive sign-in code")
            }
            val normalizedUrl = DriveApiClientFactory.normalizeBaseUrl(targetUrl).trimEnd('/')
            val api = DriveApiClientFactory.create(normalizedUrl, context = context)
            val auth = api.exchangePairCode(PairExchangeRequest(pairCode))
            persistAuthenticatedSession(previousConfig, normalizedUrl, auth)
            Unit
        }
    }

    private suspend fun persistAuthenticatedSession(
        previousConfig: ServerConfig,
        normalizedUrl: String,
        auth: com.lateinlabs.pocketdrive.data.remote.AuthResponse
    ) {
        val shouldPreserveLocal = previousConfig.activeMode == StorageMode.LOCAL_VAULT &&
            previousConfig.savedAccounts.isEmpty()
        val isSameAccount = previousConfig.activeMode == StorageMode.SELF_HOSTED &&
            previousConfig.serverUrl == normalizedUrl &&
            previousConfig.username.equals(auth.user.resolvedUsername, ignoreCase = true)

        if (!shouldPreserveLocal && !isSameAccount) {
            clearWorkspaceForAccountSwitch()
        }

        prefs.saveServerSession(
            serverUrl = normalizedUrl,
            username = auth.user.resolvedUsername,
            displayName = auth.user.resolvedDisplayName,
            authToken = auth.token,
            role = auth.user.role
        )
        if (shouldPreserveLocal) {
            queueExistingLocalFilesForUpload()
        }
        DriveSyncScheduler.enqueueSync(context, requireNetwork = false)
    }

    suspend fun switchSavedAccount(account: SavedAccount): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val current = prefs.getConfig()
            val isSame = current.activeMode == StorageMode.SELF_HOSTED &&
                current.serverUrl == account.serverUrl &&
                current.username.equals(account.username, ignoreCase = true)
            if (!isSame) {
                clearWorkspaceForAccountSwitch()
            }
            prefs.activateSavedAccount(account)
            DriveSyncScheduler.enqueueSync(context, requireNetwork = false)
            Unit
        }
    }

    suspend fun removeSavedAccount(account: SavedAccount) = withContext(Dispatchers.IO) {
        val current = prefs.getConfig()
        val isRemovingActive = current.activeMode == StorageMode.SELF_HOSTED &&
            current.serverUrl == account.serverUrl &&
            current.username.equals(account.username, ignoreCase = true)
        if (isRemovingActive) {
            disconnectServer()
        } else {
            prefs.removeSavedAccount(account.serverUrl, account.username)
        }
    }

    suspend fun updateDisplayName(newDisplayName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = newDisplayName.trim().take(64)
            require(cleaned.length >= 2) { "Display name must be at least 2 characters" }
            val config = prefs.getConfig()
            if (config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()) {
                val api = DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
                val updated = api.updateProfile(UpdateProfileRequest(displayName = cleaned))
                prefs.updateActiveDisplayName(updated.resolvedDisplayName)
                updated.resolvedDisplayName
            } else {
                prefs.updateActiveDisplayName(cleaned)
                cleaned
            }
        }
    }

    private suspend fun clearWorkspaceForAccountSwitch() {
        val cachedFiles = mutableListOf<File>()
        db.withTransaction {
            dao.clearAllSyncOps()
            dao.getAllFilesSnapshot().forEach { item ->
                item.localCachePath?.let { path -> cachedFiles += File(path) }
            }
            cacheDao.getAllSnapshot().forEach { entry ->
                entry.localPath.takeIf { it.isNotBlank() }?.let { path -> cachedFiles += File(path) }
            }
            cacheDao.clearAll()
            dao.clearAllFiles()
        }
        DriveSyncScheduler.cancelOfflineCacheWork(context)
        cachedFiles.forEach { file -> runCatching { file.delete() } }
    }

    private suspend fun queueExistingLocalFilesForUpload() {
        val existingOps = dao.getPendingSyncOps().map { it.fileId }.toSet()
        val locals = dao.getAllFilesSnapshot().filter { !it.isTrashed }
        for (item in locals) {
            if (item.id in existingOps) continue
            if (item.isFolder) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = item.id,
                        fileName = item.name,
                        operationType = SyncOpType.CREATE_FOLDER.name
                    )
                )
            } else if (item.localCachePath != null && File(item.localCachePath).exists()) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = item.id,
                        fileName = item.name,
                        operationType = SyncOpType.UPLOAD.name
                    )
                )
            }
        }
    }

    suspend fun switchToLocalVault() = withContext(Dispatchers.IO) {
        db.withTransaction {
            dao.clearAllSyncOps()
            val allItems = dao.getAllFilesSnapshot()
            for (item in allItems) {
                val hasLocalFile = item.localCachePath?.let { File(it).exists() } == true
                if (!item.isFolder && !hasLocalFile) {
                    dao.deleteById(item.id)
                    cacheDao.deleteByFileId(item.id)
                } else {
                    dao.upsert(
                        item.copy(
                            syncStatus = SyncStatus.SYNCED.name,
                            shareToken = null,
                            shareUrl = null
                        )
                    )
                }
            }
        }
        DriveSyncScheduler.cancelOfflineCacheWork(context)
        prefs.switchToLocalVault()
    }

    suspend fun disconnectServer() = withContext(Dispatchers.IO) {
        val currentConfig = prefs.getConfig()
        if (currentConfig.activeMode == StorageMode.SELF_HOSTED && currentConfig.authToken.isNotBlank() && currentConfig.serverUrl.isNotBlank()) {
            runCatching {
                DriveApiClientFactory.create(currentConfig.serverUrl, currentConfig.authToken, context).logout()
            }
        }
        db.withTransaction {
            dao.clearAllSyncOps()
            val allItems = dao.getAllFilesSnapshot()
            for (item in allItems) {
                val hasLocalFile = item.localCachePath?.let { File(it).exists() } == true
                if (!item.isFolder && !hasLocalFile) {
                    dao.deleteById(item.id)
                    cacheDao.deleteByFileId(item.id)
                } else {
                    dao.upsert(
                        item.copy(
                            syncStatus = SyncStatus.SYNCED.name,
                            shareToken = null,
                            shareUrl = null
                        )
                    )
                }
            }
        }
        DriveSyncScheduler.cancelOfflineCacheWork(context)
        prefs.disconnectServer(removeCurrentAccount = true)
    }

    // Guest Public Share operations (strictly unauthenticated)
    suspend fun fetchPublicShare(
        baseUrl: String,
        token: String,
        folderId: String? = null,
        sharePassword: String? = null
    ): Result<PublicShareInfoResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val api = DriveApiClientFactory.create(baseUrl, authToken = "", context = context)
            api.getPublicShareInfo(
                token = token,
                folderId = folderId,
                sharePassword = sharePassword?.takeIf { it.isNotEmpty() }
            )
        }
    }

    suspend fun downloadPublicShareToTempFile(
        baseUrl: String,
        token: String,
        item: PublicShareItemDto,
        forceOriginal: Boolean = false,
        sharePassword: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            val quality = if (forceOriginal) DownloadQuality.ORIGINAL else effectiveDownloadQuality(config)
            val api = DriveApiClientFactory.create(baseUrl, authToken = "", context = context)
            val response = api.downloadPublicShare(
                token = token,
                fileId = item.id,
                download = "1",
                quality = quality.apiValue,
                maxDim = quality.maxDimensionPx,
                sharePassword = sharePassword?.takeIf { it.isNotEmpty() }
            )
            if (!response.isSuccessful) {
                error("Public download failed (${response.code()})")
            }
            val body = response.body() ?: error("Empty download response")
            val guestDir = File(context.cacheDir, "guest_shares").apply { mkdirs() }
            val destFile = File(guestDir, "${item.id}_${quality.apiValue}_${sanitizeFileName(item.name)}")
            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            maybeDownscaleAdaptiveImage(destFile, item.mimeType, quality, "guest_${item.id}")
        }
    }

    suspend fun savePublicShareItemToVault(
        baseUrl: String,
        token: String,
        item: PublicShareItemDto
    ): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val tempFile = downloadPublicShareToTempFile(baseUrl, token, item).getOrThrow()
            val newId = UUID.randomUUID().toString()
            val destFile = File(vaultDir, newId)
            tempFile.copyTo(destFile, overwrite = true)

            val now = System.currentTimeMillis()
            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()

            val entity = FileItemEntity(
                id = newId,
                parentId = null,
                name = sanitizeFileName(item.name),
                isFolder = false,
                mimeType = item.mimeType,
                sizeBytes = destFile.length(),
                isOfflinePinned = true,
                localCachePath = destFile.absolutePath,
                syncStatus = if (isRemote) SyncStatus.PENDING_UPLOAD.name else SyncStatus.SYNCED.name,
                createdAt = now,
                updatedAt = now
            )
            db.withTransaction {
                dao.upsert(entity)
                if (isRemote) {
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = entity.id,
                            fileName = entity.name,
                            operationType = SyncOpType.UPLOAD.name
                        )
                    )
                }
            }
            if (isRemote) {
                enqueueRemoteSync(config)
            }
            entity
        }
    }

    fun triggerSyncNow() {
        DriveSyncScheduler.enqueueSync(context, requireNetwork = false)
    }

    suspend fun retryFailedSyncOps() = withContext(Dispatchers.IO) {
        val ops = dao.getPendingSyncOps()
        ops.filter { it.status == SyncOpStatus.FAILED.name }.forEach {
            dao.updateSyncOpStatus(it.opId, SyncOpStatus.QUEUED.name, 0, null)
        }
        DriveSyncScheduler.enqueueSync(context, requireNetwork = false)
    }

    suspend fun buildRemoteStreamUrl(fileId: String, forceOriginal: Boolean = false): Pair<String, String>? {
        val config = prefs.getConfig()
        if (config.activeMode != StorageMode.SELF_HOSTED || config.authToken.isBlank() || config.serverUrl.isBlank()) {
            return null
        }
        val quality = if (forceOriginal) DownloadQuality.ORIGINAL else effectiveDownloadQuality(config)
        val signedUrl = if (config.signedUrlsEnabled) {
            runCatching {
                DriveApiClientFactory.create(config.serverUrl, config.authToken, context)
                    .getSignedUrl(fileId, quality.apiValue, quality.maxDimensionPx)
                    .url
            }.getOrNull()
        } else {
            null
        }
        val url = DriveSecurityHelper.resolveDownloadUrl(
            fileId = fileId,
            config = config,
            quality = quality,
            signedUrl = signedUrl
        )
        return url to config.authToken
    }

    // ---- Blueprint: LRU cache cap & eviction ----

    suspend fun getEvictableCacheBytes(): Long = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        // Local Vault files are authoritative user data, never evictable cache.
        if (config.activeMode == StorageMode.LOCAL_VAULT) return@withContext 0L
        dao.getCachedEvictionCandidates().sumOf { candidate ->
            val path = candidate.localCachePath ?: return@sumOf 0L
            val f = File(path)
            if (f.exists()) f.length() else 0L
        }
    }

    suspend fun enforceLruCacheLimit(): Int = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        if (config.activeMode == StorageMode.LOCAL_VAULT) return@withContext 0
        val limit = config.lruCacheLimitBytes
        if (limit <= 0L) return@withContext 0 // 0 = Unlimited
        val candidates = dao.getCachedEvictionCandidates()
        var total = candidates.sumOf { item ->
            val f = item.localCachePath?.let { File(it) }
            if (f != null && f.exists()) f.length() else 0L
        }
        if (total <= limit) return@withContext 0
        var evicted = 0
        for (item in candidates) {
            if (total <= limit) break
            val f = item.localCachePath?.let { File(it) } ?: continue
            if (f.exists()) {
                val size = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    total -= size
                    dao.upsert(item.copy(localCachePath = null))
                    cacheDao.deleteByFileId(item.id)
                    evicted++
                }
            } else {
                dao.upsert(item.copy(localCachePath = null))
                cacheDao.deleteByFileId(item.id)
            }
        }
        evicted
    }

    suspend fun trimLruCacheNow(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        if (config.activeMode == StorageMode.LOCAL_VAULT) return@withContext (0 to 0L)
        val candidates = dao.getCachedEvictionCandidates()
        var count = 0
        var freed = 0L
        for (item in candidates) {
            val f = item.localCachePath?.let { File(it) } ?: continue
            if (f.exists()) {
                val size = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) {
                    freed += size
                    count++
                }
            }
            dao.upsert(item.copy(localCachePath = null))
            cacheDao.deleteByFileId(item.id)
        }
        val previewDir = File(context.cacheDir, "adaptive_previews")
        if (previewDir.exists()) {
            previewDir.listFiles()?.forEach { file ->
                val size = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freed += size
                }
            }
        }
        count to freed
    }

    // ---- Blueprint: Shared Drives ----

    fun observeDriveChildren(driveId: String, parentId: String?): Flow<List<FileItemEntity>> =
        dao.observeDriveChildren(driveId, parentId)

    suspend fun createSharedDrive(name: String): Result<SharedDriveEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val cleaned = sanitizeFileName(name, fallback = "Shared Drive")
            val now = System.currentTimeMillis()
            val drive = SharedDriveEntity(
                id = UUID.randomUUID().toString(),
                name = cleaned,
                role = DriveRole.OWNER.raw,
                createdAt = now,
                updatedAt = now
            )
            dao.upsertSharedDrive(drive)
            recordActivity(drive.id, "created", "Created shared drive \"$cleaned\"")
            drive
        }
    }

    suspend fun deleteSharedDrive(driveId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            db.withTransaction {
                dao.getDriveFilesSnapshot(driveId).forEach { item ->
                    item.localCachePath?.let { runCatching { File(it).delete() } }
                    dao.deleteById(item.id)
                }
                dao.deleteSharedDrive(driveId)
            }
        }
    }

    // ---- Blueprint: Shortcuts ----

    suspend fun createShortcut(
        targetId: String,
        parentId: String? = null,
        driveId: String? = null,
        customName: String? = null
    ): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val target = dao.getById(targetId) ?: error("Target item no longer exists")
            val now = System.currentTimeMillis()
            val shortcut = FileItemEntity(
                id = UUID.randomUUID().toString(),
                parentId = parentId,
                driveId = driveId,
                name = sanitizeFileName(customName ?: "${target.name} (Shortcut)"),
                isFolder = target.isFolder,
                mimeType = target.mimeType,
                sizeBytes = 0L,
                kind = DriveNodeKind.SHORTCUT.raw,
                targetId = target.id,
                ownerName = config.displayName.ifBlank { "You" },
                effectiveRole = DriveRole.OWNER.raw,
                createdAt = now,
                updatedAt = now,
                lastAccessedAt = now
            )
            dao.upsert(shortcut)
            recordActivity(target.id, "shortcut_created", "Created shortcut \"${shortcut.name}\"")
            shortcut
        }
    }

    suspend fun resolveShortcutTarget(item: FileItemEntity): FileItemEntity? = withContext(Dispatchers.IO) {
        if (!item.isShortcut) return@withContext item
        var current: FileItemEntity? = item
        val seen = mutableSetOf<String>()
        while (current != null && current.isShortcut) {
            if (!seen.add(current.id)) return@withContext null
            val targetId = current.targetId ?: return@withContext null
            current = dao.getById(targetId)
        }
        current
    }

    // ---- Blueprint: Per-user / group ACL sharing with inherited roles ----

    suspend fun resolvePermissionsForNode(nodeId: String): List<ResolvedPermission> = withContext(Dispatchers.IO) {
        val chain = mutableListOf<FileItemEntity>()
        var cursor = dao.getById(nodeId)
        val visited = mutableSetOf<String>()
        while (cursor != null && visited.add(cursor.id)) {
            chain.add(cursor)
            val parentId = cursor.parentId ?: break
            cursor = dao.getById(parentId)
        }
        if (chain.isEmpty()) return@withContext emptyList()
        val perms = dao.getPermissionsForNodes(chain.map { it.id })
        val nameById = chain.associate { it.id to it.name }

        // Highest effective role wins across self + ancestors (max role rank).
        val resolved = linkedMapOf<Pair<String, String>, ResolvedPermission>()
        for (perm in perms) {
            val key = perm.principalKind to perm.principalId
            val candidateRole = DriveRole.fromRaw(perm.role)
            val isInherited = perm.nodeId != nodeId
            val existing = resolved[key]
            if (existing == null || candidateRole.rank > existing.role.rank ||
                (candidateRole.rank == existing.role.rank && !isInherited && existing.inheritedFromNodeId != null)
            ) {
                resolved[key] = ResolvedPermission(
                    principalKind = perm.principalKind,
                    principalId = perm.principalId,
                    principalName = perm.principalName,
                    role = candidateRole,
                    inheritedFromNodeId = if (isInherited) perm.nodeId else null,
                    inheritedFromName = if (isInherited) nameById[perm.nodeId] else null
                )
            }
        }
        resolved.values.sortedWith(compareByDescending<ResolvedPermission> { it.role.rank }.thenBy { it.principalName })
    }

    suspend fun upsertPermission(
        nodeId: String,
        principalKind: String,
        principalId: String,
        principalName: String,
        role: DriveRole
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            dao.upsertPermission(
                PermissionEntity(
                    nodeId = nodeId,
                    principalKind = principalKind,
                    principalId = principalId.trim().lowercase().ifBlank { UUID.randomUUID().toString() },
                    principalName = principalName.trim().ifBlank { principalId },
                    role = role.raw
                )
            )
            recordActivity(nodeId, "shared", "Granted ${role.label} access to ${principalName.trim()}")
        }
    }

    suspend fun removePermission(
        nodeId: String,
        principalKind: String,
        principalId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            dao.deletePermission(nodeId, principalKind, principalId)
            recordActivity(nodeId, "shared", "Removed access for $principalId")
        }
    }

    // ---- Blueprint: Comments & Activity timeline ----

    fun observeComments(nodeId: String): Flow<List<CommentEntity>> = dao.observeComments(nodeId)

    suspend fun addComment(nodeId: String, body: String): Result<CommentEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val cleaned = body.trim()
            require(cleaned.isNotEmpty()) { "Comment cannot be empty" }
            val author = config.displayName.ifBlank { config.username.ifBlank { "You" } }
            val comment = CommentEntity(
                id = UUID.randomUUID().toString(),
                nodeId = nodeId,
                authorName = author,
                body = cleaned
            )
            dao.upsertComment(comment)
            recordActivity(nodeId, "commented", "Commented: \"${cleaned.take(60)}\"")
            comment
        }
    }

    suspend fun deleteComment(commentId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            dao.deleteComment(commentId)
        }
    }

    fun observeActivityForNode(nodeId: String): Flow<List<ActivityEventEntity>> =
        dao.observeActivityForNode(nodeId)

    suspend fun recordActivity(nodeId: String, kind: String, summary: String) = withContext(Dispatchers.IO) {
        val config = prefs.getConfig()
        val actor = config.displayName.ifBlank { config.username.ifBlank { "You" } }
        dao.insertActivity(
            ActivityEventEntity(
                id = UUID.randomUUID().toString(),
                nodeId = nodeId,
                actorName = actor,
                kind = kind,
                summary = summary
            )
        )
    }

    // ---- Incoming Android Share target helper ----

    suspend fun importSharedText(
        title: String,
        text: String,
        parentId: String? = null,
        driveId: String? = null
    ): Result<FileItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val config = prefs.getConfig()
            assertWritable(config)
            val rawName = sanitizeFileName(title.ifBlank { "Shared note" })
            val finalName = if (rawName.contains('.')) rawName else "$rawName.md"
            val newId = UUID.randomUUID().toString()
            val destFile = File(vaultDir, newId)
            val bytes = text.toByteArray(Charsets.UTF_8)
            destFile.writeBytes(bytes)
            val safeMime = DriveSecurityHelper.sniffSafeMimeType(
                fileName = finalName,
                declaredMime = "text/markdown",
                bytes = bytes,
                strict = config.mimeSniffingStrict
            )
            val now = System.currentTimeMillis()
            val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
            val entity = FileItemEntity(
                id = newId,
                parentId = parentId,
                driveId = driveId,
                name = finalName,
                isFolder = false,
                mimeType = safeMime,
                sizeBytes = destFile.length(),
                isOfflinePinned = true,
                localCachePath = destFile.absolutePath,
                syncStatus = if (isRemote) SyncStatus.PENDING_UPLOAD.name else SyncStatus.SYNCED.name,
                ownerName = config.displayName.ifBlank { "You" },
                effectiveRole = DriveRole.OWNER.raw,
                createdAt = now,
                updatedAt = now,
                lastAccessedAt = now
            )
            db.withTransaction {
                dao.upsert(entity)
                if (isRemote) {
                    dao.insertSyncOp(
                        SyncOpEntity(
                            fileId = entity.id,
                            fileName = entity.name,
                            operationType = SyncOpType.UPLOAD.name
                        )
                    )
                }
            }
            recordActivity(entity.id, "created", "Saved shared text \"$finalName\"")
            if (isRemote) enqueueRemoteSync(config)
            entity
        }
    }

    fun readBundledServerFile(fileName: String): String {
        val assetName = if (fileName == ".env.example") "env.example" else fileName
        return runCatching {
            context.assets.open("server/$assetName").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    private fun listAssetFiles(dir: String): List<String> {
        val entries = context.assets.list(dir)?.toList().orEmpty()
        if (entries.isEmpty()) return listOf(dir)
        return entries.flatMap { listAssetFiles("$dir/$it") }
    }

    private fun writeServerZip(out: OutputStream) {
        val assetFiles = listAssetFiles("server")
        if (assetFiles.isEmpty()) error("Bundled server assets missing")
        ZipOutputStream(out).use { zip ->
            for (fullName in assetFiles) {
                val relative = fullName.removePrefix("server/")
                val entryName = if (relative == "env.example") ".env.example" else relative
                zip.putNextEntry(ZipEntry("pocketdrive-server/$entryName"))
                context.assets.open(fullName).use { input ->
                    input.copyTo(zip)
                }
                zip.closeEntry()
            }
        }
    }

    suspend fun exportServerBundleToUri(targetUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                writeServerZip(out)
            } ?: error("Cannot write zip bundle")
            Unit
        }
    }

    suspend fun saveServerBundleToDownloads(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = "pocketdrive-server.zip"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Unable to create Downloads entry")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    writeServerZip(out)
                } ?: error("Unable to write to Downloads")
                "Saved to Downloads/$fileName"
            } else {
                val temp = File(context.cacheDir, fileName)
                FileOutputStream(temp).use { writeServerZip(it) }
                "Saved ${temp.name} for sharing"
            }
        }
    }

    suspend fun createShareableServerZipFile(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = File(context.cacheDir, "pocketdrive-server.zip")
            FileOutputStream(outFile).use { writeServerZip(it) }
            outFile
        }
    }
}
