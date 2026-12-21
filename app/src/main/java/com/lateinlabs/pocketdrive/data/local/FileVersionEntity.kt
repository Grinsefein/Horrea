package com.lateinlabs.pocketdrive.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "file_versions",
    indices = [Index(value = ["fileId", "version"])]
)
data class FileVersionEntity(
    @PrimaryKey val id: String,
    val fileId: String,
    val version: Int,
    val sizeBytes: Long,
    val mimeType: String,
    val localSnapshotPath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
