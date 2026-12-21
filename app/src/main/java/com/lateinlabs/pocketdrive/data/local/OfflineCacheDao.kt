package com.lateinlabs.pocketdrive.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineCacheDao {

    @Query("SELECT * FROM cached_files ORDER BY lastAccessedAt DESC")
    fun observeAll(): Flow<List<CachedFileEntity>>

    @Query("SELECT * FROM cached_files WHERE fileId = :fileId LIMIT 1")
    fun observeByFileId(fileId: String): Flow<CachedFileEntity?>

    @Query("SELECT * FROM cached_files WHERE fileId = :fileId LIMIT 1")
    suspend fun getByFileId(fileId: String): CachedFileEntity?

    @Query("SELECT * FROM cached_files ORDER BY lastAccessedAt DESC")
    suspend fun getAllSnapshot(): List<CachedFileEntity>

    @Query("SELECT * FROM cached_files WHERE status IN ('QUEUED', 'STALE', 'FAILED') ORDER BY isPinned DESC, lastAccessedAt DESC")
    suspend fun getPendingForDownload(): List<CachedFileEntity>

    @Query("SELECT * FROM cached_files WHERE isPinned = 0 AND status IN ('CACHED', 'STALE') ORDER BY lastAccessedAt ASC")
    suspend fun getEvictionCandidates(): List<CachedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: CachedFileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<CachedFileEntity>)

    @Query("UPDATE cached_files SET status = :status, retryCount = :retryCount, lastError = :lastError WHERE fileId = :fileId")
    suspend fun updateStatus(fileId: String, status: String, retryCount: Int, lastError: String?)

    @Query("UPDATE cached_files SET lastAccessedAt = :ts WHERE fileId = :fileId")
    suspend fun touchLastAccessed(fileId: String, ts: Long)

    @Query("UPDATE cached_files SET status = 'STALE' WHERE fileId = :fileId AND status = 'CACHED' AND cachedVersion < :latestRemoteVersion")
    suspend fun markStaleIfVersionBehind(fileId: String, latestRemoteVersion: Int)

    @Query("DELETE FROM cached_files WHERE fileId = :fileId")
    suspend fun deleteByFileId(fileId: String)

    @Query("DELETE FROM cached_files")
    suspend fun clearAll()
}
