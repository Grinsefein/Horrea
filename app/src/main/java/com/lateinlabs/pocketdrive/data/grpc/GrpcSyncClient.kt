package com.lateinlabs.pocketdrive.data.grpc

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Dual-transport gRPC client for PocketDrive:
 * 1) Direct HTTP/2 cleartext (h2c) bidirectional streaming to `grpc://<host>:<grpcPort>`
 * 2) Automatic fallback to `application/grpc-web+proto` over the HTTP/HTTPS API origin
 *    when direct h2c port 50051 is blocked by a reverse proxy or firewall.
 */
class GrpcSyncClient(
    private val clientId: String = "android-${UUID.randomUUID().toString().take(8)}"
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var streamJob: Job? = null

    private val h2cClient: OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.H2_PRIOR_KNOWLEDGE))
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val webBridgeClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _statusFlow = MutableStateFlow(GrpcConnectionStatus())
    val statusFlow: StateFlow<GrpcConnectionStatus> = _statusFlow.asStateFlow()

    private val grpcMediaType = GrpcSyncProtocol.CONTENT_TYPE_GRPC.toMediaType()
    private val grpcWebMediaType = GrpcSyncProtocol.CONTENT_TYPE_GRPC_WEB.toMediaType()

    fun buildGrpcEndpoint(serverUrl: String, grpcPort: Int = 50051): String {
        val host = extractHost(serverUrl) ?: "localhost"
        return "grpc://$host:$grpcPort"
    }

    private fun extractHost(serverUrl: String): String? {
        val normalized = serverUrl.trim().trimEnd('/')
        if (normalized.isBlank()) return null
        return runCatching {
            val uri = URI(if ("://" in normalized) normalized else "http://$normalized")
            uri.host?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun buildHttpOrigin(serverUrl: String): String =
        serverUrl.trim().trimEnd('/')

    private fun buildH2cUrl(host: String, grpcPort: Int, methodPath: String): String =
        "http://$host:$grpcPort$methodPath"

    suspend fun ping(serverUrl: String, grpcPort: Int = 50051): Result<GrpcPingResponse> =
        withContext(Dispatchers.IO) {
            val host = extractHost(serverUrl)
            val endpoint = buildGrpcEndpoint(serverUrl, grpcPort)
            val sentMs = System.currentTimeMillis()
            val reqBytes = GrpcSyncProtocol.encodeGrpcFrame(
                GrpcSyncProtocol.encodePingRequest(sentMs, clientId)
            )

            // 1) Try direct HTTP/2 h2c gRPC Ping
            if (host != null) {
                val h2Result = runCatching {
                    val req = Request.Builder()
                        .url(buildH2cUrl(host, grpcPort, GrpcSyncProtocol.METHOD_PING))
                        .header("te", "trailers")
                        .post(reqBytes.toRequestBody(grpcMediaType))
                        .build()
                    h2cClient.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) error("HTTP ${res.code}")
                        val body = res.body?.bytes() ?: ByteArray(0)
                        val decoder = GrpcFrameDecoder()
                        val frames = decoder.push(body)
                        val dataFrame = frames.firstOrNull { !it.isTrailers }
                            ?: error("Empty gRPC Ping response")
                        GrpcSyncProtocol.decodePingResponse(dataFrame.payload)
                    }
                }
                if (h2Result.isSuccess) {
                    val rtt = (System.currentTimeMillis() - sentMs).coerceAtLeast(1L)
                    val resp = h2Result.getOrThrow()
                    _statusFlow.update {
                        it.copy(
                            state = if (it.state == GrpcSyncState.STREAMING) it.state else GrpcSyncState.CONNECTED,
                            transport = "gRPC/H2C",
                            endpoint = endpoint,
                            activeStreams = resp.activeStreams,
                            latencyMs = rtt,
                            framesIn = it.framesIn + 1,
                            framesOut = it.framesOut + 1,
                            latestCursor = maxOf(it.latestCursor, resp.latestCursor),
                            lastMessageAtMs = System.currentTimeMillis(),
                            lastError = null
                        )
                    }
                    return@withContext Result.success(resp)
                }
            }

            // 2) Fallback to HTTP/1.1 gRPC-Web bridge on the server origin
            val origin = buildHttpOrigin(serverUrl)
            if (origin.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Server URL is empty"))
            }
            val bridgeResult = runCatching {
                val req = Request.Builder()
                    .url("$origin${GrpcSyncProtocol.METHOD_PING}")
                    .post(reqBytes.toRequestBody(grpcWebMediaType))
                    .build()
                webBridgeClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) error("HTTP ${res.code}")
                    val body = res.body?.bytes() ?: ByteArray(0)
                    val decoder = GrpcFrameDecoder()
                    val frames = decoder.push(body)
                    val trailers = frames.firstOrNull { it.isTrailers }
                    if (trailers != null) {
                        val (code, msg) = GrpcSyncProtocol.parseGrpcWebTrailers(trailers.payload)
                        if (code != 0) error("gRPC status $code: $msg")
                    }
                    val dataFrame = frames.firstOrNull { !it.isTrailers }
                        ?: error("Empty gRPC-Web Ping response")
                    GrpcSyncProtocol.decodePingResponse(dataFrame.payload)
                }
            }
            bridgeResult.onSuccess { resp ->
                val rtt = (System.currentTimeMillis() - sentMs).coerceAtLeast(1L)
                _statusFlow.update {
                    it.copy(
                        state = if (it.state == GrpcSyncState.STREAMING) it.state else GrpcSyncState.CONNECTED,
                        transport = "gRPC-Web",
                        endpoint = endpoint,
                        activeStreams = resp.activeStreams,
                        latencyMs = rtt,
                        framesIn = it.framesIn + 1,
                        framesOut = it.framesOut + 1,
                        latestCursor = maxOf(it.latestCursor, resp.latestCursor),
                        lastMessageAtMs = System.currentTimeMillis(),
                        lastError = null
                    )
                }
            }.onFailure { err ->
                _statusFlow.update {
                    it.copy(
                        state = GrpcSyncState.ERROR,
                        endpoint = endpoint,
                        lastError = err.message ?: "gRPC unreachable"
                    )
                }
            }
            bridgeResult
        }

    suspend fun syncBatchViaBridge(
        serverUrl: String,
        authToken: String,
        sinceCursor: Long = 0L,
        outboundDeltas: List<GrpcFileDelta> = emptyList(),
        grpcPort: Int = 50051
    ): Result<List<GrpcSyncServerFrame>> = withContext(Dispatchers.IO) {
        val origin = buildHttpOrigin(serverUrl)
        val endpoint = buildGrpcEndpoint(serverUrl, grpcPort)
        if (origin.isBlank() || authToken.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Not paired with server"))
        }

        val combinedOut = ArrayList<ByteArray>()
        combinedOut.add(
            GrpcSyncProtocol.encodeGrpcFrame(
                GrpcSyncProtocol.encodeSyncClientFrame(
                    GrpcSyncClientFrame(
                        clientId = clientId,
                        sinceCursor = sinceCursor,
                        eventType = GrpcSyncProtocol.EVENT_HELLO
                    )
                )
            )
        )
        outboundDeltas.forEach { delta ->
            combinedOut.add(
                GrpcSyncProtocol.encodeGrpcFrame(
                    GrpcSyncProtocol.encodeSyncClientFrame(
                        GrpcSyncClientFrame(
                            clientId = clientId,
                            sinceCursor = sinceCursor,
                            eventType = GrpcSyncProtocol.EVENT_UPSERT,
                            delta = delta
                        )
                    )
                )
            )
        }
        val bodyBytes = combinedOut.fold(ByteArray(0)) { acc, item -> acc + item }
        val sentMs = System.currentTimeMillis()

        runCatching {
            val req = Request.Builder()
                .url("$origin${GrpcSyncProtocol.METHOD_SYNC_STREAM}")
                .header("Authorization", "Bearer $authToken")
                .header("x-client-id", clientId)
                .post(bodyBytes.toRequestBody(grpcWebMediaType))
                .build()
            webBridgeClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                val respBytes = res.body?.bytes() ?: ByteArray(0)
                val frames = GrpcFrameDecoder().push(respBytes)
                val trailers = frames.firstOrNull { it.isTrailers }
                if (trailers != null) {
                    val (code, msg) = GrpcSyncProtocol.parseGrpcWebTrailers(trailers.payload)
                    if (code != 0) error("gRPC status $code: $msg")
                }
                val serverFrames = frames.filter { !it.isTrailers }
                    .map { GrpcSyncProtocol.decodeSyncServerFrame(it.payload) }
                val maxCursor = serverFrames.maxOfOrNull { it.serverCursor } ?: sinceCursor
                val maxStreams = serverFrames.maxOfOrNull { it.activeStreams } ?: 0
                val rtt = (System.currentTimeMillis() - sentMs).coerceAtLeast(1L)
                _statusFlow.update {
                    it.copy(
                        state = GrpcSyncState.CONNECTED,
                        transport = "gRPC-Web",
                        endpoint = endpoint,
                        activeStreams = maxStreams,
                        latencyMs = rtt,
                        framesOut = it.framesOut + combinedOut.size,
                        framesIn = it.framesIn + serverFrames.size,
                        latestCursor = maxOf(it.latestCursor, maxCursor),
                        lastMessageAtMs = System.currentTimeMillis(),
                        lastError = null
                    )
                }
                serverFrames
            }
        }
    }

    /**
     * Starts a persistent bidirectional HTTP/2 stream to `grpc://<host>:<grpcPort>` with automatic
     * reconnect backoff and transparent gRPC-Web bridge sync fallback.
     */
    fun startBidirectionalStream(
        serverUrl: String,
        authToken: String,
        grpcPort: Int = 50051,
        initialCursor: Long = 0L,
        onRemoteDelta: (GrpcSyncServerFrame) -> Unit = {}
    ) {
        stop()
        val endpoint = buildGrpcEndpoint(serverUrl, grpcPort)
        val host = extractHost(serverUrl)
        if (host == null || authToken.isBlank()) {
            _statusFlow.value = GrpcConnectionStatus(state = GrpcSyncState.IDLE, endpoint = "")
            return
        }

        streamJob = scope.launch {
            var backoffMs = 1_500L
            var cursor = initialCursor
            while (isActive) {
                _statusFlow.update {
                    it.copy(
                        state = if (backoffMs > 1_500L) GrpcSyncState.RECONNECTING else GrpcSyncState.CONNECTING,
                        endpoint = endpoint,
                        lastError = null
                    )
                }
                try {
                    val sentAt = System.currentTimeMillis()
                    val helloBytes = GrpcSyncProtocol.encodeGrpcFrame(
                        GrpcSyncProtocol.encodeSyncClientFrame(
                            GrpcSyncClientFrame(
                                clientId = clientId,
                                sinceCursor = cursor,
                                sentAtMs = sentAt,
                                eventType = GrpcSyncProtocol.EVENT_HELLO
                            )
                        )
                    )
                    val streamingBody = object : RequestBody() {
                        override fun contentType() = grpcMediaType
                        override fun writeTo(sink: BufferedSink) {
                            sink.write(helloBytes)
                            sink.flush()
                            while (isActive) {
                                Thread.sleep(20_000L)
                                val hb = GrpcSyncProtocol.encodeGrpcFrame(
                                    GrpcSyncProtocol.encodeSyncClientFrame(
                                        GrpcSyncClientFrame(
                                            clientId = clientId,
                                            sinceCursor = cursor,
                                            sentAtMs = System.currentTimeMillis(),
                                            eventType = GrpcSyncProtocol.EVENT_HEARTBEAT
                                        )
                                    )
                                )
                                sink.write(hb)
                                sink.flush()
                                _statusFlow.update { st -> st.copy(framesOut = st.framesOut + 1) }
                            }
                        }
                    }

                    val request = Request.Builder()
                        .url(buildH2cUrl(host, grpcPort, GrpcSyncProtocol.METHOD_SYNC_STREAM))
                        .header("Authorization", "Bearer $authToken")
                        .header("x-client-id", clientId)
                        .header("te", "trailers")
                        .post(streamingBody)
                        .build()

                    h2cClient.newCall(request).execute().use { res ->
                        if (!res.isSuccessful) error("HTTP ${res.code}")
                        val grpcStatus = res.header("grpc-status")?.toIntOrNull()
                        if (grpcStatus != null && grpcStatus != 0) {
                            error("gRPC status $grpcStatus")
                        }
                        backoffMs = 1_500L
                        val rtt = (System.currentTimeMillis() - sentAt).coerceAtLeast(1L)
                        _statusFlow.update {
                            it.copy(
                                state = GrpcSyncState.STREAMING,
                                transport = "gRPC/H2C",
                                endpoint = endpoint,
                                latencyMs = rtt,
                                framesOut = it.framesOut + 1,
                                lastMessageAtMs = System.currentTimeMillis(),
                                lastError = null
                            )
                        }
                        val source = res.body?.source() ?: error("Empty gRPC response body")
                        val decoder = GrpcFrameDecoder()
                        val readBuf = ByteArray(8192)
                        while (isActive) {
                            val read = source.read(readBuf)
                            if (read == -1) break
                            for (rawFrame in decoder.push(readBuf, 0, read)) {
                                if (rawFrame.isTrailers) continue
                                val serverFrame = GrpcSyncProtocol.decodeSyncServerFrame(rawFrame.payload)
                                if (serverFrame.serverCursor > cursor) cursor = serverFrame.serverCursor
                                _statusFlow.update {
                                    it.copy(
                                        state = GrpcSyncState.STREAMING,
                                        activeStreams = maxOf(1, serverFrame.activeStreams),
                                        framesIn = it.framesIn + 1,
                                        latestCursor = maxOf(it.latestCursor, serverFrame.serverCursor),
                                        lastMessageAtMs = System.currentTimeMillis(),
                                        lastError = null
                                    )
                                }
                                if (serverFrame.eventType == GrpcSyncProtocol.EVENT_DELTA) {
                                    onRemoteDelta(serverFrame)
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Direct h2c unavailable — attempt lightweight gRPC-Web bridge sync pulse
                    val bridgeOk = syncBatchViaBridge(serverUrl, authToken, cursor, emptyList(), grpcPort)
                        .onSuccess { frames ->
                            frames.forEach { sf ->
                                if (sf.serverCursor > cursor) cursor = sf.serverCursor
                                if (sf.eventType == GrpcSyncProtocol.EVENT_DELTA) onRemoteDelta(sf)
                            }
                        }.isSuccess
                    if (!bridgeOk) {
                        _statusFlow.update {
                            it.copy(
                                state = GrpcSyncState.RECONNECTING,
                                endpoint = endpoint,
                                lastError = e.message ?: "Stream disconnected"
                            )
                        }
                    }
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                }
            }
        }
    }

    fun stop() {
        streamJob?.cancel()
        streamJob = null
        _statusFlow.value = GrpcConnectionStatus(state = GrpcSyncState.IDLE, endpoint = "")
    }
}
