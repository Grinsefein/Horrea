package com.lateinlabs.pocketdrive.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FileItemEntity::class,
        SyncOpEntity::class,
        FileVersionEntity::class,
        SharedDriveEntity::class,
        PermissionEntity::class,
        CommentEntity::class,
        ActivityEventEntity::class,
        CachedFileEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun driveDao(): DriveDao
    abstract fun offlineCacheDao(): OfflineCacheDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE files ADD COLUMN isSpam INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE files ADD COLUMN spamAt INTEGER")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS file_versions (
                        id TEXT NOT NULL PRIMARY KEY,
                        fileId TEXT NOT NULL,
                        version INTEGER NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        mimeType TEXT NOT NULL,
                        localSnapshotPath TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_file_versions_fileId_version ON file_versions(fileId, version)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE files ADD COLUMN driveId TEXT")
                db.execSQL("ALTER TABLE files ADD COLUMN kind TEXT NOT NULL DEFAULT 'file'")
                db.execSQL("ALTER TABLE files ADD COLUMN targetId TEXT")
                db.execSQL("ALTER TABLE files ADD COLUMN lastAccessedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE files ADD COLUMN ownerName TEXT NOT NULL DEFAULT 'You'")
                db.execSQL("ALTER TABLE files ADD COLUMN effectiveRole TEXT NOT NULL DEFAULT 'owner'")
                db.execSQL("UPDATE files SET kind = 'folder' WHERE isFolder = 1")
                db.execSQL("UPDATE files SET lastAccessedAt = updatedAt WHERE lastAccessedAt = 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS shared_drives (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        role TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS permissions (
                        nodeId TEXT NOT NULL,
                        principalKind TEXT NOT NULL,
                        principalId TEXT NOT NULL,
                        principalName TEXT NOT NULL,
                        role TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(nodeId, principalKind, principalId)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_permissions_nodeId ON permissions(nodeId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS comments (
                        id TEXT NOT NULL PRIMARY KEY,
                        nodeId TEXT NOT NULL,
                        authorName TEXT NOT NULL,
                        body TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comments_nodeId_createdAt ON comments(nodeId, createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS activity_events (
                        id TEXT NOT NULL PRIMARY KEY,
                        nodeId TEXT NOT NULL,
                        actorName TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_activity_events_nodeId_createdAt ON activity_events(nodeId, createdAt)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cached_files (
                        fileId TEXT NOT NULL PRIMARY KEY,
                        localPath TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        sha256 TEXT,
                        cachedVersion INTEGER NOT NULL,
                        isPinned INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        retryCount INTEGER NOT NULL,
                        lastError TEXT,
                        downloadedAt INTEGER NOT NULL,
                        lastAccessedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_cached_files_status_isPinned ON cached_files(status, isPinned)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_cached_files_isPinned_lastAccessedAt ON cached_files(isPinned, lastAccessedAt)"
                )
                // Backfill existing local cache records so nothing cached before upgrade is lost
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO cached_files (
                        fileId, localPath, mimeType, sizeBytes, sha256,
                        cachedVersion, isPinned, status, retryCount, lastError,
                        downloadedAt, lastAccessedAt
                    )
                    SELECT
                        id,
                        COALESCE(localCachePath, ''),
                        mimeType,
                        sizeBytes,
                        NULL,
                        remoteVersion,
                        isOfflinePinned,
                        CASE WHEN localCachePath IS NOT NULL AND localCachePath != '' THEN 'CACHED' ELSE 'QUEUED' END,
                        0,
                        NULL,
                        updatedAt,
                        CASE WHEN lastAccessedAt > 0 THEN lastAccessedAt ELSE updatedAt END
                    FROM files
                    WHERE isFolder = 0 AND isTrashed = 0 AND isSpam = 0
                        AND ((localCachePath IS NOT NULL AND localCachePath != '') OR isOfflinePinned = 1)
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "pocketdrive.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
