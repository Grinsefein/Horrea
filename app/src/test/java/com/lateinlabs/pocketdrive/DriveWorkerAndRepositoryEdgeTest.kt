package com.lateinlabs.pocketdrive

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.lateinlabs.pocketdrive.data.local.AppDatabase
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.ShareQuality
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.local.SyncOpEntity
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.data.local.SyncOpType
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.sync.DriveSyncScheduler
import com.lateinlabs.pocketdrive.data.sync.DriveSyncWorker
import com.lateinlabs.pocketdrive.ui.screens.StorageCategoryKind
import com.lateinlabs.pocketdrive.ui.screens.classifyFileStorageCategory
import com.lateinlabs.pocketdrive.ui.screens.computeStorageBreakdown
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveWorkerAndRepositoryEdgeTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: DriveRepository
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

    private fun startMockServer(handler: (HttpExchange) -> Unit): String {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.executor = Executors.newCachedThreadPool()
        http.createContext("/") { ex -> handler(ex) }
        http.start()
        server = http
        return "http://127.0.0.1:${http.address.port}"
    }

    private fun HttpExchange.sendJson(code: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Test
    fun importFromUri_savesContentDetectsMimeAndCleansUpOnStreamFailure() = runBlocking {
        val src = File(context.cacheDir, "sample-report.pdf")
        src.writeBytes("%PDF-1.4\nhello".toByteArray())

        val imported = repo.importFromUri(Uri.fromFile(src), parentId = null).getOrThrow()
        assertEquals("sample-report.pdf", imported.name)
        assertEquals("application/pdf", imported.mimeType)
        assertEquals(SyncStatus.SYNCED.name, imported.syncStatus)
        assertTrue(File(imported.localCachePath!!).exists())

        // Missing file URI must fail cleanly without leaving orphan vault files
        val vaultBefore = File(context.filesDir, "vault").listFiles()?.size ?: 0
        val failed = repo.importFromUri(Uri.fromFile(File(context.cacheDir, "does-not-exist.bin")), null)
        assertTrue(failed.isFailure)
        val vaultAfter = File(context.filesDir, "vault").listFiles()?.size ?: 0
        assertEquals(vaultBefore, vaultAfter)
    }

    @Test
    fun offlinePinEnsureCachedAndExport_downloadsCachesAvoidsRedownloadAndUnpins() = runBlocking {
        val downloadCalls = AtomicInteger(0)
        val remotePayload = "Remote encrypted-style content!".toByteArray()

        val baseUrl = startMockServer { ex ->
            ex.requestBody.use { it.readBytes() }
            when (ex.requestURI.path) {
                "/api/files/rem-1/download" -> {
                    downloadCalls.incrementAndGet()
                    ex.responseHeaders.add("Content-Type", "text/plain")
                    ex.sendResponseHeaders(200, remotePayload.size.toLong())
                    ex.responseBody.use { it.write(remotePayload) }
                }
                else -> ex.sendJson(404, """{"error":"not found"}""")
            }
        }
        repo.prefs.saveServerSession(baseUrl, "alex", "Alex", "tok-1")

        val remoteStub = FileItemEntity(
            id = "rem-1",
            name = "RemoteNote.txt",
            mimeType = "text/plain",
            sizeBytes = remotePayload.size.toLong(),
            isOfflinePinned = false,
            localCachePath = null
        )
        val folderStub = FileItemEntity(id = "dir-1", name = "Folder", isFolder = true)
        db.driveDao().upsertAll(listOf(remoteStub, folderStub))

        // Folders cannot be pinned
        assertTrue(repo.toggleOfflinePin("dir-1").isFailure)

        // Pinning downloads once to vault
        val pinned = repo.toggleOfflinePin("rem-1").getOrThrow()
        assertTrue(pinned)
        assertEquals(1, downloadCalls.get())
        val updated = db.driveDao().getById("rem-1")!!
        val cachedFile = File(updated.localCachePath!!)
        assertTrue(cachedFile.exists())
        assertEquals("Remote encrypted-style content!", cachedFile.readText())

        // ensureCachedFile uses existing cache without re-downloading
        val hit = repo.ensureCachedFile(updated).getOrThrow()
        assertEquals(cachedFile.absolutePath, hit.absolutePath)
        assertEquals(1, downloadCalls.get())

        // exportItemToUri writes exact bytes
        val exportOut = File(context.cacheDir, "exported.txt")
        assertTrue(repo.exportItemToUri(updated, Uri.fromFile(exportOut)).isSuccess)
        assertEquals("Remote encrypted-style content!", exportOut.readText())

        // Unpinning in SELF_HOSTED deletes cached copy and clears localCachePath
        val unpinned = repo.toggleOfflinePin("rem-1").getOrThrow()
        assertFalse(unpinned)
        assertFalse(cachedFile.exists())
        assertNull(db.driveDao().getById("rem-1")!!.localCachePath)
    }

    @Test
    fun qrPairingSharesBatchFallbackAndDisconnect_manageStateAndSyncQueue() = runBlocking {
        // Sharing in LOCAL_VAULT mode must return informative failure
        val localNote = repo.createTextNote("LocalOnly", "Body", null)
        assertTrue(repo.createPublicShareLink(localNote.id, 24).isFailure)

        // Invalid QR rejected
        assertTrue(repo.connectWithQrPayload("""{"type":"other","url":"http://x","pairCode":"1"}""").isFailure)

        val requests = CopyOnWriteArrayList<String>()
        val baseUrl = startMockServer { ex ->
            ex.requestBody.use { it.readBytes() }
            requests += "${ex.requestMethod} ${ex.requestURI.path}"
            when {
                ex.requestURI.path == "/api/auth/pair-exchange" ->
                    ex.sendJson(200, """{"token":"qr-jwt","user":{"id":"u1","username":"qruser","displayName":"QR User","role":"admin"}}""")
                ex.requestURI.path == "/api/shares" ->
                    ex.sendJson(201, """{"id":"s1","fileId":"${localNote.id}","token":"pub-1","publicUrl":"http://srv/s/pub-1","createdAt":100}""")
                ex.requestURI.path == "/api/shares/${localNote.id}" && ex.requestMethod == "DELETE" ->
                    ex.sendJson(200, """{"revoked":true}""")
                ex.requestURI.path == "/api/trash" && ex.requestMethod == "DELETE" ->
                    ex.sendJson(200, """{"emptied":true}""")
                else -> ex.sendJson(404, """{"error":"nf"}""")
            }
        }

        // Valid QR pairing saves session and queues pre-existing localNote for UPLOAD
        val qrJson = """{"type":"pocketdrive_pair","url":"$baseUrl","pairCode":"CODE-99"}"""
        assertTrue(repo.connectWithQrPayload(qrJson).isSuccess)
        assertEquals(StorageMode.SELF_HOSTED, repo.prefs.getConfig().activeMode)
        assertTrue(db.driveDao().getPendingSyncOps().any { it.fileId == localNote.id && it.operationType == SyncOpType.UPLOAD.name })

        // Create & revoke public share link
        val shareUrl = repo.createPublicShareLink(localNote.id, 24).getOrThrow()
        assertEquals("http://srv/s/pub-1", shareUrl)
        assertEquals("pub-1", db.driveDao().getById(localNote.id)!!.shareToken)

        assertTrue(repo.revokePublicShareLink(localNote.id).isSuccess)
        assertNull(db.driveDao().getById(localNote.id)!!.shareToken)

        // Add remote-only uncached file and trashed file
        db.driveDao().upsert(
            FileItemEntity(id = "remote-only", name = "Cloud.bin", localCachePath = null, sizeBytes = 500)
        )
        val trashMe = repo.createTextNote("TrashMe", "bye", null)
        repo.moveToTrash(trashMe.id)
        repo.emptyTrash()
        assertNull(db.driveDao().getById(trashMe.id))
        assertTrue(requests.contains("DELETE /api/trash"))

        // Batch action fallback when server fails/unreachable queues sync ops offline
        server?.stop(0)
        server = null
        assertTrue(repo.batchAction(listOf(localNote.id), "star").isSuccess)
        assertTrue(db.driveDao().getById(localNote.id)!!.isStarred)
        assertTrue(db.driveDao().getPendingSyncOps().any { it.fileId == localNote.id && it.operationType == SyncOpType.STAR.name })

        // Disconnecting wipes ops and uncached remote stubs, keeping cached local files
        repo.disconnectServer()
        assertEquals(StorageMode.LOCAL_VAULT, repo.prefs.getConfig().activeMode)
        assertTrue(db.driveDao().getPendingSyncOps().isEmpty())
        assertNull(db.driveDao().getById("remote-only"))
        assertNotNull(db.driveDao().getById(localNote.id))
    }

    @Test
    fun syncWorker_runsAllOpTypesHandlesRetriesDependentCopyAndRemoteDeletes() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        var failRenameWith500 = true
        var listReturnsRemoteCacheVictim = false

        val baseUrl = startMockServer { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            ex.requestBody.use { it.readBytes() }
            requests += "$method $path"

            when {
                path == "/api/folders" && method == "POST" ->
                    ex.sendJson(201, """{"id":"f-1","name":"Docs","isFolder":true,"version":1,"updatedAt":200}""")
                path == "/api/files/upload" && method == "POST" ->
                    ex.sendJson(201, """{"id":"n-1","name":"Notes.md","mimeType":"text/markdown","sizeBytes":10,"version":1,"updatedAt":210}""")
                path == "/api/files/n-1/content" && method == "PUT" ->
                    ex.sendJson(200, """{"id":"n-1","name":"Notes.md","mimeType":"text/markdown","sizeBytes":14,"version":2,"updatedAt":220}""")
                path == "/api/files/n-1/copy" && method == "POST" ->
                    ex.sendJson(201, """{"id":"n-copy","name":"Copy of Notes.md","mimeType":"text/markdown","sizeBytes":14,"version":1,"updatedAt":230}""")
                path == "/api/files/n-1" && method == "PATCH" -> {
                    if (failRenameWith500) {
                        ex.sendJson(500, """{"error":"transient error"}""")
                    } else {
                        ex.sendJson(200, """{"id":"n-1","name":"Renamed.md","version":3,"updatedAt":240}""")
                    }
                }
                path == "/api/files/missing-del" && method == "DELETE" ->
                    ex.sendJson(404, """{"error":"already deleted"}""")
                path == "/api/files" && method == "GET" -> {
                    val arr = JSONArray().put(
                        JSONObject().put("id", "n-1").put("name", "Renamed.md").put("isFolder", false)
                            .put("mimeType", "text/markdown").put("sizeBytes", 14).put("version", 3)
                            .put("createdAt", 100L).put("updatedAt", 240L)
                    )
                    if (listReturnsRemoteCacheVictim) {
                        // Omitting "stale-remote-cached" forces sync merge to evict it + delete its cached file
                    }
                    ex.sendJson(200, JSONObject().put("items", arr).put("serverTime", 300L).toString())
                }
                path == "/api/quota" && method == "GET" ->
                    ex.sendJson(200, """{"usedBytes":14,"totalBytes":1073741824,"fileCount":1,"folderCount":0}""")
                else -> ex.sendJson(404, """{"error":"nf"}""")
            }
        }

        // Verify LOCAL_VAULT short-circuits with 0 requests
        assertEquals(ListenableWorker.Result.success(), DriveSyncWorker.executeSync(context))
        assertTrue(requests.isEmpty())

        repo.prefs.saveServerSession(baseUrl, "alex", "Alex", "tok-sync")

        val noteFile = File(File(context.filesDir, "vault"), "n-1").apply { writeText("v2 body text!!") }
        val staleCacheFile = File(File(context.filesDir, "vault"), "stale-remote-cached").apply { writeText("old cached") }

        db.driveDao().upsertAll(
            listOf(
                FileItemEntity(id = "f-1", name = "Docs", isFolder = true, syncStatus = SyncStatus.PENDING_MUTATION.name),
                FileItemEntity(
                    id = "n-1",
                    name = "Notes.md",
                    mimeType = "text/markdown",
                    sizeBytes = noteFile.length(),
                    localCachePath = noteFile.absolutePath,
                    syncStatus = SyncStatus.PENDING_UPLOAD.name
                ),
                FileItemEntity(id = "n-copy", name = "Copy of Notes.md", syncStatus = SyncStatus.PENDING_MUTATION.name),
                FileItemEntity(
                    id = "stale-remote-cached",
                    name = "DeletedElsewhere.txt",
                    localCachePath = staleCacheFile.absolutePath,
                    syncStatus = SyncStatus.SYNCED.name
                )
            )
        )

        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "f-1", fileName = "Docs", operationType = SyncOpType.CREATE_FOLDER.name, createdAt = 1L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Notes.md", operationType = SyncOpType.UPLOAD.name, createdAt = 2L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Notes.md", operationType = SyncOpType.UPDATE_CONTENT.name, createdAt = 3L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Renamed.md", operationType = SyncOpType.RENAME.name, payloadJson = """{"name":"Renamed.md"}""", createdAt = 4L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Notes.md", operationType = SyncOpType.MOVE.name, payloadJson = """{"parentId":null}""", createdAt = 5L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Notes.md", operationType = SyncOpType.STAR.name, payloadJson = """{"isStarred":true}""", createdAt = 6L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Notes.md", operationType = SyncOpType.TRASH.name, createdAt = 7L))
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "n-1", fileName = "Notes.md", operationType = SyncOpType.RESTORE.name, createdAt = 8L))
        db.driveDao().insertSyncOp(
            SyncOpEntity(
                fileId = "n-copy",
                fileName = "Copy of Notes.md",
                operationType = SyncOpType.COPY.name,
                payloadJson = """{"sourceId":"n-1","name":"Copy of Notes.md"}""",
                createdAt = 9L
            )
        )
        db.driveDao().insertSyncOp(SyncOpEntity(fileId = "missing-del", fileName = "Old.txt", operationType = SyncOpType.DELETE_FOREVER.name, createdAt = 10L))

        // First run fails on RENAME (500), skips remaining n-1 ops AND dependent n-copy COPY op, succeeds DELETE_FOREVER 404
        val res1 = DriveSyncWorker.executeSync(context, runAttemptCount = 0)
        assertEquals(ListenableWorker.Result.retry(), res1)
        val afterFirst = db.driveDao().getPendingSyncOps()
        assertTrue(afterFirst.any { it.operationType == SyncOpType.RENAME.name && it.status == SyncOpStatus.FAILED.name && it.retryCount == 1 })
        assertTrue(afterFirst.any { it.operationType == SyncOpType.COPY.name && it.status == SyncOpStatus.QUEUED.name })
        assertFalse(requests.contains("POST /api/files/n-1/copy"))

        // If max retry attempt reached while still failing, worker finishes with success() cleanly
        val resMaxAttempt = DriveSyncWorker.executeSync(context, runAttemptCount = 3)
        assertEquals(ListenableWorker.Result.success(), resMaxAttempt)

        // Retry after server recovers -> drains RENAME, MOVE, STAR, TRASH, RESTORE, and COPY, and cleans up stale cached file
        failRenameWith500 = false
        listReturnsRemoteCacheVictim = true
        repo.retryFailedSyncOps()
        val res2 = DriveSyncWorker.executeSync(context, runAttemptCount = 0)
        assertEquals(ListenableWorker.Result.success(), res2)
        assertTrue(db.driveDao().getPendingSyncOps().isEmpty())
        assertTrue(requests.contains("POST /api/files/n-1/copy"))
        assertNull(db.driveDao().getById("stale-remote-cached"))
        assertFalse(staleCacheFile.exists())
        assertEquals(1073741824L, repo.prefs.getConfig().quotaTotalBytes)
    }

    @Test
    fun syncScheduler_enqueuesUniqueWorkInWorkManager() {
        val op = DriveSyncScheduler.enqueueSync(context, requireNetwork = false)
        assertNotNull(op)
        op!!.result.get()
        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("pocketdrive_sync_work")
            .get()
        assertFalse(workInfos.isEmpty())
        val validStates = setOf(
            WorkInfo.State.ENQUEUED,
            WorkInfo.State.RUNNING,
            WorkInfo.State.BLOCKED,
            WorkInfo.State.SUCCEEDED
        )
        assertTrue(
            "Expected active or completed state, got ${workInfos.map { it.state }}",
            workInfos.any { it.state in validStates }
        )
    }

    @Test
    fun computeStorageBreakdown_classifiesCategoriesExcludesTrashAndRanksLargestFiles() {
        val files = listOf(
            FileItemEntity(id = "dir", name = "Folder", isFolder = true, sizeBytes = 99999L),
            FileItemEntity(id = "img", name = "Photo.jpg", mimeType = "image/jpeg", sizeBytes = 400L),
            FileItemEntity(id = "vid", name = "Clip.mp4", mimeType = "video/mp4", sizeBytes = 300L),
            FileItemEntity(id = "pdf", name = "Tax.pdf", mimeType = "application/pdf", sizeBytes = 200L),
            FileItemEntity(id = "aud", name = "Voice.m4a", mimeType = "audio/mp4", sizeBytes = 50L),
            FileItemEntity(id = "doc", name = "Notes.md", mimeType = "text/markdown", sizeBytes = 50L),
            FileItemEntity(id = "trashed", name = "Old.mp4", mimeType = "video/mp4", sizeBytes = 5000L, isTrashed = true)
        )

        assertEquals(StorageCategoryKind.PDFS, classifyFileStorageCategory(files[3]))
        val summary = computeStorageBreakdown(files)

        assertEquals(1000L, summary.totalIndexedBytes)
        val byKind = summary.slices.associateBy { it.kind }
        assertEquals(400L, byKind[StorageCategoryKind.IMAGES]!!.bytes)
        assertEquals(300L, byKind[StorageCategoryKind.VIDEOS]!!.bytes)
        assertEquals(200L, byKind[StorageCategoryKind.PDFS]!!.bytes)
        assertEquals(50L, byKind[StorageCategoryKind.AUDIO]!!.bytes)
        assertEquals(50L, byKind[StorageCategoryKind.OTHER]!!.bytes)
        assertEquals(0.4f, byKind[StorageCategoryKind.IMAGES]!!.fractionOfUsed, 0.001f)
        assertEquals(listOf("img", "vid", "pdf", "aud", "doc"), summary.largestFiles.map { it.id })
    }

    @Test
    fun multiUserSwitching_isolatesUserWorkspacesAndUpdatesDisplayName() = runBlocking {
        val baseUrl = startMockServer { ex ->
            val path = ex.requestURI.path
            val bodyText = ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8)
            when {
                path == "/api/health" ->
                    ex.sendJson(200, """{"ok":true,"name":"PocketDrive"}""")
                path == "/api/auth/login" -> {
                    val req = JSONObject(bodyText)
                    val user = req.getString("username")
                    ex.sendJson(
                        200,
                        """{"token":"tok-$user","user":{"id":"id-$user","username":"$user","displayName":"${user.replaceFirstChar { it.uppercase() }}","role":"user"}}"""
                    )
                }
                path == "/api/users/me" && ex.requestMethod == "PATCH" -> {
                    val req = JSONObject(bodyText)
                    ex.sendJson(
                        200,
                        """{"id":"id-bob","username":"bob","displayName":"${req.getString("displayName")}","role":"user"}"""
                    )
                }
                else -> ex.sendJson(404, """{"error":"nf"}""")
            }
        }

        // First-time pair as Alice preserves pre-existing local note
        val localNote = repo.createTextNote("LocalDraft", "draft", null)
        assertTrue(repo.connectWithCredentials(baseUrl, "alice", "pass1234", isRegister = false, adminPasscode = null).isSuccess)
        assertEquals("alice", repo.prefs.getConfig().username)
        assertNotNull(db.driveDao().getById(localNote.id))

        // Add Alice's private file
        val aliceSecret = repo.createTextNote("AliceSecret", "top secret", null)

        // Sign in as Bob -> wipes Alice's workspace & files cleanly so Bob never sees Alice's data
        assertTrue(repo.connectWithCredentials(baseUrl, "bob", "pass5678", isRegister = false, adminPasscode = null).isSuccess)
        assertEquals("bob", repo.prefs.getConfig().username)
        assertEquals(2, repo.prefs.getConfig().savedAccounts.size)
        assertNull(db.driveDao().getById(aliceSecret.id))
        assertNull(db.driveDao().getById(localNote.id))

        // Update Bob's display name on server + local saved account entry
        val renamed = repo.updateDisplayName("Bob Builder").getOrThrow()
        assertEquals("Bob Builder", renamed)
        assertEquals("Bob Builder", repo.prefs.getConfig().displayName)
        assertEquals("Bob Builder", repo.prefs.getConfig().savedAccounts.first { it.username == "bob" }.displayName)

        // Add a cached file for Bob, then switch back to Alice via saved accounts
        val bobNote = repo.createTextNote("BobPlan", "bob only", null)
        val aliceAccount = repo.prefs.getConfig().savedAccounts.first { it.username == "alice" }
        assertTrue(repo.switchSavedAccount(aliceAccount).isSuccess)
        assertEquals("alice", repo.prefs.getConfig().username)
        assertNull(db.driveDao().getById(bobNote.id))
    }

    @Test
    fun guestPublicShare_parsesUrlsFetchesFolderAndSavesFileToDrive() = runBlocking {
        val baseUrl = startMockServer { ex ->
            val path = ex.requestURI.path
            ex.requestBody.use { it.readBytes() }
            when {
                path == "/api/public/pub-folder" ->
                    ex.sendJson(
                        200,
                        """
                        {
                          "token":"pub-folder",
                          "shareUrl":"http://host/s/pub-folder",
                          "ownerDisplayName":"Alice",
                          "rootItem":{"id":"f-root","name":"Shared Docs","isFolder":true,"mimeType":"inode/directory","sizeBytes":0,"updatedAt":100},
                          "currentFolder":{"id":"f-root","name":"Shared Docs","isFolder":true,"mimeType":"inode/directory","sizeBytes":0,"updatedAt":100},
                          "breadcrumbs":[{"id":"f-root","name":"Shared Docs"}],
                          "children":[{"id":"g-doc","parentId":"f-root","name":"Guide.txt","isFolder":false,"mimeType":"text/plain","sizeBytes":15,"updatedAt":200}]
                        }
                        """.trimIndent()
                    )
                path == "/api/public/pub-folder/download" -> {
                    val payload = "Welcome, Guest!".toByteArray()
                    ex.responseHeaders.add("Content-Type", "text/plain")
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.use { it.write(payload) }
                }
                else -> ex.sendJson(404, """{"error":"nf"}""")
            }
        }

        val (parsedOrigin, parsedToken) = DriveRepository.parsePublicShareInput("$baseUrl/s/pub-folder?foo=bar")
        assertEquals(baseUrl, parsedOrigin)
        assertEquals("pub-folder", parsedToken)

        val (fallbackOrigin, fallbackToken) = DriveRepository.parsePublicShareInput("pub-folder", "$baseUrl/")
        assertEquals(baseUrl, fallbackOrigin)
        assertEquals("pub-folder", fallbackToken)

        val info = repo.fetchPublicShare(parsedOrigin, parsedToken).getOrThrow()
        assertEquals("Alice", info.ownerDisplayName)
        assertEquals(1, info.children.size)

        val saved = repo.savePublicShareItemToVault(parsedOrigin, parsedToken, info.children.single()).getOrThrow()
        assertEquals("Guide.txt", saved.name)
        val cachedPath = saved.localCachePath!!
        assertTrue(File(cachedPath).exists())
        assertEquals("Welcome, Guest!", File(cachedPath).readText())
    }

    @Test
    fun readOnlyMode_blocksLocalMutationsAndSkipsWriteOpsWhilePullingServerUpdates() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val baseUrl = startMockServer { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            ex.requestBody.use { it.readBytes() }
            requests += "$method $path"
            when {
                path == "/api/files" && method == "GET" -> {
                    val arr = JSONArray().put(
                        JSONObject().put("id", "srv-ro-1").put("name", "ReadOnlyServer.txt").put("isFolder", false)
                            .put("mimeType", "text/plain").put("sizeBytes", 12).put("version", 1)
                            .put("createdAt", 100L).put("updatedAt", 500L)
                    )
                    ex.sendJson(200, JSONObject().put("items", arr).put("serverTime", 600L).toString())
                }
                path == "/api/quota" && method == "GET" ->
                    ex.sendJson(200, """{"usedBytes":12,"totalBytes":2048,"fileCount":1,"folderCount":0}""")
                else -> ex.sendJson(500, """{"error":"unexpected write in read-only mode"}""")
            }
        }

        // Seed a queued write op before enabling read-only mode
        val localItem = repo.createTextNote("QueuedNote", "Pending text", null)
        repo.prefs.saveServerSession(baseUrl, "alex", "Alex", "tok-ro")
        db.driveDao().insertSyncOp(
            SyncOpEntity(
                fileId = localItem.id,
                fileName = localItem.name,
                operationType = SyncOpType.UPLOAD.name
            )
        )

        repo.setReadOnlyMode(true)
        assertTrue(repo.prefs.getConfig().readOnlyMode)

        // All local/remote write operations must throw in read-only mode
        val folderErr = runCatching { repo.createFolder("BlockedFolder", null) }
        assertTrue(folderErr.isFailure)
        val noteErr = runCatching { repo.createTextNote("BlockedNote", "hi", null) }
        assertTrue(noteErr.isFailure)
        assertTrue(repo.renameItem(localItem.id, "NewName").isFailure)
        val starErr = runCatching { repo.toggleStar(localItem.id) }
        assertTrue(starErr.isFailure)
        val trashErr = runCatching { repo.moveToTrash(localItem.id) }
        assertTrue(trashErr.isFailure)

        // Sync worker in read-only mode must NOT push queued UPLOAD op, yet MUST pull listFiles + quota
        val syncResult = DriveSyncWorker.executeSync(context, runAttemptCount = 0)
        assertEquals(ListenableWorker.Result.success(), syncResult)
        assertTrue(requests.contains("GET /api/files"))
        assertTrue(requests.contains("GET /api/quota"))
        assertFalse(requests.any { it.startsWith("POST ") || it.startsWith("PATCH ") || it.startsWith("DELETE ") })
        assertNotNull(db.driveDao().getById("srv-ro-1"))
        assertFalse(db.driveDao().getPendingSyncOps().isEmpty())

        // Reset read-only mode cleanly
        repo.setReadOnlyMode(false)
        assertFalse(repo.prefs.getConfig().readOnlyMode)
    }

    @Test
    fun releaseLocalStorageCache_clearsSyncedCacheAndTempsWhilePreservingPendingAndVaultFiles() = runBlocking {
        val vaultDir = File(context.filesDir, "vault").apply { mkdirs() }
        val syncedFile = File(vaultDir, "synced-cached").apply { writeBytes(ByteArray(120) { 1 }) }
        val pendingFile = File(vaultDir, "pending-upload").apply { writeBytes(ByteArray(80) { 2 }) }
        val guestTempDir = File(context.cacheDir, "guest_shares").apply { mkdirs() }
        val guestTemp = File(guestTempDir, "temp.txt").apply { writeBytes(ByteArray(40) { 3 }) }
        val exportTempDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val exportTemp = File(exportTempDir, "img.jpg").apply { writeBytes(ByteArray(60) { 4 }) }
        val serverZipTemp = File(context.cacheDir, "pocketdrive-server.zip").apply { writeBytes(ByteArray(50) { 5 }) }

        // In SELF_HOSTED mode: SYNCED item cache is freed while PENDING_UPLOAD item cache is preserved
        repo.prefs.saveServerSession("http://127.0.0.1:8080", "alex", "Alex", "tok")
        db.driveDao().upsertAll(
            listOf(
                FileItemEntity(
                    id = "synced-cached",
                    name = "Synced.pdf",
                    localCachePath = syncedFile.absolutePath,
                    isOfflinePinned = true,
                    syncStatus = SyncStatus.SYNCED.name,
                    sizeBytes = syncedFile.length()
                ),
                FileItemEntity(
                    id = "pending-upload",
                    name = "Pending.txt",
                    localCachePath = pendingFile.absolutePath,
                    isOfflinePinned = true,
                    syncStatus = SyncStatus.PENDING_UPLOAD.name,
                    sizeBytes = pendingFile.length()
                )
            )
        )

        val freed = repo.releaseLocalStorageCache().getOrThrow()
        assertEquals(120L + 40L + 60L + 50L, freed)
        assertFalse(syncedFile.exists())
        assertTrue(pendingFile.exists())
        assertFalse(guestTemp.exists())
        assertFalse(exportTemp.exists())
        assertFalse(serverZipTemp.exists())

        val syncedRow = db.driveDao().getById("synced-cached")!!
        assertNull(syncedRow.localCachePath)
        assertFalse(syncedRow.isOfflinePinned)
        assertNotNull(db.driveDao().getById("pending-upload")!!.localCachePath)

        // In LOCAL_VAULT mode, primary local files are NOT deleted when releasing temp cache
        repo.prefs.disconnectServer()
        val vaultNote = repo.createTextNote("VaultKeep", "Must survive", null)
        val guestTemp2 = File(guestTempDir, "temp2.txt").apply { writeBytes(ByteArray(25) { 6 }) }
        val freedLocal = repo.releaseLocalStorageCache().getOrThrow()
        assertEquals(25L, freedLocal)
        assertTrue(File(vaultNote.localCachePath!!).exists())
        assertFalse(guestTemp2.exists())
    }

    @Test
    fun settingsPreferences_persistAllPersonalizationSyncNotificationAndQualityOptions() = runBlocking {
        repo.setAppLanguage(AppLanguage.GERMAN)
        repo.setThemeMode(ThemeMode.DARK)
        repo.setColorPreset(ThemeColorPreset.EMERALD_TEAL)
        repo.setHapticsEnabled(false)
        repo.setShareQuality(ShareQuality.DATA_SAVER)
        repo.setSyncNetworkPolicy(SyncNetworkPolicy.WIFI_ONLY)
        repo.setAutoBackupEnabled(true)
        repo.setNotificationCategories(sync = true, sharing = false, storage = true)
        repo.setReadOnlyMode(true)

        val cfg = repo.prefs.getConfig()
        assertEquals(AppLanguage.GERMAN, cfg.appLanguage)
        assertEquals(ThemeMode.DARK, cfg.themeMode)
        assertEquals(ThemeColorPreset.EMERALD_TEAL, cfg.colorPreset)
        assertFalse(cfg.hapticsEnabled)
        assertEquals(ShareQuality.DATA_SAVER, cfg.shareQuality)
        assertEquals(SyncNetworkPolicy.WIFI_ONLY, cfg.syncNetworkPolicy)
        assertTrue(cfg.autoBackupEnabled)
        assertTrue(cfg.notifySyncAndBackup)
        assertFalse(cfg.notifySharingActivity)
        assertTrue(cfg.notifyStorageAlerts)
        assertTrue(cfg.readOnlyMode)

        // Reset back cleanly
        repo.setAutoBackupEnabled(false)
        repo.setReadOnlyMode(false)
        repo.setAppLanguage(AppLanguage.SYSTEM)
        repo.setHapticsEnabled(true)
    }
}
