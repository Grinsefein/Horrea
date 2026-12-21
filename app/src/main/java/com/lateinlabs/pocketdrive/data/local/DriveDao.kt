package com.lateinlabs.pocketdrive.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DriveDao {

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND ((:parentId IS NULL AND parentId IS NULL) OR parentId = :parentId) ORDER BY isFolder DESC, updatedAt DESC")
    fun observeChildren(parentId: String?): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 ORDER BY updatedAt DESC LIMIT 40")
    fun observeRecent(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND isStarred = 1 ORDER BY isFolder DESC, updatedAt DESC")
    fun observeStarred(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND shareToken IS NOT NULL ORDER BY updatedAt DESC")
    fun observeShared(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND (isOfflinePinned = 1 OR localCachePath IS NOT NULL) AND isFolder = 0 ORDER BY updatedAt DESC")
    fun observeOffline(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 1 ORDER BY spamAt DESC, updatedAt DESC")
    fun observeSpam(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 1 ORDER BY trashedAt DESC")
    fun observeTrashed(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND isFolder = 1 ORDER BY name ASC")
    fun observeAllFolders(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 ORDER BY isFolder DESC, updatedAt DESC")
    fun observeAllActive(): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): FileItemEntity?

    @Query("SELECT * FROM files WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<FileItemEntity?>

    @Query("SELECT * FROM files WHERE parentId = :parentId")
    suspend fun getChildrenSync(parentId: String): List<FileItemEntity>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM files WHERE isFolder = 0")
    fun observeLocalUsedBytes(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FileItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FileItemEntity>)

    @Query("DELETE FROM files WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM files WHERE isTrashed = 1")
    suspend fun deleteAllTrashed()

    @Query("DELETE FROM files")
    suspend fun clearAllFiles()

    @Query("SELECT * FROM files")
    suspend fun getAllFilesSnapshot(): List<FileItemEntity>

    // Sync Queue DAO methods
    @Query("SELECT * FROM sync_ops ORDER BY createdAt ASC")
    fun observeSyncOps(): Flow<List<SyncOpEntity>>

    @Query("SELECT * FROM sync_ops ORDER BY createdAt ASC")
    suspend fun getPendingSyncOps(): List<SyncOpEntity>

    @Query("SELECT COUNT(*) FROM sync_ops")
    fun observePendingSyncCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncOp(op: SyncOpEntity): Long

    @Query("UPDATE sync_ops SET status = :status, retryCount = :retryCount, lastError = :lastError WHERE opId = :opId")
    suspend fun updateSyncOpStatus(opId: Long, status: String, retryCount: Int, lastError: String?)

    @Query("DELETE FROM sync_ops WHERE opId = :opId")
    suspend fun deleteSyncOp(opId: Long)

    @Query("DELETE FROM sync_ops WHERE fileId = :fileId")
    suspend fun deleteSyncOpsForFile(fileId: String)

    @Query("DELETE FROM sync_ops")
    suspend fun clearAllSyncOps()

    // File version history DAO methods
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFileVersion(version: FileVersionEntity)

    @Query("SELECT * FROM file_versions WHERE fileId = :fileId ORDER BY version DESC, createdAt DESC")
    suspend fun getFileVersions(fileId: String): List<FileVersionEntity>

    @Query("SELECT * FROM file_versions WHERE id = :versionId LIMIT 1")
    suspend fun getFileVersionById(versionId: String): FileVersionEntity?

    @Query("DELETE FROM file_versions WHERE id = :versionId")
    suspend fun deleteFileVersion(versionId: String)

    @Query("DELETE FROM file_versions WHERE fileId = :fileId")
    suspend fun deleteVersionsForFile(fileId: String)

    @Query("DELETE FROM file_versions")
    suspend fun clearAllVersions()

    // Expired Trash & Spam lookup for 30-day auto-purge
    @Query("SELECT * FROM files WHERE (isTrashed = 1 AND trashedAt IS NOT NULL AND trashedAt < :cutoffMs) OR (isSpam = 1 AND spamAt IS NOT NULL AND spamAt < :cutoffMs)")
    suspend fun getExpiredTrashAndSpam(cutoffMs: Long): List<FileItemEntity>

    // LRU cache management
    @Query("UPDATE files SET lastAccessedAt = :ts WHERE id = :id")
    suspend fun touchLastAccessed(id: String, ts: Long)

    @Query("SELECT * FROM files WHERE isFolder = 0 AND localCachePath IS NOT NULL AND isOfflinePinned = 0 AND syncStatus = 'SYNCED' ORDER BY lastAccessedAt ASC")
    suspend fun getCachedEvictionCandidates(): List<FileItemEntity>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND driveId = :driveId AND ((:parentId IS NULL AND parentId IS NULL) OR parentId = :parentId) ORDER BY isFolder DESC, updatedAt DESC")
    fun observeDriveChildren(driveId: String, parentId: String?): Flow<List<FileItemEntity>>

    @Query("SELECT * FROM files WHERE isTrashed = 0 AND isSpam = 0 AND driveId = :driveId")
    suspend fun getDriveFilesSnapshot(driveId: String): List<FileItemEntity>

    // Shared Drives
    @Query("SELECT * FROM shared_drives ORDER BY name ASC")
    fun observeSharedDrives(): Flow<List<SharedDriveEntity>>

    @Query("SELECT * FROM shared_drives ORDER BY name ASC")
    suspend fun getSharedDrivesSnapshot(): List<SharedDriveEntity>

    @Query("SELECT * FROM shared_drives WHERE id = :id LIMIT 1")
    suspend fun getSharedDriveById(id: String): SharedDriveEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSharedDrive(drive: SharedDriveEntity)

    @Query("DELETE FROM shared_drives WHERE id = :id")
    suspend fun deleteSharedDrive(id: String)

    @Query("DELETE FROM shared_drives")
    suspend fun clearAllSharedDrives()

    // ACL permissions
    @Query("SELECT * FROM permissions WHERE nodeId = :nodeId ORDER BY principalName ASC")
    fun observePermissions(nodeId: String): Flow<List<PermissionEntity>>

    @Query("SELECT * FROM permissions WHERE nodeId IN (:nodeIds)")
    suspend fun getPermissionsForNodes(nodeIds: List<String>): List<PermissionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPermission(permission: PermissionEntity)

    @Query("DELETE FROM permissions WHERE nodeId = :nodeId AND principalKind = :principalKind AND principalId = :principalId")
    suspend fun deletePermission(nodeId: String, principalKind: String, principalId: String)

    @Query("DELETE FROM permissions")
    suspend fun clearAllPermissions()

    // Comments
    @Query("SELECT * FROM comments WHERE nodeId = :nodeId ORDER BY createdAt ASC")
    fun observeComments(nodeId: String): Flow<List<CommentEntity>>

    @Query("SELECT * FROM comments WHERE nodeId = :nodeId ORDER BY createdAt ASC")
    suspend fun getComments(nodeId: String): List<CommentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComment(comment: CommentEntity)

    @Query("DELETE FROM comments WHERE id = :commentId")
    suspend fun deleteComment(commentId: String)

    @Query("DELETE FROM comments")
    suspend fun clearAllComments()

    // Activity timeline
    @Query("SELECT * FROM activity_events WHERE nodeId = :nodeId ORDER BY createdAt DESC LIMIT 100")
    fun observeActivityForNode(nodeId: String): Flow<List<ActivityEventEntity>>

    @Query("SELECT * FROM activity_events ORDER BY createdAt DESC LIMIT 100")
    fun observeRecentActivity(): Flow<List<ActivityEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertActivity(event: ActivityEventEntity)

    @Query("DELETE FROM activity_events")
    suspend fun clearAllActivity()
}
