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
        ActivityEventEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun driveDao(): DriveDao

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

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "pocketdrive.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
