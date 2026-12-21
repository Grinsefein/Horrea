package com.lateinlabs.pocketdrive.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class SyncOpType {
    CREATE_FOLDER,
    UPLOAD,
    UPDATE_CONTENT,
    COPY,
    RENAME,
    MOVE,
    STAR,
    SPAM,
    UNSPAM,
    TRASH,
    RESTORE,
    DELETE_FOREVER
}

enum class SyncOpStatus {
    QUEUED,
    RUNNING,
    FAILED
}

@Entity(tableName = "sync_ops")
data class SyncOpEntity(
    @PrimaryKey(autoGenerate = true) val opId: Long = 0L,
    val fileId: String,
    val fileName: String,
    val operationType: String,
    val payloadJson: String = "{}",
    val status: String = SyncOpStatus.QUEUED.name,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
