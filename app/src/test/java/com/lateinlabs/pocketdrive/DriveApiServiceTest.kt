package com.lateinlabs.pocketdrive

import com.lateinlabs.pocketdrive.data.remote.AuthRequest
import com.lateinlabs.pocketdrive.data.remote.BatchFileRequest
import com.lateinlabs.pocketdrive.data.remote.CopyFileRequest
import com.lateinlabs.pocketdrive.data.remote.CreateFolderRequest
import com.lateinlabs.pocketdrive.data.remote.CreateShareRequest
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import com.lateinlabs.pocketdrive.data.remote.PairExchangeRequest
import com.lateinlabs.pocketdrive.data.remote.PatchFileRequest
import com.lateinlabs.pocketdrive.data.remote.UploadInitRequest
import com.squareup.moshi.Types
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class DriveApiServiceTest {

    private var server: HttpServer? = null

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

    private val mapAdapter = DriveApiClientFactory.moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private fun parseJsonMap(raw: String): Map<String, Any?> = mapAdapter.fromJson(raw).orEmpty()

    private fun HttpExchange.sendJson(code: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    @Test
    fun normalizeBaseUrl_handlesSchemesPortsIpv6AndRejectsMalformed() {
        assertEquals("http://10.0.2.2:8443/", DriveApiClientFactory.normalizeBaseUrl("10.0.2.2:8443"))
        assertEquals("https://files.myhome.net/drive/", DriveApiClientFactory.normalizeBaseUrl("  https://files.myhome.net/drive  "))
        assertEquals("http://[::1]:8443/", DriveApiClientFactory.normalizeBaseUrl("[::1]:8443"))

        listOf("", "   ", "http://", "https://", "://missinghost").forEach { bad ->
            val err = runCatching { DriveApiClientFactory.normalizeBaseUrl(bad) }.exceptionOrNull()
            assertTrue("Expected IllegalArgumentException for '$bad'", err is IllegalArgumentException)
        }
    }

    @Test
    fun authInterceptor_attachesBearerTokenOnlyWhenNonBlank() = runBlocking {
        val seenAuthHeaders = CopyOnWriteArrayList<String?>()
        val baseUrl = startMockServer { ex ->
            ex.requestBody.use { it.readBytes() }
            seenAuthHeaders += ex.requestHeaders.getFirst("Authorization")
            ex.sendJson(200, """{"ok":true,"name":"PocketDrive","version":"1.2.0","engine":"sqlite","uptimeSec":42}""")
        }

        val anonApi = DriveApiClientFactory.create(baseUrl, authToken = "")
        val h1 = anonApi.health()
        assertTrue(h1.ok)
        assertEquals("PocketDrive", h1.name)
        assertEquals(42L, h1.uptimeSec)

        val authedApi = DriveApiClientFactory.create(baseUrl, authToken = "secret-jwt-123")
        authedApi.health()

        assertEquals(listOf(null, "Bearer secret-jwt-123"), seenAuthHeaders.toList())
    }

    @Test
    fun authEndpoints_statusLoginPairExchangePkceMeAndLogout() = runBlocking {
        val recordedBodies = mutableMapOf<String, Map<String, Any?>>()
        val recordedClients = mutableMapOf<String, String?>()
        val baseUrl = startMockServer { ex ->
            val raw = ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8)
            if (raw.isNotBlank()) recordedBodies[ex.requestURI.path] = parseJsonMap(raw)
            recordedClients[ex.requestURI.path] = ex.requestHeaders.getFirst("X-PocketDrive-Client")

            when (ex.requestURI.path) {
                "/api/v1/auth/status" -> ex.sendJson(
                    200,
                    """{"needsAdminSetup":false,"passcodeConfigured":false,"registrationMode":"browser_only","browserAuthUrl":"https://drive.example.com/auth/app"}"""
                )
                "/api/v1/auth/login",
                "/api/v1/auth/pair-exchange",
                "/api/v1/auth/app-challenge/exchange" -> ex.sendJson(
                    200,
                    """{"token":"tok-abc","user":{"id":"u1","username":"alex","displayName":"Alex","role":"user"}}"""
                )
                "/api/v1/auth/me" -> ex.sendJson(
                    200,
                    """{"user":{"id":"u1","username":"alex","displayName":"Alex","role":"user"}}"""
                )
                "/api/v1/auth/logout" -> ex.sendJson(200, """{"ok":true}""")
                else -> ex.sendJson(404, """{"error":"unknown"}""")
            }
        }

        val api = DriveApiClientFactory.create(baseUrl)
        val status = api.authStatus()
        assertEquals("browser_only", status.registrationMode)
        assertEquals("android", recordedClients["/api/v1/auth/status"])

        val login = api.login(AuthRequest(password = "pw123456", username = "alex"))
        assertEquals("alex", login.user.username)
        assertEquals("android", recordedClients["/api/v1/auth/login"])

        val paired = api.exchangePairCode(PairExchangeRequest("PAIR-777"))
        assertEquals("tok-abc", paired.token)
        assertEquals("PAIR-777", recordedBodies["/api/v1/auth/pair-exchange"]?.get("pairCode"))

        val pkce = api.exchangeAppChallenge(
            com.lateinlabs.pocketdrive.data.remote.AppChallengeExchangeRequest(
                code = "code-123",
                codeVerifier = "verifier-xyz",
                state = "state-1"
            )
        )
        assertEquals("tok-abc", pkce.token)
        assertEquals("verifier-xyz", recordedBodies["/api/v1/auth/app-challenge/exchange"]?.get("codeVerifier"))

        assertEquals("alex", api.me().user.username)
        assertTrue(api.logout().ok)
    }

    @Test
    fun filesMetadataFoldersPatchCopyBatchAndSharesEndpoints() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val patchBodies = CopyOnWriteArrayList<Map<String, Any?>>()

        val baseUrl = startMockServer { ex ->
            val method = ex.requestMethod
            val uri = ex.requestURI
            val bodyText = ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8)
            requests += "$method ${uri.path}${uri.rawQuery?.let { "?$it" } ?: ""}"

            when {
                uri.path == "/api/quota" && method == "GET" ->
                    ex.sendJson(200, """{"usedBytes":4096,"totalBytes":1073741824,"fileCount":3,"folderCount":1}""")
                uri.path == "/api/files" && method == "GET" -> {
                    ex.sendJson(
                        200,
                        """{"items":[{"id":"f-1","name":"Budget.pdf","isFolder":false,"mimeType":"application/pdf","sizeBytes":4096,"isStarred":true,"version":2,"createdAt":100,"updatedAt":200}],"serverTime":999}"""
                    )
                }
                uri.path == "/api/folders" && method == "POST" -> {
                    val req = parseJsonMap(bodyText)
                    ex.sendJson(
                        201,
                        """{"id":"${req["id"]}","name":"${req["name"]}","isFolder":true,"mimeType":"inode/directory"}"""
                    )
                }
                uri.path.startsWith("/api/files/") && method == "PATCH" -> {
                    patchBodies += parseJsonMap(bodyText)
                    ex.sendJson(200, """{"id":"f-1","name":"Renamed.pdf","version":3,"isStarred":true}""")
                }
                uri.path == "/api/files/f-1/copy" && method == "POST" -> {
                    val req = parseJsonMap(bodyText)
                    ex.sendJson(201, """{"id":"${req["id"]}","name":"${req["name"]}","version":1}""")
                }
                uri.path == "/api/files/f-1/content" && method == "PUT" ->
                    ex.sendJson(200, """{"id":"f-1","name":"Note.md","sizeBytes":${bodyText.length},"version":4}""")
                uri.path == "/api/files/batch" && method == "POST" ->
                    ex.sendJson(200, """{"processed":2}""")
                uri.path == "/api/shares" && method == "POST" ->
                    ex.sendJson(
                        201,
                        """{"id":"s1","fileId":"f-1","token":"pub-xyz","publicUrl":"http://host/s/pub-xyz","createdAt":500}"""
                    )
                uri.path == "/api/shares/f-1" && method == "DELETE" ->
                    ex.sendJson(200, """{"revoked":true}""")
                uri.path == "/api/files/f-1" && method == "DELETE" ->
                    ex.sendJson(200, """{"deleted":true}""")
                uri.path == "/api/trash" && method == "DELETE" ->
                    ex.sendJson(200, """{"emptied":true}""")
                else -> ex.sendJson(404, """{"error":"unexpected route"}""")
            }
        }

        val api = DriveApiClientFactory.create(baseUrl, authToken = "tok-1")

        val quota = api.getQuota()
        assertEquals(4096L, quota.usedBytes)
        assertEquals(3, quota.fileCount)

        val listResp = api.listFiles(all = false, since = 500L, limit = 250)
        assertEquals(999L, listResp.serverTime)
        assertEquals("Budget.pdf", listResp.items.single().name)
        assertTrue(requests.contains("GET /api/files?all=false&since=500&limit=250"))

        val folder = api.createFolder(CreateFolderRequest(id = "dir-1", name = "Work", parentId = null))
        assertTrue(folder.isFolder)
        assertEquals("Work", folder.name)

        val patched = api.patchFile("f-1", PatchFileRequest(name = "Renamed.pdf", isStarred = true))
        assertEquals(3, patched.version)
        assertEquals("Renamed.pdf", patchBodies.first()["name"])

        val copied = api.copyFile("f-1", CopyFileRequest(id = "f-copy", name = "Copy of Budget.pdf"))
        assertEquals("f-copy", copied.id)

        val updated = api.updateFileContent("f-1", "# Updated".toRequestBody("text/plain".toMediaType()))
        assertEquals(9L, updated.sizeBytes)

        val batch = api.batchAction(BatchFileRequest(ids = listOf("f-1", "f-copy"), action = "star"))
        assertEquals(2, batch.processed)

        val share = api.createShare(CreateShareRequest(fileId = "f-1", expiresInHours = 24))
        assertEquals("pub-xyz", share.token)
        assertEquals("http://host/s/pub-xyz", share.publicUrl)

        api.revokeShare("f-1")
        api.deleteFile("f-1")
        api.emptyTrash()

        assertTrue(requests.contains("DELETE /api/shares/f-1"))
        assertTrue(requests.contains("DELETE /api/files/f-1"))
        assertTrue(requests.contains("DELETE /api/trash"))
    }

    @Test
    fun multipartChunkedUploadStreamingDownloadAndHttpErrorsWorkCleanly() = runBlocking {
        var uploadedMultipartRaw = ""
        val chunkedPayload = mutableListOf<ByteArray>()
        val binaryContent = ByteArray(1024) { (it % 251).toByte() }

        val baseUrl = startMockServer { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod

            when {
                path == "/api/files/upload" && method == "POST" -> {
                    uploadedMultipartRaw = ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8)
                    ex.sendJson(201, """{"id":"up-1","name":"hello.txt","sizeBytes":11,"version":1}""")
                }
                path == "/api/files/upload-init" && method == "POST" -> {
                    ex.requestBody.use { it.readBytes() }
                    ex.sendJson(201, """{"uploadId":"u-sess","fileId":"big-1","receivedBytes":0}""")
                }
                path == "/api/files/upload-chunk/u-sess" && method == "PUT" -> {
                    val bytes = ex.requestBody.use { it.readBytes() }
                    chunkedPayload += bytes
                    // Deliberately omit optional fileId in chunk response to verify backward compatibility
                    ex.sendJson(200, """{"uploadId":"u-sess","receivedBytes":${chunkedPayload.sumOf { it.size }}}""")
                }
                path == "/api/files/upload-complete/u-sess" && method == "POST" -> {
                    ex.requestBody.use { it.readBytes() }
                    ex.sendJson(201, """{"id":"big-1","name":"big.bin","sizeBytes":${chunkedPayload.sumOf { it.size }},"version":1}""")
                }
                path == "/api/files/big-1/download" && method == "GET" -> {
                    ex.requestBody.use { it.readBytes() }
                    ex.responseHeaders.add("Content-Type", "application/octet-stream")
                    ex.sendResponseHeaders(200, binaryContent.size.toLong())
                    ex.responseBody.use { it.write(binaryContent) }
                }
                path == "/api/files/missing" && method == "GET" -> {
                    ex.requestBody.use { it.readBytes() }
                    ex.sendJson(404, """{"error":"File not found"}""")
                }
                else -> ex.sendJson(500, """{"error":"boom"}""")
            }
        }

        val api = DriveApiClientFactory.create(baseUrl, authToken = "tok-upload")

        val filePart = MultipartBody.Part.createFormData(
            "file",
            "hello.txt",
            "hello world".toRequestBody("text/plain".toMediaType())
        )
        val singleRes = api.uploadFile(
            file = filePart,
            id = "up-1".toRequestBody("text/plain".toMediaType()),
            name = "hello.txt".toRequestBody("text/plain".toMediaType()),
            parentId = null,
            mimeType = "text/plain".toRequestBody("text/plain".toMediaType())
        )
        assertEquals("up-1", singleRes.id)
        assertTrue(uploadedMultipartRaw.contains("hello world"))
        assertTrue(uploadedMultipartRaw.contains("name=\"mimeType\""))

        val initRes = api.uploadInit(UploadInitRequest("big-1", "big.bin", null, "application/octet-stream", 600L))
        assertEquals("u-sess", initRes.uploadId)
        assertEquals("big-1", initRes.fileId)

        val c1 = api.uploadChunk("u-sess", ByteArray(400) { 1 }.toRequestBody("application/octet-stream".toMediaType()))
        assertNull(c1.fileId)
        assertEquals(400L, c1.receivedBytes)

        val c2 = api.uploadChunk("u-sess", ByteArray(200) { 2 }.toRequestBody("application/octet-stream".toMediaType()))
        assertEquals(600L, c2.receivedBytes)

        val done = api.uploadComplete("u-sess")
        assertEquals(600L, done.sizeBytes)

        val dlResp = api.downloadFile("big-1")
        assertTrue(dlResp.isSuccessful)
        assertArrayEquals(binaryContent, dlResp.body()!!.bytes())

        val missingErr = runCatching { api.patchFile("missing", PatchFileRequest(name = "x")) }.exceptionOrNull()
        assertFalse(missingErr == null)
        assertTrue(missingErr is HttpException)
        assertEquals(500, (missingErr as HttpException).code())
    }

    @Test
    fun profileUpdateAndPublicShareEndpointsWorkWithoutAuthOnGuestRoutes() = runBlocking {
        val seenAuthOnPublic = CopyOnWriteArrayList<String?>()
        val seenQueries = CopyOnWriteArrayList<String?>()
        val baseUrl = startMockServer { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            val bodyText = ex.requestBody.use { it.readBytes() }.toString(Charsets.UTF_8)

            when {
                path == "/api/users/me" && method == "PATCH" -> {
                    val req = parseJsonMap(bodyText)
                    ex.sendJson(
                        200,
                        """{"id":"u1","username":"alex","displayName":"${req["displayName"]}","role":"admin"}"""
                    )
                }
                path == "/api/public/tok-folder" && method == "GET" -> {
                    seenAuthOnPublic += ex.requestHeaders.getFirst("Authorization")
                    seenQueries += ex.requestURI.rawQuery
                    ex.sendJson(
                        200,
                        """
                        {
                          "token":"tok-folder",
                          "shareUrl":"http://host/s/tok-folder",
                          "ownerDisplayName":"Alex",
                          "rootItem":{"id":"dir-root","name":"Shared Root","isFolder":true,"mimeType":"inode/directory","sizeBytes":0,"updatedAt":100},
                          "currentFolder":{"id":"dir-sub","parentId":"dir-root","name":"Photos","isFolder":true,"mimeType":"inode/directory","sizeBytes":0,"updatedAt":120},
                          "breadcrumbs":[{"id":"dir-root","name":"Shared Root"},{"id":"dir-sub","name":"Photos"}],
                          "children":[{"id":"img-1","parentId":"dir-sub","name":"Sunset.jpg","isFolder":false,"mimeType":"image/jpeg","sizeBytes":12,"updatedAt":150}]
                        }
                        """.trimIndent()
                    )
                }
                path == "/api/public/tok-folder/download" && method == "GET" -> {
                    seenAuthOnPublic += ex.requestHeaders.getFirst("Authorization")
                    seenQueries += ex.requestURI.rawQuery
                    val payload = "jpeg-bytes!!".toByteArray()
                    ex.responseHeaders.add("Content-Type", "image/jpeg")
                    ex.sendResponseHeaders(200, payload.size.toLong())
                    ex.responseBody.use { it.write(payload) }
                }
                else -> ex.sendJson(404, """{"error":"not found"}""")
            }
        }

        val authedApi = DriveApiClientFactory.create(baseUrl, authToken = "jwt-user")
        val updatedUser = authedApi.updateProfile(com.lateinlabs.pocketdrive.data.remote.UpdateProfileRequest("Alex Rivera"))
        assertEquals("Alex Rivera", updatedUser.displayName)

        val guestApi = DriveApiClientFactory.create(baseUrl, authToken = "")
        val info = guestApi.getPublicShareInfo(token = "tok-folder", folderId = "dir-sub")
        assertEquals("Photos", info.currentFolder?.name)
        assertEquals(2, info.breadcrumbs.size)
        assertEquals("Sunset.jpg", info.children.single().name)

        val dl = guestApi.downloadPublicShare(token = "tok-folder", fileId = "img-1", download = "1")
        assertTrue(dl.isSuccessful)
        assertEquals("jpeg-bytes!!", dl.body()!!.string())

        assertTrue(seenAuthOnPublic.all { it == null })
        assertTrue(seenQueries.contains("folderId=dir-sub"))
        assertTrue(seenQueries.contains("fileId=img-1&download=1"))
    }
}
