package com.lateinlabs.pocketdrive.data.grpc

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Zero-dependency canonical Protobuf v3 wire codec and 5-byte gRPC
 * Length-Prefixed-Message framing for pocketdrive.sync.v1.DriveSyncService.
 */
object GrpcSyncProtocol {
    const val SERVICE_PREFIX = "/pocketdrive.sync.v1.DriveSyncService"
    const val METHOD_SYNC_STREAM = "$SERVICE_PREFIX/SyncStream"
    const val METHOD_PING = "$SERVICE_PREFIX/Ping"
    const val METHOD_STATUS = "$SERVICE_PREFIX/GetSyncStatus"
    const val CONTENT_TYPE_GRPC = "application/grpc+proto"
    const val CONTENT_TYPE_GRPC_WEB = "application/grpc-web+proto"

    const val EVENT_HELLO = "HELLO"
    const val EVENT_WELCOME = "WELCOME"
    const val EVENT_UPSERT = "UPSERT"
    const val EVENT_DELETE = "DELETE"
    const val EVENT_DELTA = "DELTA"
    const val EVENT_ACK = "ACK"
    const val EVENT_HEARTBEAT = "HEARTBEAT"
    const val EVENT_PING = "PING"
    const val EVENT_PONG = "PONG"
    const val EVENT_ERROR = "ERROR"

    fun encodeVarint(value: Long, out: ByteArrayOutputStream) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    fun decodeVarint(bytes: ByteArray, startOffset: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var pos = startOffset
        while (pos < bytes.size) {
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
            if (shift >= 70) throw IllegalArgumentException("Malformed protobuf varint")
        }
        throw IllegalArgumentException("Truncated protobuf varint")
    }

    private fun writeTag(fieldNumber: Int, wireType: Int, out: ByteArrayOutputStream) {
        encodeVarint(((fieldNumber shl 3) or wireType).toLong(), out)
    }

    private fun writeString(fieldNumber: Int, value: String, out: ByteArrayOutputStream) {
        if (value.isEmpty()) return
        val data = value.toByteArray(Charsets.UTF_8)
        writeTag(fieldNumber, 2, out)
        encodeVarint(data.size.toLong(), out)
        out.write(data)
    }

    private fun writeInt64(fieldNumber: Int, value: Long, out: ByteArrayOutputStream) {
        if (value == 0L) return
        writeTag(fieldNumber, 0, out)
        encodeVarint(value, out)
    }

    private fun writeBool(fieldNumber: Int, value: Boolean, out: ByteArrayOutputStream) {
        if (!value) return
        writeTag(fieldNumber, 0, out)
        encodeVarint(1L, out)
    }

    private fun writeMessage(fieldNumber: Int, payload: ByteArray, out: ByteArrayOutputStream) {
        if (payload.isEmpty()) return
        writeTag(fieldNumber, 2, out)
        encodeVarint(payload.size.toLong(), out)
        out.write(payload)
    }

    private fun skipField(bytes: ByteArray, startOffset: Int, wireType: Int): Int {
        return when (wireType) {
            0 -> decodeVarint(bytes, startOffset).second
            1 -> startOffset + 8
            2 -> {
                val (len, afterLen) = decodeVarint(bytes, startOffset)
                afterLen + len.toInt()
            }
            5 -> startOffset + 4
            else -> throw IllegalArgumentException("Unsupported protobuf wire type: $wireType")
        }
    }

    fun encodeFileDelta(delta: GrpcFileDelta): ByteArray {
        val out = ByteArrayOutputStream()
        writeString(1, delta.id, out)
        writeString(2, delta.parentId, out)
        writeString(3, delta.name, out)
        writeBool(4, delta.isFolder, out)
        writeString(5, delta.mimeType, out)
        writeInt64(6, delta.sizeBytes, out)
        writeInt64(7, delta.version.toLong(), out)
        writeBool(8, delta.isTrashed, out)
        writeBool(9, delta.isStarred, out)
        writeInt64(10, delta.updatedAtMs, out)
        return out.toByteArray()
    }

    fun decodeFileDelta(bytes: ByteArray): GrpcFileDelta {
        var id = ""
        var parentId = ""
        var name = ""
        var isFolder = false
        var mimeType = ""
        var sizeBytes = 0L
        var version = 0
        var isTrashed = false
        var isStarred = false
        var updatedAtMs = 0L

        var pos = 0
        while (pos < bytes.size) {
            val (tag, afterTag) = decodeVarint(bytes, pos)
            pos = afterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (fieldNumber) {
                1, 2, 3, 5 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    val str = String(bytes, afterLen, end - afterLen, Charsets.UTF_8)
                    pos = end
                    when (fieldNumber) {
                        1 -> id = str
                        2 -> parentId = str
                        3 -> name = str
                        5 -> mimeType = str
                    }
                }
                4, 6, 7, 8, 9, 10 -> {
                    val (v, afterV) = decodeVarint(bytes, pos)
                    pos = afterV
                    when (fieldNumber) {
                        4 -> isFolder = v != 0L
                        6 -> sizeBytes = v
                        7 -> version = v.toInt()
                        8 -> isTrashed = v != 0L
                        9 -> isStarred = v != 0L
                        10 -> updatedAtMs = v
                    }
                }
                else -> pos = skipField(bytes, pos, wireType)
            }
        }
        return GrpcFileDelta(
            id = id,
            parentId = parentId,
            name = name,
            isFolder = isFolder,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            version = version,
            isTrashed = isTrashed,
            isStarred = isStarred,
            updatedAtMs = updatedAtMs
        )
    }

    fun encodeSyncClientFrame(frame: GrpcSyncClientFrame): ByteArray {
        val out = ByteArrayOutputStream()
        writeString(1, frame.clientId, out)
        writeInt64(2, frame.sinceCursor, out)
        writeInt64(3, frame.sentAtMs, out)
        writeString(4, frame.eventType, out)
        frame.delta?.let { writeMessage(5, encodeFileDelta(it), out) }
        return out.toByteArray()
    }

    fun decodeSyncClientFrame(bytes: ByteArray): GrpcSyncClientFrame {
        var clientId = ""
        var sinceCursor = 0L
        var sentAtMs = 0L
        var eventType = ""
        var delta: GrpcFileDelta? = null

        var pos = 0
        while (pos < bytes.size) {
            val (tag, afterTag) = decodeVarint(bytes, pos)
            pos = afterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (fieldNumber) {
                1, 4 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    val str = String(bytes, afterLen, end - afterLen, Charsets.UTF_8)
                    pos = end
                    if (fieldNumber == 1) clientId = str else eventType = str
                }
                2, 3 -> {
                    val (v, afterV) = decodeVarint(bytes, pos)
                    pos = afterV
                    if (fieldNumber == 2) sinceCursor = v else sentAtMs = v
                }
                5 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    delta = decodeFileDelta(bytes.copyOfRange(afterLen, end))
                    pos = end
                }
                else -> pos = skipField(bytes, pos, wireType)
            }
        }
        return GrpcSyncClientFrame(clientId, sinceCursor, sentAtMs, eventType, delta)
    }

    fun encodeSyncServerFrame(frame: GrpcSyncServerFrame): ByteArray {
        val out = ByteArrayOutputStream()
        writeInt64(1, frame.serverCursor, out)
        writeInt64(2, frame.sentAtMs, out)
        writeString(3, frame.eventType, out)
        writeInt64(4, frame.activeStreams.toLong(), out)
        frame.delta?.let { writeMessage(5, encodeFileDelta(it), out) }
        writeString(6, frame.message, out)
        return out.toByteArray()
    }

    fun decodeSyncServerFrame(bytes: ByteArray): GrpcSyncServerFrame {
        var serverCursor = 0L
        var sentAtMs = 0L
        var eventType = ""
        var activeStreams = 0
        var delta: GrpcFileDelta? = null
        var message = ""

        var pos = 0
        while (pos < bytes.size) {
            val (tag, afterTag) = decodeVarint(bytes, pos)
            pos = afterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (fieldNumber) {
                1, 2, 4 -> {
                    val (v, afterV) = decodeVarint(bytes, pos)
                    pos = afterV
                    when (fieldNumber) {
                        1 -> serverCursor = v
                        2 -> sentAtMs = v
                        4 -> activeStreams = v.toInt()
                    }
                }
                3, 6 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    val str = String(bytes, afterLen, end - afterLen, Charsets.UTF_8)
                    pos = end
                    if (fieldNumber == 3) eventType = str else message = str
                }
                5 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    delta = decodeFileDelta(bytes.copyOfRange(afterLen, end))
                    pos = end
                }
                else -> pos = skipField(bytes, pos, wireType)
            }
        }
        return GrpcSyncServerFrame(serverCursor, sentAtMs, eventType, activeStreams, delta, message)
    }

    fun encodePingRequest(clientSentMs: Long, clientId: String = "android"): ByteArray {
        val out = ByteArrayOutputStream()
        writeInt64(1, clientSentMs, out)
        writeString(2, clientId, out)
        return out.toByteArray()
    }

    fun decodePingResponse(bytes: ByteArray): GrpcPingResponse {
        var clientSentMs = 0L
        var serverTimeMs = 0L
        var activeStreams = 0
        var protocol = ""
        var latestCursor = 0L

        var pos = 0
        while (pos < bytes.size) {
            val (tag, afterTag) = decodeVarint(bytes, pos)
            pos = afterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (fieldNumber) {
                1, 2, 3, 5 -> {
                    val (v, afterV) = decodeVarint(bytes, pos)
                    pos = afterV
                    when (fieldNumber) {
                        1 -> clientSentMs = v
                        2 -> serverTimeMs = v
                        3 -> activeStreams = v.toInt()
                        5 -> latestCursor = v
                    }
                }
                4 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    protocol = String(bytes, afterLen, end - afterLen, Charsets.UTF_8)
                    pos = end
                }
                else -> pos = skipField(bytes, pos, wireType)
            }
        }
        return GrpcPingResponse(clientSentMs, serverTimeMs, activeStreams, protocol, latestCursor)
    }

    fun decodeStatusResponse(bytes: ByteArray): GrpcStatusResponse {
        var state = ""
        var activeStreams = 0
        var connectedClients = 0
        var totalFramesIn = 0L
        var totalFramesOut = 0L
        var latestCursor = 0L
        var lastEventAtMs = 0L
        var grpcPort = 50051
        var protocol = "gRPC/HTTP2"
        var uptimeSec = 0L

        var pos = 0
        while (pos < bytes.size) {
            val (tag, afterTag) = decodeVarint(bytes, pos)
            pos = afterTag
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when (fieldNumber) {
                1, 9 -> {
                    val (len, afterLen) = decodeVarint(bytes, pos)
                    val end = afterLen + len.toInt()
                    val str = String(bytes, afterLen, end - afterLen, Charsets.UTF_8)
                    pos = end
                    if (fieldNumber == 1) state = str else protocol = str
                }
                2, 3, 4, 5, 6, 7, 8, 10 -> {
                    val (v, afterV) = decodeVarint(bytes, pos)
                    pos = afterV
                    when (fieldNumber) {
                        2 -> activeStreams = v.toInt()
                        3 -> connectedClients = v.toInt()
                        4 -> totalFramesIn = v
                        5 -> totalFramesOut = v
                        6 -> latestCursor = v
                        7 -> lastEventAtMs = v
                        8 -> grpcPort = v.toInt()
                        10 -> uptimeSec = v
                    }
                }
                else -> pos = skipField(bytes, pos, wireType)
            }
        }
        return GrpcStatusResponse(
            state = state,
            activeStreams = activeStreams,
            connectedClients = connectedClients,
            totalFramesIn = totalFramesIn,
            totalFramesOut = totalFramesOut,
            latestCursor = latestCursor,
            lastEventAtMs = lastEventAtMs,
            grpcPort = grpcPort,
            protocol = protocol,
            uptimeSec = uptimeSec
        )
    }

    /** Wraps a serialized protobuf payload into the standard 5-byte gRPC Length-Prefixed-Message frame. */
    fun encodeGrpcFrame(payload: ByteArray, flags: Int = 0): ByteArray {
        val frame = ByteArray(5 + payload.size)
        frame[0] = (flags and 0xFF).toByte()
        ByteBuffer.wrap(frame, 1, 4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size)
        System.arraycopy(payload, 0, frame, 5, payload.size)
        return frame
    }

    fun parseGrpcWebTrailers(payload: ByteArray): Pair<Int, String> {
        val text = payload.toString(Charsets.UTF_8)
        var status = 0
        var message = ""
        text.split("\r\n", "\n").forEach { line ->
            val colon = line.indexOf(':')
            if (colon > 0) {
                val k = line.substring(0, colon).trim().lowercase()
                val v = line.substring(colon + 1).trim()
                when (k) {
                    "grpc-status" -> status = v.toIntOrNull() ?: 0
                    "grpc-message" -> message = v
                }
            }
        }
        return status to message
    }
}

enum class GrpcSyncState(val label: String) {
    IDLE("Ready"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    STREAMING("Streaming"),
    RECONNECTING("Reconnecting"),
    ERROR("Offline")
}

data class GrpcConnectionStatus(
    val state: GrpcSyncState = GrpcSyncState.IDLE,
    val transport: String = "gRPC/H2C",
    val endpoint: String = "",
    val activeStreams: Int = 0,
    val latencyMs: Long = 0L,
    val framesIn: Long = 0L,
    val framesOut: Long = 0L,
    val latestCursor: Long = 0L,
    val lastMessageAtMs: Long = 0L,
    val lastError: String? = null
)

data class GrpcFileDelta(
    val id: String,
    val parentId: String = "",
    val name: String = "",
    val isFolder: Boolean = false,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val version: Int = 1,
    val isTrashed: Boolean = false,
    val isStarred: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class GrpcSyncClientFrame(
    val clientId: String,
    val sinceCursor: Long = 0L,
    val sentAtMs: Long = System.currentTimeMillis(),
    val eventType: String = GrpcSyncProtocol.EVENT_HEARTBEAT,
    val delta: GrpcFileDelta? = null
)

data class GrpcSyncServerFrame(
    val serverCursor: Long = 0L,
    val sentAtMs: Long = 0L,
    val eventType: String = "",
    val activeStreams: Int = 0,
    val delta: GrpcFileDelta? = null,
    val message: String = ""
)

data class GrpcPingResponse(
    val clientSentMs: Long,
    val serverTimeMs: Long,
    val activeStreams: Int,
    val protocol: String,
    val latestCursor: Long
)

data class GrpcStatusResponse(
    val state: String,
    val activeStreams: Int,
    val connectedClients: Int,
    val totalFramesIn: Long,
    val totalFramesOut: Long,
    val latestCursor: Long,
    val lastEventAtMs: Long,
    val grpcPort: Int,
    val protocol: String,
    val uptimeSec: Long
)

data class DecodedGrpcFrame(
    val flags: Int,
    val payload: ByteArray
) {
    val isTrailers: Boolean get() = (flags and 0x80) != 0
}

/** Stateful streaming decoder for 5-byte gRPC Length-Prefixed-Message frames across arbitrary chunk splits. */
class GrpcFrameDecoder {
    private var buffer = ByteArray(0)

    fun push(chunk: ByteArray, offset: Int = 0, length: Int = chunk.size - offset): List<DecodedGrpcFrame> {
        if (length <= 0) return emptyList()
        val combined = ByteArray(buffer.size + length)
        System.arraycopy(buffer, 0, combined, 0, buffer.size)
        System.arraycopy(chunk, offset, combined, buffer.size, length)
        buffer = combined

        val out = ArrayList<DecodedGrpcFrame>()
        var cursor = 0
        while (buffer.size - cursor >= 5) {
            val flags = buffer[cursor].toInt() and 0xFF
            val msgLen = ByteBuffer.wrap(buffer, cursor + 1, 4).order(ByteOrder.BIG_ENDIAN).int
            if (msgLen < 0) {
                throw IllegalStateException("Invalid negative gRPC frame length")
            }
            if (buffer.size - cursor < 5 + msgLen) break
            val payload = buffer.copyOfRange(cursor + 5, cursor + 5 + msgLen)
            out.add(DecodedGrpcFrame(flags, payload))
            cursor += 5 + msgLen
        }
        if (cursor > 0) {
            buffer = buffer.copyOfRange(cursor, buffer.size)
        }
        return out
    }

    fun reset() {
        buffer = ByteArray(0)
    }
}
