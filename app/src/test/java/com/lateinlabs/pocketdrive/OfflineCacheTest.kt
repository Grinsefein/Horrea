package com.lateinlabs.pocketdrive

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.CachedFileEntity
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.OfflineCacheStatus
import com.lateinlabs.pocketdrive.data.local.OfflineCacheSummary
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.sync.OfflineCacheWorker
import com.lateinlabs.pocketdrive.ui.components.OfflineCacheStatusBanner
import com.lateinlabs.pocketdrive.ui.theme.PocketDriveTheme
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class OfflineCacheTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: DriveRepository
    private lateinit var vaultDir: File
    private var server: HttpServer? = null

    @Before
    fun setUp() {
        runBlocking {
            context = ApplicationProvider.getApplicationContext()
            db = AppDatabase.getInstance(context)
            db.offlineCacheDao().clearAll()
            db.driveDao().clearAllSyncOps()
            db.driveDao().clearAllFiles()
            repo = DriveRepository(context)
            repo.prefs.disconnectServer()
            repo.prefs.setLruCacheLimitBytes(512L * 1024L * 1024L)
            vaultDir = File(context.filesDir, "vault").apply {
                deleteRecursively()
                mkdirs()
            }
        }
    }

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
    }

    private fun startMockServer(handler: (HttpExchange) -> Unit): String {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.executor = Executors.newCachedThreadPool()
        http.createContext("/") { ex -> handler(ex) }
        http.start()
        server = http
        return "http://127.0.0.1:${http.address.port}"
    }

    @Test
    fun offlineCacheDao_ordersPendingAndExcludesPinnedFromEviction() = runBlocking {
        val dao = db.offlineCacheDao()
        val now = System.currentTimeMillis()
        dao.upsertAll(
            listOf(
                CachedFileEntity(
                    fileId = "queued-unpinned",
                    isPinned = false,
                    status = OfflineCacheStatus.QUEUED.name,
                    lastAccessedAt = now
                ),
                CachedFileEntity(
                    fileId = "queued-pinned",
                    isPinned = true,
                    status = OfflineCacheStatus.QUEUED.name,
                    lastAccessedAt = now - 5_000
                ),
                CachedFileEntity(
                    fileId = "cached-pinned",
                    localPath = "/tmp/p",
                    isPinned = true,
                    cachedVersion = 1,
                    status = OfflineCacheStatus.CACHED.name,
                    lastAccessedAt = now - 10_000
                ),
                CachedFileEntity(
                    fileId = "cached-old",
                    localPath = "/tmp/old",
                    isPinned = false,
                    cachedVersion = 1,
                    status = OfflineCacheStatus.CACHED.name,
                    lastAccessedAt = now - 9_000
                ),
                CachedFileEntity(
                    fileId = "cached-new",
                    localPath = "/tmp/new",
                    isPinned = false,
                    cachedVersion = 2,
                    status = OfflineCacheStatus.CACHED.name,
                    lastAccessedAt = now - 1_000
                )
            )
        )

        val observed = dao.observeAll().first()
        assertEquals(5, observed.size)

        val pending = dao.getPendingForDownload()
        assertEquals(listOf("queued-pinned", "queued-unpinned"), pending.map { it.fileId })

        val eviction = dao.getEvictionCandidates()
        assertEquals(listOf("cached-old", "cached-new"), eviction.map { it.fileId })

        dao.markStaleIfVersionBehind("cached-old", latestRemoteVersion = 3)
        assertEquals(OfflineCacheStatus.STALE.name, dao.getByFileId("cached-old")?.status)
        dao.markStaleIfVersionBehind("cached-new", latestRemoteVersion = 2)
        assertEquals(OfflineCacheStatus.CACHED.name, dao.getByFileId("cached-new")?.status)
    }

    @Test
    fun migration4To5_createsCachedFilesTableAndBackfillsActiveRows() {
        val dbFile = File(context.cacheDir, "migration_4_5_test.db").apply { delete() }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE files (
                            id TEXT NOT NULL PRIMARY KEY,
                            isFolder INTEGER NOT NULL DEFAULT 0,
                            isTrashed INTEGER NOT NULL DEFAULT 0,
                            isSpam INTEGER NOT NULL DEFAULT 0,
                            mimeType TEXT NOT NULL,
                            sizeBytes INTEGER NOT NULL,
                            localCachePath TEXT,
                            remoteVersion INTEGER NOT NULL,
                            isOfflinePinned INTEGER NOT NULL,
                            updatedAt INTEGER NOT NULL,
                            lastAccessedAt INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "INSERT INTO files VALUES ('f-cached', 0, 0, 0, 'text/plain', 120, '/vault/f-cached', 2, 0, 1000, 2000)"
                    )
                    db.execSQL(
                        "INSERT INTO files VALUES ('f-pinned', 0, 0, 0, 'application/pdf', 500, NULL, 1, 1, 1500, 0)"
                    )
                    db.execSQL(
                        "INSERT INTO files VALUES ('f-trashed', 0, 1, 0, 'text/plain', 10, '/vault/f-trashed', 1, 1, 1000, 1000)"
                    )
                    db.execSQL(
                        "INSERT INTO files VALUES ('f-folder', 1, 0, 0, 'inode/directory', 0, NULL, 1, 1, 1000, 1000)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqlite = helper.writableDatabase
        try {
            AppDatabase.MIGRATION_4_5.migrate(sqlite)

            val rows = mutableMapOf<String, Pair<String, Int>>()
            sqlite.query("SELECT fileId, status, isPinned FROM cached_files").use { cursor ->
                while (cursor.moveToNext()) {
                    rows[cursor.getString(0)] = cursor.getString(1) to cursor.getInt(2)
                }
            }
            assertEquals(2, rows.size)
            assertEquals(OfflineCacheStatus.CACHED.name to 0, rows["f-cached"])
            assertEquals(OfflineCacheStatus.QUEUED.name to 1, rows["f-pinned"])
            assertNull(rows["f-trashed"])
            assertNull(rows["f-folder"])
        } finally {
            helper.close()
            dbFile.delete()
        }
    }

    @Test
    fun offlineCacheWorker_downloadsAtomicallyComputesSha256AndCleansUpOrphans() = runBlocking {
        val payload = "Offline document payload v1".toByteArray()
        val baseUrl = startMockServer { ex ->
            ex.requestBody.use { it.readBytes() }
            if (ex.requestURI.path == "/api/files/f-dl/download") {
                ex.responseHeaders.add("Content-Type", "text/plain")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            } else {
                ex.sendResponseHeaders(404, -1)
            }
        }
        repo.prefs.saveServerSession(baseUrl, "alice", "Alice", "tok-1")

        db.driveDao().upsert(
            FileItemEntity(
                id = "f-dl",
                name = "Notes.txt",
                mimeType = "text/plain",
                sizeBytes = payload.size.toLong(),
                remoteVersion = 2,
                isOfflinePinned = true,
                syncStatus = SyncStatus.SYNCED.name
            )
        )
        db.offlineCacheDao().upsert(
            CachedFileEntity(
                fileId = "f-dl",
                mimeType = "text/plain",
                isPinned = true,
                cachedVersion = 2,
                status = OfflineCacheStatus.QUEUED.name
            )
        )
        // Orphan entry whose file row does not exist anymore
        val orphanDisk = File(vaultDir, "f-orphan").apply { writeText("stale") }
        db.offlineCacheDao().upsert(
            CachedFileEntity(
                fileId = "f-orphan",
                localPath = orphanDisk.absolutePath,
                status = OfflineCacheStatus.CACHED.name
            )
        )

        val result = OfflineCacheWorker.executeCacheSync(context)
        assertEquals(ListenableWorker.Result.success(), result)

        val cached = db.offlineCacheDao().getByFileId("f-dl")
        assertNotNull(cached)
        assertEquals(OfflineCacheStatus.CACHED.name, cached!!.status)
        assertEquals(2, cached.cachedVersion)
        assertTrue(cached.isPinned)
        val diskFile = File(cached.localPath)
        assertTrue(diskFile.exists())
        assertEquals(String(payload), diskFile.readText())
        assertEquals(OfflineCacheWorker.sha256OfFile(diskFile), cached.sha256)
        assertEquals(diskFile.absolutePath, db.driveDao().getById("f-dl")?.localCachePath)

        // No leftover temp files and orphan removed from DB & disk
        assertTrue(vaultDir.listFiles { f -> f.name.endsWith(".cache.tmp") }.orEmpty().isEmpty())
        assertNull(db.offlineCacheDao().getByFileId("f-orphan"))
        assertFalse(orphanDisk.exists())
    }

    @Test
    fun offlineCacheWorker_keepsStaleReadableOn500RefreshesOn200AndMarks404Failed() = runBlocking {
        val statusCode = AtomicInteger(500)
        val v2Bytes = "Updated version 2".toByteArray()
        val baseUrl = startMockServer { ex ->
            ex.requestBody.use { it.readBytes() }
            when (ex.requestURI.path) {
                "/api/files/f-stale/download" -> {
                    val code = statusCode.get()
                    if (code == 200) {
                        ex.sendResponseHeaders(200, v2Bytes.size.toLong())
                        ex.responseBody.use { it.write(v2Bytes) }
                    } else {
                        ex.sendResponseHeaders(code, -1)
                    }
                }
                "/api/files/f-missing/download" -> ex.sendResponseHeaders(404, -1)
                else -> ex.sendResponseHeaders(404, -1)
            }
        }
        repo.prefs.saveServerSession(baseUrl, "alice", "Alice", "tok-1")

        val oldFile = File(vaultDir, "f-stale").apply { writeText("Original version 1") }
        db.driveDao().upsert(
            FileItemEntity(
                id = "f-stale",
                name = "Spec.txt",
                mimeType = "text/plain",
                sizeBytes = oldFile.length(),
                remoteVersion = 2,
                localCachePath = oldFile.absolutePath,
                isOfflinePinned = true,
                syncStatus = SyncStatus.SYNCED.name
            )
        )
        db.offlineCacheDao().upsert(
            CachedFileEntity(
                fileId = "f-stale",
                localPath = oldFile.absolutePath,
                mimeType = "text/plain",
                sizeBytes = oldFile.length(),
                cachedVersion = 1,
                isPinned = true,
                status = OfflineCacheStatus.CACHED.name
            )
        )

        db.driveDao().upsert(
            FileItemEntity(
                id = "f-missing",
                name = "Gone.txt",
                mimeType = "text/plain",
                remoteVersion = 1,
                isOfflinePinned = true,
                syncStatus = SyncStatus.SYNCED.name
            )
        )
        db.offlineCacheDao().upsert(
            CachedFileEntity(
                fileId = "f-missing",
                mimeType = "text/plain",
                isPinned = true,
                cachedVersion = 1,
                status = OfflineCacheStatus.QUEUED.name
            )
        )

        // First run: 500 keeps stale file readable and schedules retry; 404 is non-retryable FAILED
        val firstRun = OfflineCacheWorker.executeCacheSync(context)
        assertEquals(ListenableWorker.Result.retry(), firstRun)

        val after500 = db.offlineCacheDao().getByFileId("f-stale")
        assertEquals(OfflineCacheStatus.STALE.name, after500?.status)
        assertEquals(1, after500?.retryCount)
        assertEquals("Original version 1", oldFile.readText())

        val missingEntry = db.offlineCacheDao().getByFileId("f-missing")
        assertEquals(OfflineCacheStatus.FAILED.name, missingEntry?.status)
        assertEquals(OfflineCacheWorker.MAX_RETRIES, missingEntry?.retryCount)

        // Second run: server recovers with 200 and updates cached file atomically
        statusCode.set(200)
        val secondRun = OfflineCacheWorker.executeCacheSync(context)
        assertEquals(ListenableWorker.Result.success(), secondRun)

        val after200 = db.offlineCacheDao().getByFileId("f-stale")
        assertEquals(OfflineCacheStatus.CACHED.name, after200?.status)
        assertEquals(2, after200?.cachedVersion)
        assertEquals(0, after200?.retryCount)
        assertEquals("Updated version 2", oldFile.readText())
    }

    @Test
    fun offlineCacheWorker_enforcesLruLimitOnlyOnNonPinnedEntriesAndRequeuesMissingPins() = runBlocking {
        repo.prefs.saveServerSession("http://127.0.0.1:1", "alice", "Alice", "tok-1")
        repo.prefs.setLruCacheLimitBytes(150L)

        val pinnedDisk = File(vaultDir, "f-pin").apply { writeBytes(ByteArray(200)) }
        val oldDisk = File(vaultDir, "f-old").apply { writeBytes(ByteArray(120)) }
        val newDisk = File(vaultDir, "f-new").apply { writeBytes(ByteArray(100)) }

        val now = System.currentTimeMillis()
        db.driveDao().upsert(
            FileItemEntity(
                id = "f-pin", name = "Pin.bin", sizeBytes = 200, remoteVersion = 1,
                localCachePath = pinnedDisk.absolutePath, isOfflinePinned = true,
                syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = now - 50_000
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "f-old", name = "Old.bin", sizeBytes = 120, remoteVersion = 1,
                localCachePath = oldDisk.absolutePath, isOfflinePinned = false,
                syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = now - 40_000
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "f-new", name = "New.bin", sizeBytes = 100, remoteVersion = 1,
                localCachePath = newDisk.absolutePath, isOfflinePinned = false,
                syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = now - 1_000
            )
        )
        db.driveDao().upsert(
            FileItemEntity(
                id = "f-lost-pin", name = "Lost.bin", sizeBytes = 50, remoteVersion = 1,
                localCachePath = File(vaultDir, "missing.bin").absolutePath, isOfflinePinned = true,
                syncStatus = SyncStatus.SYNCED.name, lastAccessedAt = now
            )
        )

        db.offlineCacheDao().upsertAll(
            listOf(
                CachedFileEntity(
                    fileId = "f-pin", localPath = pinnedDisk.absolutePath, sizeBytes = 200,
                    cachedVersion = 1, isPinned = true, status = OfflineCacheStatus.CACHED.name,
                    lastAccessedAt = now - 50_000
                ),
                CachedFileEntity(
                    fileId = "f-old", localPath = oldDisk.absolutePath, sizeBytes = 120,
                    cachedVersion = 1, isPinned = false, status = OfflineCacheStatus.CACHED.name,
                    lastAccessedAt = now - 40_000
                ),
                CachedFileEntity(
                    fileId = "f-new", localPath = newDisk.absolutePath, sizeBytes = 100,
                    cachedVersion = 1, isPinned = false, status = OfflineCacheStatus.CACHED.name,
                    lastAccessedAt = now - 1_000
                ),
                CachedFileEntity(
                    fileId = "f-lost-pin", localPath = File(vaultDir, "missing.bin").absolutePath,
                    sizeBytes = 50, cachedVersion = 1, isPinned = true,
                    status = OfflineCacheStatus.CACHED.name, lastAccessedAt = now
                )
            )
        )

        OfflineCacheWorker.executeCacheSync(context)

        // Pinned entry must never be evicted even when older and larger than LRU cap
        assertTrue(pinnedDisk.exists())
        assertNotNull(db.offlineCacheDao().getByFileId("f-pin"))

        // Oldest non-pinned entry evicted to bring non-pinned total (220 -> 100) under 150B cap
        assertFalse(oldDisk.exists())
        assertNull(db.offlineCacheDao().getByFileId("f-old"))
        assertNull(db.driveDao().getById("f-old")?.localCachePath)
        assertTrue(newDisk.exists())
        assertNotNull(db.offlineCacheDao().getByFileId("f-new"))

        // Missing pinned file is re-queued (then attempted and marked FAILED/retry while port 1 is unreachable)
        val lostPin = db.offlineCacheDao().getByFileId("f-lost-pin")
        assertNotNull(lostPin)
        assertTrue(lostPin!!.isPinned)
        assertTrue(lostPin.status == OfflineCacheStatus.QUEUED.name || lostPin.status == OfflineCacheStatus.FAILED.name)
    }

    @Test
    fun toggleOfflinePin_queuesWhenOfflineAndEnsureCachedServesExistingCopy() = runBlocking {
        // Point to an unreachable port to simulate offline mode
        repo.prefs.saveServerSession("http://127.0.0.1:1", "alice", "Alice", "tok-1")

        val uncached = FileItemEntity(
            id = "f-offline-pin",
            name = "Plan.pdf",
            mimeType = "application/pdf",
            sizeBytes = 1024,
            remoteVersion = 1,
            isOfflinePinned = false,
            syncStatus = SyncStatus.SYNCED.name
        )
        val cachedDisk = File(vaultDir, "f-ready").apply { writeText("Available offline") }
        val cachedItem = FileItemEntity(
            id = "f-ready",
            name = "Ready.txt",
            mimeType = "text/plain",
            sizeBytes = cachedDisk.length(),
            remoteVersion = 1,
            localCachePath = cachedDisk.absolutePath,
            isOfflinePinned = true,
            syncStatus = SyncStatus.SYNCED.name
        )
        db.driveDao().upsert(uncached)
        db.driveDao().upsert(cachedItem)
        db.offlineCacheDao().upsert(
            CachedFileEntity(
                fileId = "f-ready",
                localPath = cachedDisk.absolutePath,
                mimeType = "text/plain",
                sizeBytes = cachedDisk.length(),
                cachedVersion = 1,
                isPinned = true,
                status = OfflineCacheStatus.CACHED.name
            )
        )

        val pinResult = repo.toggleOfflinePin(uncached.id)
        assertTrue(pinResult.isSuccess)
        assertTrue(pinResult.getOrThrow())
        assertTrue(db.driveDao().getById("f-offline-pin")?.isOfflinePinned == true)
        assertEquals(OfflineCacheStatus.QUEUED.name, db.offlineCacheDao().getByFileId("f-offline-pin")?.status)

        val served = repo.ensureCachedFile(cachedItem).getOrThrow()
        assertEquals(cachedDisk.absolutePath, served.absolutePath)
        assertEquals("Available offline", served.readText())
    }

    @Test
    fun offlineCacheStatusBanner_rendersOfflineCountsAndHandlesRefreshClick() {
        var refreshClicks = 0
        val summary = OfflineCacheSummary(
            totalCachedCount = 4,
            pinnedCount = 3,
            queuedCount = 2,
            downloadingCount = 0,
            staleCount = 1,
            failedCount = 1,
            totalCachedBytes = 2048L
        )
        composeRule.setContent {
            PocketDriveTheme {
                OfflineCacheStatusBanner(
                    summary = summary,
                    isOnline = false,
                    showRefreshButton = true,
                    onRefreshClick = { refreshClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("offline_cache_status_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Offline mode · 4 ready").assertIsDisplayed()
        composeRule.onNodeWithText("3 pinned · 2 queued · 1 update pending · 1 retry pending").assertIsDisplayed()
        composeRule.onNodeWithTag("refresh_offline_cache_btn").assertIsDisplayed().performClick()
        assertEquals(1, refreshClicks)
    }
}
