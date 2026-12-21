package com.lateinlabs.pocketdrive.provider

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.ServerPreferences
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncOpEntity
import com.lateinlabs.pocketdrive.data.local.SyncOpType
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/**
 * Exposes PocketDrive folders, Starred, Offline, and Shared Drives inside the Android
 * system file picker (Storage Access Framework).
 */
class PocketDriveDocumentsProvider : DocumentsProvider() {

    companion object {
        const val ROOT_MY_DRIVE = "root_my_drive"
        const val ROOT_STARRED = "root_starred"
        const val ROOT_OFFLINE = "root_offline"
        private const val ROOT_DRIVE_PREFIX = "root_drive:"

        private const val DOC_ROOT_MY_DRIVE = "doc_root_my_drive"
        private const val DOC_ROOT_STARRED = "doc_root_starred"
        private const val DOC_ROOT_OFFLINE = "doc_root_offline"
        private const val DOC_ROOT_DRIVE_PREFIX = "doc_root_drive:"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
        )
    }

    private fun db(): AppDatabase {
        val ctx = context ?: error("Context unavailable")
        return AppDatabase.getInstance(ctx)
    }

    private fun prefs(): ServerPreferences {
        val ctx = context ?: error("Context unavailable")
        return ServerPreferences(ctx)
    }

    private fun vaultDir(): File {
        val ctx = context ?: error("Context unavailable")
        return File(ctx.filesDir, "vault").apply { mkdirs() }
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val ctx = context ?: return result
        val config = runBlocking { prefs().getConfig() }
        val writableFlag = if (config.readOnlyMode) 0 else Root.FLAG_SUPPORTS_CREATE
        val drives = runBlocking { db().driveDao().getSharedDrivesSnapshot() }
        val availableBytes = (config.quotaTotalBytes - config.quotaUsedBytes).coerceAtLeast(0L)

        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_MY_DRIVE)
            add(Root.COLUMN_DOCUMENT_ID, DOC_ROOT_MY_DRIVE)
            add(Root.COLUMN_TITLE, ctx.getString(R.string.app_name))
            add(Root.COLUMN_SUMMARY, "My Drive")
            add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or writableFlag)
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_AVAILABLE_BYTES, availableBytes)
        }

        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_STARRED)
            add(Root.COLUMN_DOCUMENT_ID, DOC_ROOT_STARRED)
            add(Root.COLUMN_TITLE, "${ctx.getString(R.string.app_name)} · Starred")
            add(Root.COLUMN_SUMMARY, "Starred files & folders")
            add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_AVAILABLE_BYTES, availableBytes)
        }

        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_OFFLINE)
            add(Root.COLUMN_DOCUMENT_ID, DOC_ROOT_OFFLINE)
            add(Root.COLUMN_TITLE, "${ctx.getString(R.string.app_name)} · Offline")
            add(Root.COLUMN_SUMMARY, "Pinned offline files")
            add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_AVAILABLE_BYTES, availableBytes)
        }

        drives.forEach { drive ->
            result.newRow().apply {
                add(Root.COLUMN_ROOT_ID, "$ROOT_DRIVE_PREFIX${drive.id}")
                add(Root.COLUMN_DOCUMENT_ID, "$DOC_ROOT_DRIVE_PREFIX${drive.id}")
                add(Root.COLUMN_TITLE, drive.name)
                add(Root.COLUMN_SUMMARY, "Shared Drive")
                add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or writableFlag)
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                add(Root.COLUMN_MIME_TYPES, "*/*")
                add(Root.COLUMN_AVAILABLE_BYTES, availableBytes)
            }
        }

        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val config = runBlocking { prefs().getConfig() }
        val readOnly = config.readOnlyMode

        when {
            documentId == DOC_ROOT_MY_DRIVE -> addRootDocRow(result, documentId, "My Drive", readOnly)
            documentId == DOC_ROOT_STARRED -> addRootDocRow(result, documentId, "Starred", true)
            documentId == DOC_ROOT_OFFLINE -> addRootDocRow(result, documentId, "Offline", true)
            documentId.startsWith(DOC_ROOT_DRIVE_PREFIX) -> {
                val driveId = documentId.removePrefix(DOC_ROOT_DRIVE_PREFIX)
                val drive = runBlocking { db().driveDao().getSharedDriveById(driveId) }
                    ?: throw FileNotFoundException("Shared Drive not found: $driveId")
                addRootDocRow(result, documentId, drive.name, readOnly)
            }
            else -> {
                val item = runBlocking { db().driveDao().getById(documentId) }
                    ?: throw FileNotFoundException("Document not found: $documentId")
                addItemRow(result, item, readOnly)
            }
        }
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val dao = db().driveDao()
        val config = runBlocking { prefs().getConfig() }
        val items = runBlocking {
            when {
                parentDocumentId == DOC_ROOT_MY_DRIVE -> dao.observeChildren(null).first().filter { it.driveId == null }
                parentDocumentId == DOC_ROOT_STARRED -> dao.observeStarred().first()
                parentDocumentId == DOC_ROOT_OFFLINE -> dao.observeOffline().first()
                parentDocumentId.startsWith(DOC_ROOT_DRIVE_PREFIX) -> {
                    val driveId = parentDocumentId.removePrefix(DOC_ROOT_DRIVE_PREFIX)
                    dao.observeDriveChildren(driveId, null).first()
                }
                else -> dao.observeChildren(parentDocumentId).first()
            }
        }
        items.forEach { addItemRow(result, it, config.readOnlyMode) }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val item = runBlocking { db().driveDao().getById(documentId) }
            ?: throw FileNotFoundException("Document not found: $documentId")
        val targetFile = item.localCachePath?.let { File(it) }
            ?: throw FileNotFoundException("File is not cached locally yet")
        val vaultCanonical = vaultDir().canonicalPath
        val targetCanonical = targetFile.canonicalPath
        if (!targetCanonical.startsWith(vaultCanonical) && !targetCanonical.startsWith(context!!.cacheDir.canonicalPath)) {
            throw SecurityException("Access denied outside app storage")
        }
        if (!targetFile.exists()) {
            throw FileNotFoundException("Cached file missing on disk")
        }
        val isWriteRequested = mode.contains("w", ignoreCase = true)
        val config = runBlocking { prefs().getConfig() }
        val safeMode = if (isWriteRequested && config.readOnlyMode) "r" else mode
        val pfdMode = ParcelFileDescriptor.parseMode(safeMode)
        return ParcelFileDescriptor.open(targetFile, pfdMode)
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String
    ): String {
        val config = runBlocking { prefs().getConfig() }
        if (config.readOnlyMode) {
            throw SecurityException("PocketDrive is in Read-Only mode")
        }
        val isFolder = mimeType == Document.MIME_TYPE_DIR
        val newId = UUID.randomUUID().toString()
        val (parentId, driveId) = when {
            parentDocumentId == DOC_ROOT_MY_DRIVE -> null to null
            parentDocumentId.startsWith(DOC_ROOT_DRIVE_PREFIX) -> null to parentDocumentId.removePrefix(DOC_ROOT_DRIVE_PREFIX)
            else -> {
                val parent = runBlocking { db().driveDao().getById(parentDocumentId) }
                parentDocumentId to parent?.driveId
            }
        }
        val cleanName = DriveRepository.sanitizeFileName(displayName)
        val localFile = if (!isFolder) {
            File(vaultDir(), newId).apply { createNewFile() }
        } else {
            null
        }
        val isRemote = config.activeMode == StorageMode.SELF_HOSTED && config.authToken.isNotBlank()
        val now = System.currentTimeMillis()
        val entity = FileItemEntity(
            id = newId,
            parentId = parentId,
            driveId = driveId,
            name = cleanName,
            isFolder = isFolder,
            mimeType = if (isFolder) "inode/directory" else mimeType,
            sizeBytes = 0L,
            isOfflinePinned = !isFolder,
            localCachePath = localFile?.absolutePath,
            syncStatus = if (isRemote) SyncStatus.PENDING_UPLOAD.name else SyncStatus.SYNCED.name,
            kind = if (isFolder) "folder" else "file",
            createdAt = now,
            updatedAt = now,
            lastAccessedAt = now
        )
        runBlocking {
            val dao = db().driveDao()
            dao.upsert(entity)
            if (isRemote) {
                dao.insertSyncOp(
                    SyncOpEntity(
                        fileId = entity.id,
                        fileName = entity.name,
                        operationType = if (isFolder) SyncOpType.CREATE_FOLDER.name else SyncOpType.UPLOAD.name
                    )
                )
            }
        }
        context?.contentResolver?.notifyChange(
            DocumentsContract.buildChildDocumentsUri(
                "${context?.packageName}.documents",
                parentDocumentId
            ),
            null
        )
        return newId
    }

    private fun addRootDocRow(cursor: MatrixCursor, docId: String, title: String, readOnly: Boolean) {
        val flags = if (readOnly) 0 else Document.FLAG_DIR_SUPPORTS_CREATE
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_DISPLAY_NAME, title)
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_LAST_MODIFIED, System.currentTimeMillis())
            add(Document.COLUMN_FLAGS, flags)
            add(Document.COLUMN_SIZE, 0L)
        }
    }

    private fun addItemRow(cursor: MatrixCursor, item: FileItemEntity, readOnly: Boolean) {
        val hasLocal = !item.localCachePath.isNullOrBlank() && File(item.localCachePath).exists()
        val flags = when {
            item.isFolder && !readOnly -> Document.FLAG_DIR_SUPPORTS_CREATE
            !item.isFolder && hasLocal && !readOnly -> Document.FLAG_SUPPORTS_WRITE
            else -> 0
        }
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, item.id)
            add(Document.COLUMN_DISPLAY_NAME, item.name)
            add(
                Document.COLUMN_MIME_TYPE,
                if (item.isFolder) Document.MIME_TYPE_DIR else item.mimeType
            )
            add(Document.COLUMN_LAST_MODIFIED, item.updatedAt)
            add(Document.COLUMN_FLAGS, flags)
            add(Document.COLUMN_SIZE, item.sizeBytes)
        }
    }
}
