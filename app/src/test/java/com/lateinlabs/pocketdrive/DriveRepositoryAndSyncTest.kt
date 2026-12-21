package com.lateinlabs.pocketdrive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncOpEntity
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.data.local.SyncOpType
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.network.NetworkProfile
import com.lateinlabs.pocketdrive.data.network.NetworkQualityManager
import com.lateinlabs.pocketdrive.data.network.NetworkStatusSnapshot
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.sync.DriveSyncWorker
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileInputStream
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveRepositoryAndSyncTest {

    private lateinit var context: Context
    private lateinit var repo: DriveRepository
    private lateinit var db: AppDatabase
    private var server: HttpServer? = null

    @Before
    fun setUp() {
        runBlocking {
            context = ApplicationProvider.getApplicationContext()
            db = AppDatabase.getInstance(context)
            db.driveDao().clearAllSyncOps()
            db.driveDao().clearAllFiles()
            repo = DriveRepository(context)
            repo.prefs.disconnectServer()
            File(context.filesDir, "vault").deleteRecursively()
            File(context.filesDir, "vault").mkdirs()
        }
    }

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
    }

    @Test
    fun folderTrashCascade_andRestoreChildWhileParentTrashedMovesToRoot() = runBlocking {
        val parent = repo.createFolder("Projects", null)
        val childFolder = repo.createFolder("Mobile", parent.id)
        val note = repo.createTextNote("Design", "Architecture notes", childFolder.id)

        assertTrue(repo.moveToTrash(parent.id))

        val dao = db.driveDao()
        assertTrue(dao.getById(parent.id)!!.isTrashed)
        assertTrue(dao.getById(childFolder.id)!!.isTrashed)
        assertTrue(dao.getById(note.id)!!.isTrashed)

        // Restoring child note while ancestor folder remains trashed must promote it to Root
        assertTrue(repo.restoreFromTrash(note.id))
        val restored = dao.getById(note.id)!!
        assertFalse(restored.isTrashed)
        assertNull(restored.parentId)

        // Restoring parent restores remaining subfolder cleanly
        assertTrue(repo.restoreFromTrash(parent.id))
        assertFalse(dao.getById(parent.id)!!.isTrashed)
        assertFalse(dao.getById(childFolder.id)!!.isTrashed)
    }

    @Test
    fun moveAndRename_rejectInvalidTargetsCyclesAndBlankNames() = runBlocking {
        val folderA = repo.createFolder("A", null)
        val folderB = repo.createFolder("B", folderA.id)
        val trashedFolder = repo.createFolder("TrashedDest", null)
        repo.moveToTrash(trashedFolder.id)

        // Cycle prevention
        val selfMove = repo.moveItem(folderA.id, folderA.id)
        assertTrue(selfMove.isFailure)

        val childMove = repo.moveItem(folderA.id, folderB.id)
        assertTrue(childMove.isFailure)

        // Moving into trashed folder rejected
        val trashMove = repo.moveItem(folderB.id, trashedFolder.id)
        assertTrue(trashMove.isFailure)

        // Blank rename rejected, valid rename sanitized
        assertTrue(repo.renameItem(folderA.id, "   ").isFailure)
        val renamed = repo.renameItem(folderA.id, "Docs/2026")
        assertTrue(renamed.isSuccess)
        assertEquals("Docs_2026", db.driveDao().getById(folderA.id)!!.name)
    }

    @Test
    fun makeCopy_duplicatesContentAndClearsShareMetadata() = runBlocking {
        val note = repo.createTextNote("Checklist", "Item 1\nItem 2", null)
        db.driveDao().upsert(
            note.copy(
                isStarred = true,
                shareToken = "old-token",
                shareUrl = "https://example.com/s/old-token"
            )
        )

        val copyResult = repo.makeCopy(note.id)
        assertTrue(copyResult.isSuccess)
        val copy = copyResult.getOrThrow()

        assertNotEquals(note.id, copy.id)
        assertEquals("Copy of Checklist.md", copy.name)
        assertFalse(copy.isStarred)
        assertNull(copy.shareToken)
        assertNull(copy.shareUrl)
        assertNotNull(copy.localCachePath)
        assertEquals("Item 1\nItem 2", File(copy.localCachePath!!).readText())
    }

    @Test
    fun deleteForever_onFolderDeletesLocalCacheAndDescendantSyncOps() = runBlocking {
        repo.prefs.saveServerSession("http://127.0.0.1:9999", "alex", "Alex", "tok")
        val folder = repo.createFolder("TempDir", null)
        val note = repo.createTextNote("Scratch", "hello", folder.id)
        val cachedFile = File(note.localCachePath!!)
        assertTrue(cachedFile.exists())

        // Both CREATE_FOLDER and UPLOAD ops should exist before deletion
        val beforeOps = db.driveDao().getPendingSyncOps()
        assertTrue(beforeOps.any { it.fileId == folder.id })
        assertTrue(beforeOps.any { it.fileId == note.id })

        repo.deleteForever(folder.id)

        assertNull(db.driveDao().getById(folder.id))
        assertNull(db.driveDao().getById(note.id))
        assertFalse(cachedFile.exists())

        val afterOps = db.driveDao().getPendingSyncOps()
        // Descendant UPLOAD op must be removed so worker never hits 404/orphan failure
        assertFalse(afterOps.any { it.fileId == note.id && it.operationType == SyncOpType.UPLOAD.name })
        // Only the folder DELETE_FOREVER remains queued
        assertTrue(afterOps.any { it.fileId == folder.id && it.operationType == SyncOpType.DELETE_FOREVER.name })
    }

    @Test
    fun syncWorker_handlesChunkedUploadsConcurrentMutationsAndStaleRunningRecovery() = runBlocking {
        val requestsLog = CopyOnWriteArrayList<String>()
        val uploadedChunks = CopyOnWriteArrayList<Int>()
        var injectedMidSyncFileId: String? = null
        var deleteReturnCode = 404

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.executor = Executors.newCachedThreadPool()

        fun HttpExchange.sendJson(code: Int, json: String) {
            val bytes = json.toByteArray(Charsets.UTF_8)
            responseHeaders.add("Content-Type", "application/json")
            sendResponseHeaders(code, bytes.size.toLong())
            responseBody.use { it.write(bytes) }
        }

        http.createContext("/api/") { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            requestsLog += "$method $path"

            when {
                path == "/api/health" -> ex.sendJson(200, """{"ok":true,"version":"1.1.0"}""")
                path == "/api/auth/login" -> ex.sendJson(
                    200,
                    """{"token":"jwt-test-token","user":{"id":"u1","username":"alex","displayName":"Alex","role":"admin"}}"""
                )
                path == "/api/quota" -> ex.sendJson(
                    200,
                    """{"usedBytes":5242880,"totalBytes":1073741824,"fileCount":2,"folderCount":1}"""
                )
                path == "/api/folders" && method == "POST" -> {
                    val body = JSONObject(ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8))
                    ex.sendJson(
                        201,
                        JSONObject()
                            .put("id", body.getString("id"))
                            .put("name", body.getString("name"))
                            .put("isFolder", true)
                            .put("mimeType", "inode/directory")
                            .put("version", 1)
                            .put("createdAt", 1000L)
                            .put("updatedAt", 1000L)
                            .toString()
                    )
                }
                path == "/api/files/upload" && method == "POST" -> {
                    ex.requestBody.use { it.readBytes() }
                    ex.sendJson(
                        201,
                        """{"id":"small-1","name":"Small.md","isFolder":false,"mimeType":"text/markdown","sizeBytes":5,"version":1,"createdAt":1000,"updatedAt":1000}"""
                    )
                }
                path == "/api/files/upload-init" && method == "POST" -> {
                    val body = JSONObject(ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8))
                    ex.sendJson(
                        201,
                        JSONObject()
                            .put("uploadId", "sess-1")
                            .put("fileId", body.getString("id"))
                            .put("receivedBytes", 0)
                            .toString()
                    )
                }
                path.startsWith("/api/files/upload-chunk/") && method == "PUT" -> {
                    val bytes = ex.requestBody.use { it.readBytes() }
                    uploadedChunks += bytes.size
                    ex.sendJson(200, """{"uploadId":"sess-1","receivedBytes":${uploadedChunks.sum()}}""")
                }
                path.startsWith("/api/files/upload-complete/") && method == "POST" -> {
                    ex.requestBody.use { it.readBytes() }
                    val total = uploadedChunks.sum().toLong()
                    ex.sendJson(
                        201,
                        """{"id":"big-file-1","name":"BigBlob.bin","isFolder":false,"mimeType":"application/octet-stream","sizeBytes":$total,"version":1,"createdAt":1000,"updatedAt":2000}"""
                    )
                }
                path.startsWith("/api/files/") && method == "DELETE" -> {
                    ex.requestBody.use { it.readBytes() }
                    ex.sendJson(deleteReturnCode, """{"deleted":true}""")
                }
                path == "/api/files" && method == "GET" -> {
                    // Simulate race condition: user creates a brand-new offline note while listFiles() is in flight!
                    if (injectedMidSyncFileId == null) {
                        runBlocking {
                            val concurrent = repo.createTextNote("MidSyncNote", "Don't wipe me!", null)
                            injectedMidSyncFileId = concurrent.id
                        }
                    }
                    val arr = JSONArray().put(
                        JSONObject()
                            .put("id", "remote-existing")
                            .put("name", "ServerDoc.pdf")
                            .put("isFolder", false)
                            .put("mimeType", "application/pdf")
                            .put("sizeBytes", 2048)
                            .put("version", 1)
                            .put("createdAt", 1000L)
                            .put("updatedAt", 1500L)
                    )
                    ex.sendJson(200, JSONObject().put("items", arr).put("serverTime", 2000L).toString())
                }
                else -> ex.sendJson(404, """{"error":"Not found"}""")
            }
        }
        http.start()
        server = http

        val baseUrl = "http://127.0.0.1:${http.address.port}"
        val connectRes = repo.connectWithCredentials(baseUrl, "alex", "secret123", isRegister = false, adminPasscode = null)
        assertTrue(connectRes.isSuccess)
        assertEquals(StorageMode.SELF_HOSTED, repo.prefs.getConfig().activeMode)

        // Create a >4MB file to exercise chunked upload path (2MB chunks -> 3 chunks for 4.5MB)
        val bigFile = File(File(context.filesDir, "vault"), "big-file-1")
        bigFile.writeBytes(ByteArray(4_600_000) { 0x41 })
        val bigEntity = com.lateinlabs.pocketdrive.data.local.FileItemEntity(
            id = "big-file-1",
            name = "BigBlob.bin",
            mimeType = "application/octet-stream",
            sizeBytes = bigFile.length(),
            localCachePath = bigFile.absolutePath,
            syncStatus = SyncStatus.PENDING_UPLOAD.name
        )
        db.driveDao().upsert(bigEntity)
        db.driveDao().insertSyncOp(
            SyncOpEntity(
                fileId = "big-file-1",
                fileName = "BigBlob.bin",
                operationType = SyncOpType.UPLOAD.name,
                // Simulate an interrupted worker that left it in RUNNING state
                status = SyncOpStatus.RUNNING.name
            )
        )
        // Queue a DELETE_FOREVER that receives HTTP 404 (already deleted remotely -> must succeed)
        db.driveDao().insertSyncOp(
            SyncOpEntity(
                fileId = "gone-remotely",
                fileName = "Gone.txt",
                operationType = SyncOpType.DELETE_FOREVER.name
            )
        )

        val result = DriveSyncWorker.executeSync(context, runAttemptCount = 0)
        val failedOps = db.driveDao().getPendingSyncOps().filter { it.status == SyncOpStatus.FAILED.name }
        assertTrue("Unexpected failed ops: ${failedOps.map { it.operationType + ":" + it.lastError }}", failedOps.isEmpty())
        // Mid-sync note added during listFiles() leaves a pending op, so worker returns retry cleanly
        assertEquals(ListenableWorker.Result.retry(), result)

        // Verify chunked upload ran 3 chunks totaling 4,600,000 bytes
        assertEquals(listOf(2 * 1024 * 1024, 2 * 1024 * 1024, 4_600_000 - 4 * 1024 * 1024), uploadedChunks.toList())
        assertTrue(requestsLog.contains("POST /api/files/upload-init"))
        assertTrue(requestsLog.contains("POST /api/files/upload-complete/sess-1"))

        // Verify mid-sync local note was NOT clobbered by listFiles() merge!
        val preservedId = injectedMidSyncFileId!!
        assertNotNull(db.driveDao().getById(preservedId))
        assertNotNull(db.driveDao().getById("remote-existing"))

        // Second sync drains the mid-sync note and completes cleanly
        val secondResult = DriveSyncWorker.executeSync(context, runAttemptCount = 0)
        assertEquals(ListenableWorker.Result.success(), secondResult)
        assertTrue(db.driveDao().getPendingSyncOps().isEmpty())
    }

    @Test
    fun serverZipBundle_containsAllSixRequiredSelfHostFiles() = runBlocking {
        val zipRes = repo.createShareableServerZipFile()
        assertTrue(zipRes.isSuccess)
        val zipFile = zipRes.getOrThrow()
        assertTrue(zipFile.exists() && zipFile.length() > 1024)

        val entryNames = mutableSetOf<String>()
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryNames += entry.name
                entry = zis.nextEntry
            }
        }

        val expected = listOf(
            "pocketdrive-server/server.js",
            "pocketdrive-server/package.json",
            "pocketdrive-server/Dockerfile",
            "pocketdrive-server/docker-compose.yml",
            "pocketdrive-server/.env.example",
            "pocketdrive-server/README.md",
            "pocketdrive-server/contract.manifest.json",
            "pocketdrive-server/src/app.ts"
        )
        expected.forEach { assertTrue("Missing $it in ZIP: $entryNames", it in entryNames) }
    }

    @Test
    fun spamCascadeAndEmptySpam_excludesFromActiveAndRestoresCleanly() = runBlocking {
        val folder = repo.createFolder("Promo Folder", null)
        val child = repo.createTextNote("Offer", "Buy now", folder.id)
        val keep = repo.createTextNote("Important", "Keep safe", null)

        assertTrue(repo.markAsSpam(folder.id))
        val dao = db.driveDao()
        assertTrue(dao.getById(folder.id)!!.isSpam)
        assertTrue(dao.getById(child.id)!!.isSpam)
        assertFalse(dao.getById(keep.id)!!.isSpam)

        val activeIds = dao.observeAllActive().first().map { it.id }
        assertFalse(folder.id in activeIds)
        assertFalse(child.id in activeIds)
        assertTrue(keep.id in activeIds)

        // Removing child from spam while parent remains spam promotes child to root
        assertTrue(repo.removeFromSpam(child.id))
        val restoredChild = dao.getById(child.id)!!
        assertFalse(restoredChild.isSpam)
        assertNull(restoredChild.parentId)

        // Empty spam deletes remaining spam folder while leaving non-spam items intact
        repo.emptySpam()
        assertNull(dao.getById(folder.id))
        assertNotNull(dao.getById(child.id))
        assertNotNull(dao.getById(keep.id))
        assertTrue(repo.spamFlow.first().isEmpty())
    }

    @Test
    fun networkQualityManager_resolvesAdaptiveQualityAcrossNetworkStates() {
        val configRespectOn = ServerConfig(
            downloadQualityWifi = DownloadQuality.ORIGINAL,
            downloadQualityMetered = DownloadQuality.MEDIUM,
            respectSystemDataSaver = true
        )
        val configRespectOff = configRespectOn.copy(respectSystemDataSaver = false)

        val wifiSnap = NetworkStatusSnapshot(profile = NetworkProfile.UNMETERED_WIFI, isMetered = false)
        val meteredSnap = NetworkStatusSnapshot(profile = NetworkProfile.CELLULAR_OR_METERED, isMetered = true)
        val dataSaverSnap = NetworkStatusSnapshot(profile = NetworkProfile.DATA_SAVER_ACTIVE, isMetered = true, isDataSaverOn = true)
        val roamingSnap = NetworkStatusSnapshot(profile = NetworkProfile.CELLULAR_OR_METERED, isMetered = true, isRoaming = true)

        assertEquals(DownloadQuality.ORIGINAL, NetworkQualityManager.resolveDownloadQuality(configRespectOn, wifiSnap))
        assertEquals(DownloadQuality.MEDIUM, NetworkQualityManager.resolveDownloadQuality(configRespectOn, meteredSnap))
        assertEquals(DownloadQuality.LOW, NetworkQualityManager.resolveDownloadQuality(configRespectOn, dataSaverSnap))
        assertEquals(DownloadQuality.LOW, NetworkQualityManager.resolveDownloadQuality(configRespectOn, roamingSnap))

        // When respecting Android Data Saver is turned off, user's metered preference is honored
        assertEquals(DownloadQuality.MEDIUM, NetworkQualityManager.resolveDownloadQuality(configRespectOff, dataSaverSnap))
        assertEquals(DownloadQuality.MEDIUM, NetworkQualityManager.resolveDownloadQuality(configRespectOff, roamingSnap))
    }

    @Test
    fun versionHistory_snapshotsOnSaveAndRestoresPreviousContent() = runBlocking {
        val note = repo.createTextNote("Spec.md", "v1 body", null)
        assertTrue(repo.updateTextContent(note.id, "v2 body").isSuccess)
        assertTrue(repo.updateTextContent(note.id, "v3 body").isSuccess)

        val versions = repo.listFileVersions(note.id).getOrThrow()
        assertTrue("Expected at least 2 saved snapshots, got ${versions.size}", versions.size >= 2)
        val oldest = versions.minByOrNull { it.version }!!

        val restored = repo.restoreFileVersion(note.id, oldest).getOrThrow()
        assertEquals("v1 body", File(restored.localCachePath!!).readText())
    }

    @Test
    fun resolveConflict_supportsKeepBothAndKeepMine() = runBlocking {
        val note = repo.createTextNote("Roadmap.md", "server text", null)
        db.driveDao().upsert(note.copy(syncStatus = SyncStatus.CONFLICT.name))

        val copyResult = repo.resolveConflict(
            fileId = note.id,
            choice = com.lateinlabs.pocketdrive.data.repository.ConflictChoice.KEEP_BOTH,
            localContent = "my conflicting edits"
        ).getOrThrow()
        assertTrue(copyResult.name.contains("(Local Copy)"))
        assertEquals("my conflicting edits", File(copyResult.localCachePath!!).readText())

        // KEEP_MINE overwrites target content cleanly and clears CONFLICT status
        repo.prefs.saveServerSession("http://127.0.0.1:9999", "alex", "Alex", "tok")
        val kept = repo.resolveConflict(
            fileId = note.id,
            choice = com.lateinlabs.pocketdrive.data.repository.ConflictChoice.KEEP_MINE,
            localContent = "my winning edits"
        ).getOrThrow()
        assertEquals("my winning edits", File(kept.localCachePath!!).readText())
        assertEquals(SyncStatus.PENDING_MUTATION.name, kept.syncStatus)
        val ops = db.driveDao().getPendingSyncOps()
        assertTrue(ops.any { it.fileId == note.id && it.operationType == SyncOpType.UPDATE_CONTENT.name && it.payloadJson.contains("forceOverwrite") })
    }

    @Test
    fun autoPurgeExpiredTrashAndSpam_removesOnlyItemsOlderThan30Days() = runBlocking {
        val dao = db.driveDao()
        val oldTrash = repo.createTextNote("OldTrash.md", "old", null)
        val oldSpam = repo.createTextNote("OldSpam.md", "spam", null)
        val freshTrash = repo.createTextNote("FreshTrash.md", "fresh", null)

        val fortyDaysAgo = System.currentTimeMillis() - (40L * 24L * 60L * 60L * 1000L)
        dao.upsert(oldTrash.copy(isTrashed = true, trashedAt = fortyDaysAgo, updatedAt = fortyDaysAgo))
        dao.upsert(oldSpam.copy(isSpam = true, spamAt = fortyDaysAgo, updatedAt = fortyDaysAgo))
        dao.upsert(freshTrash.copy(isTrashed = true, trashedAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))

        val purgedCount = repo.autoPurgeExpiredTrashAndSpam(30)
        assertEquals(2, purgedCount)
        assertNull(dao.getById(oldTrash.id))
        assertNull(dao.getById(oldSpam.id))
        assertNotNull(dao.getById(freshTrash.id))
    }
}
