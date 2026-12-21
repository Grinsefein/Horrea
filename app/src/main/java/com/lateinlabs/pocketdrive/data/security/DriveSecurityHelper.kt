package com.lateinlabs.pocketdrive.data.security

import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Security utilities aligned with the Drive Blueprint spec:
 * - Magic-byte MIME sniffing that downgrades active/unverified types in strict mode.
 * - Optional separate files origin URL validation (e.g. https://files.example.com).
 * - Signed download URL & origin resolution helper.
 */
object DriveSecurityHelper {

    private val DANGEROUS_MIMES = setOf(
        "text/html",
        "application/xhtml+xml",
        "image/svg+xml",
        "application/javascript",
        "text/javascript",
        "application/x-javascript",
        "application/x-msdownload",
        "application/x-sh",
        "application/x-php",
        "text/x-php"
    )

    private val DANGEROUS_EXTENSIONS = setOf(
        "html", "htm", "xhtml", "svg", "svgz", "js", "mjs", "cjs", "php", "sh", "exe", "bat", "cmd"
    )

    /**
     * Inspects magic bytes and downgrades active or spoofed content to `application/octet-stream`
     * when [strict] is true.
     */
    fun sniffSafeMimeType(
        fileName: String,
        declaredMime: String?,
        bytes: ByteArray,
        strict: Boolean = true
    ): String {
        val normalizedDeclared = declaredMime?.trim()?.lowercase()?.substringBefore(';').orEmpty()
        val ext = fileName.substringAfterLast('.', "").lowercase()

        val detected = detectMagicMime(bytes, ext)

        if (strict) {
            if (ext in DANGEROUS_EXTENSIONS || normalizedDeclared in DANGEROUS_MIMES || detected in DANGEROUS_MIMES) {
                return "application/octet-stream"
            }
            if (detected != null) {
                return detected
            }
            if (isLikelyPlainText(bytes)) {
                return when (ext) {
                    "md", "markdown" -> "text/markdown"
                    "csv" -> "text/csv"
                    "json" -> "application/json"
                    "xml" -> "text/xml"
                    else -> "text/plain"
                }
            }
            return if (normalizedDeclared.isNotBlank() && normalizedDeclared !in DANGEROUS_MIMES) {
                normalizedDeclared
            } else {
                "application/octet-stream"
            }
        }

        return detected ?: normalizedDeclared.ifBlank { "application/octet-stream" }
    }

    private fun detectMagicMime(bytes: ByteArray, ext: String): String? {
        if (bytes.size >= 4) {
            // PDF: %PDF
            if (bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte()
            ) {
                return "application/pdf"
            }
            // PNG: 89 50 4E 47
            if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
            ) {
                return "image/png"
            }
            // GIF: GIF8
            if (bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
                bytes[2] == 0x46.toByte() && bytes[3] == 0x38.toByte()
            ) {
                return "image/gif"
            }
            // ZIP / OOXML: PK\x03\x04
            if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
                bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
            ) {
                return when (ext) {
                    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                    else -> "application/zip"
                }
            }
        }
        if (bytes.size >= 3) {
            // JPEG: FF D8 FF
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
                return "image/jpeg"
            }
        }
        if (bytes.size >= 12) {
            // WEBP: RIFF....WEBP
            val isRiff = bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte()
            val isWebp = bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
            if (isRiff && isWebp) return "image/webp"

            // MP4 / MOV: ....ftyp
            if (bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
                bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
            ) {
                return "video/mp4"
            }
        }
        return null
    }

    private fun isLikelyPlainText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return true
        val sampleLen = bytes.size.coerceAtMost(512)
        var suspicious = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b < 0x09 || (b in 0x0E..0x1F)) suspicious++
        }
        // Detect leading HTML/SVG markup so strict mode can downgrade active content.
        val head = String(bytes, 0, sampleLen, Charsets.UTF_8).trimStart().lowercase()
        if (head.startsWith("<!doctype html") || head.startsWith("<html") || head.startsWith("<svg") || head.startsWith("<script")) {
            return false
        }
        return suspicious == 0
    }

    /**
     * Validates an optional separate files origin URL (HTTPS preferred; HTTP allowed for LAN/self-host).
     * Returns normalized origin without trailing slash, or empty string when blank.
     */
    fun validateFilesOriginUrl(raw: String): Result<String> = runCatching {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return@runCatching ""
        val parsed = trimmed.toHttpUrlOrNull()
            ?: error("Enter a valid origin URL such as https://files.example.com")
        require(parsed.scheme == "https" || parsed.scheme == "http") {
            "Files origin must use http:// or https://"
        }
        require(parsed.host.isNotBlank()) { "Files origin host cannot be empty" }
        val portSuffix = if ((parsed.scheme == "http" && parsed.port != 80) ||
            (parsed.scheme == "https" && parsed.port != 443)
        ) {
            ":${parsed.port}"
        } else {
            ""
        }
        "${parsed.scheme}://${parsed.host}$portSuffix"
    }

    /**
     * Resolves download URL using a signed URL when available, or the configured separate
     * files origin URL when set, falling back to the primary server URL.
     */
    fun resolveDownloadUrl(
        fileId: String,
        config: ServerConfig,
        quality: DownloadQuality = DownloadQuality.ORIGINAL,
        signedUrl: String? = null
    ): String {
        if (config.signedUrlsEnabled && !signedUrl.isNullOrBlank()) {
            return signedUrl
        }
        val base = config.filesOriginUrl.takeIf { it.isNotBlank() }?.trimEnd('/')
            ?: config.serverUrl.trimEnd('/')
        val suffix = if (quality == DownloadQuality.ORIGINAL) {
            ""
        } else {
            val maxDimPart = quality.maxDimensionPx?.let { "&maxDim=$it" }.orEmpty()
            "?quality=${quality.apiValue}$maxDimPart"
        }
        return "$base/api/files/$fileId/download$suffix"
    }
}
