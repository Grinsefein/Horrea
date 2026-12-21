package com.lateinlabs.pocketdrive.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class OfflineCacheStatus {
    QUEUED,
    DOWNLOADING,
    CACHED,
    STALE,
    FAILED
}

@Entity(
    tableName = "cached_files",
    indices = [
        Index(value = ["status", "isPinned"]),
        Index(value = ["isPinned", "lastAccessedAt"])
    ]
)
data class CachedFileEntity(
    @PrimaryKey val fileId: String,
    val localPath: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val sha256: String? = null,
    val cachedVersion: Int = 1,
    val isPinned: Boolean = false,
    val status: String = OfflineCacheStatus.QUEUED.name,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val downloadedAt: Long = 0L,
    val lastAccessedAt: Long = System.currentTimeMillis()
)

data class OfflineCacheSummary(
    val totalCachedCount: Int = 0,
    val pinnedCount: Int = 0,
    val queuedCount: Int = 0,
    val downloadingCount: Int = 0,
    val staleCount: Int = 0,
    val failedCount: Int = 0,
    val totalCachedBytes: Long = 0L
) {
    val pendingCount: Int get() = queuedCount + downloadingCount + staleCount

    companion object {
        fun fromEntries(entries: List<CachedFileEntity>): OfflineCacheSummary {
            var cached = 0
            var pinned = 0
            var queued = 0
            var downloading = 0
            var stale = 0
            var failed = 0
            var totalBytes = 0L

            for (entry in entries) {
                if (entry.isPinned) pinned++
                when (entry.status) {
                    OfflineCacheStatus.CACHED.name -> {
                        cached++
                        totalBytes += entry.sizeBytes.coerceAtLeast(0L)
                    }
                    OfflineCacheStatus.STALE.name -> {
                        cached++
                        stale++
                        totalBytes += entry.sizeBytes.coerceAtLeast(0L)
                    }
                    OfflineCacheStatus.QUEUED.name -> queued++
                    OfflineCacheStatus.DOWNLOADING.name -> downloading++
                    OfflineCacheStatus.FAILED.name -> failed++
                }
            }
            return OfflineCacheSummary(
                totalCachedCount = cached,
                pinnedCount = pinned,
                queuedCount = queued,
                downloadingCount = downloading,
                staleCount = stale,
                failedCount = failed,
                totalCachedBytes = totalBytes
            )
        }
    }
}
