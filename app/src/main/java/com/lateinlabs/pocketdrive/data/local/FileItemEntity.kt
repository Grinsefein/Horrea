package com.lateinlabs.pocketdrive.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class SyncStatus {
    SYNCED,
    PENDING_UPLOAD,
    PENDING_MUTATION,
    CONFLICT,
    ERROR
}

enum class DriveNodeKind(val raw: String) {
    FILE("file"),
    FOLDER("folder"),
    SHORTCUT("shortcut");

    companion object {
        fun fromRaw(value: String?): DriveNodeKind =
            entries.firstOrNull { it.raw.equals(value, ignoreCase = true) } ?: FILE
    }
}

@Entity(tableName = "files")
data class FileItemEntity(
    @PrimaryKey val id: String,
    val parentId: String? = null,
    val name: String,
    val isFolder: Boolean = false,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val isStarred: Boolean = false,
    val isSpam: Boolean = false,
    val spamAt: Long? = null,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val isOfflinePinned: Boolean = false,
    val localCachePath: String? = null,
    val syncStatus: String = SyncStatus.SYNCED.name,
    val shareToken: String? = null,
    val shareUrl: String? = null,
    val remoteVersion: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val driveId: String? = null,
    val kind: String = "file",
    val targetId: String? = null,
    val lastAccessedAt: Long = System.currentTimeMillis(),
    val ownerName: String = "You",
    val effectiveRole: String = "owner"
) {
    val isShortcut: Boolean get() = kind == DriveNodeKind.SHORTCUT.raw && !targetId.isNullOrBlank()
}
