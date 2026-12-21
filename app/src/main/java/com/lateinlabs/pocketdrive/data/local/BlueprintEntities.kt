package com.lateinlabs.pocketdrive.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

enum class DriveRole(val raw: String, val label: String, val rank: Int) {
    VIEWER("viewer", "Viewer", 1),
    COMMENTER("commenter", "Commenter", 2),
    EDITOR("editor", "Editor", 3),
    OWNER("owner", "Owner", 4);

    val canComment: Boolean get() = rank >= COMMENTER.rank
    val canEdit: Boolean get() = rank >= EDITOR.rank
    val canShare: Boolean get() = rank >= EDITOR.rank

    companion object {
        fun fromRaw(value: String?): DriveRole =
            entries.firstOrNull { it.raw.equals(value, ignoreCase = true) } ?: VIEWER
    }
}

@Entity(tableName = "shared_drives")
data class SharedDriveEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val role: String = DriveRole.OWNER.raw,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "permissions",
    primaryKeys = ["nodeId", "principalKind", "principalId"],
    indices = [Index(value = ["nodeId"])]
)
data class PermissionEntity(
    val nodeId: String,
    val principalKind: String = "user", // "user" | "group"
    val principalId: String,
    val principalName: String,
    val role: String = DriveRole.VIEWER.raw,
    val createdAt: Long = System.currentTimeMillis()
)

data class ResolvedPermission(
    val principalKind: String,
    val principalId: String,
    val principalName: String,
    val role: DriveRole,
    val inheritedFromNodeId: String? = null,
    val inheritedFromName: String? = null
)

@Entity(
    tableName = "comments",
    indices = [Index(value = ["nodeId", "createdAt"])]
)
data class CommentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val nodeId: String,
    val authorName: String,
    val body: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "activity_events",
    indices = [Index(value = ["nodeId", "createdAt"])]
)
data class ActivityEventEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val nodeId: String,
    val actorName: String,
    val kind: String, // created | edited | renamed | moved | shared | commented | version_restored | shortcut_created
    val summary: String,
    val createdAt: Long = System.currentTimeMillis()
)
