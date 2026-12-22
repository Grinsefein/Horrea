package com.lateinlabs.pocketdrive.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val ok: Boolean,
    val name: String? = null,
    val version: String? = null,
    val engine: String? = null,
    val uptimeSec: Long = 0L
)

@JsonClass(generateAdapter = true)
data class AuthStatusResponse(
    val needsAdminSetup: Boolean = false,
    val passcodeConfigured: Boolean = false,
    val registrationMode: String = "browser_only",
    val browserAuthUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class AuthRequest(
    val password: String,
    val username: String? = null,
    val email: String? = null,
    val displayName: String? = null,
    val adminPasscode: String? = null
)

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: String,
    val username: String? = null,
    val displayName: String? = null,
    val name: String? = null,
    val email: String? = null,
    val role: String = "user"
) {
    val resolvedUsername: String
        get() = username?.takeIf { it.isNotBlank() }
            ?: email?.takeIf { it.isNotBlank() }
            ?: id
    val resolvedDisplayName: String
        get() = displayName?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: resolvedUsername
}

@JsonClass(generateAdapter = true)
data class AuthResponse(
    val token: String,
    val user: UserDto
)

@JsonClass(generateAdapter = true)
data class PairExchangeRequest(
    val pairCode: String
)

@JsonClass(generateAdapter = true)
data class AppChallengeExchangeRequest(
    val code: String,
    val codeVerifier: String,
    val state: String
)

@JsonClass(generateAdapter = true)
data class MeResponse(
    val user: UserDto
)

@JsonClass(generateAdapter = true)
data class LogoutResponse(
    val ok: Boolean = true
)

@JsonClass(generateAdapter = true)
data class QrPairPayload(
    val type: String = "",
    val url: String = "",
    val pairCode: String = ""
)

@JsonClass(generateAdapter = true)
data class QuotaResponse(
    val usedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val folderCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class FileDto(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val isFolder: Boolean = false,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val isStarred: Boolean = false,
    val isSpam: Boolean = false,
    val spamAt: Long? = null,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val version: Int = 1,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val shareToken: String? = null,
    val shareUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class FileListResponse(
    val items: List<FileDto> = emptyList(),
    val serverTime: Long = 0L
)

@JsonClass(generateAdapter = true)
data class CreateFolderRequest(
    val id: String? = null,
    val name: String,
    val parentId: String? = null
)

@JsonClass(generateAdapter = true)
data class PatchFileRequest(
    val name: String? = null,
    val parentId: String? = null,
    val isStarred: Boolean? = null,
    val isSpam: Boolean? = null,
    val isTrashed: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class CopyFileRequest(
    val id: String? = null,
    val name: String? = null
)

@JsonClass(generateAdapter = true)
data class BatchFileRequest(
    val ids: List<String>,
    val action: String,
    val parentId: String? = null
)

@JsonClass(generateAdapter = true)
data class BatchFileResponse(
    val processed: Int = 0
)

@JsonClass(generateAdapter = true)
data class UploadInitRequest(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val mimeType: String,
    val totalBytes: Long
)

@JsonClass(generateAdapter = true)
data class UploadInitResponse(
    val uploadId: String,
    val fileId: String? = null,
    val receivedBytes: Long = 0L
)

@JsonClass(generateAdapter = true)
data class CreateShareRequest(
    val fileId: String,
    val expiresInHours: Int? = null,
    val password: String? = null
)

@JsonClass(generateAdapter = true)
data class ShareDto(
    val id: String,
    val fileId: String,
    val token: String,
    val publicUrl: String,
    val expiresAt: Long? = null,
    val passwordProtected: Boolean = false,
    val createdAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class UpdateProfileRequest(
    val displayName: String
)

@JsonClass(generateAdapter = true)
data class PublicShareItemDto(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val isFolder: Boolean = false,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val updatedAt: Long = 0L,
    val downloadUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class PublicShareCrumbDto(
    val id: String,
    val name: String
)

@JsonClass(generateAdapter = true)
data class PublicShareInfoResponse(
    val token: String,
    val shareUrl: String = "",
    val ownerDisplayName: String = "PocketDrive User",
    val expiresAt: Long? = null,
    val passwordProtected: Boolean = false,
    val rootItem: PublicShareItemDto,
    val currentFolder: PublicShareItemDto? = null,
    val breadcrumbs: List<PublicShareCrumbDto> = emptyList(),
    val children: List<PublicShareItemDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class FileVersionDto(
    val id: String,
    val fileId: String,
    val version: Int,
    val sizeBytes: Long = 0L,
    val mimeType: String = "application/octet-stream",
    val createdAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class FileVersionsResponse(
    val fileId: String,
    val currentVersion: Int = 1,
    val versions: List<FileVersionDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SignedUrlResponse(
    val url: String,
    val expiresAt: Long = 0L,
    val mimeType: String? = null
)

@JsonClass(generateAdapter = true)
data class SharedDriveDto(
    val id: String,
    val name: String,
    val role: String = "viewer",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class PermissionDto(
    val nodeId: String,
    val principalKind: String = "user",
    val principalId: String,
    val principalName: String,
    val role: String = "viewer",
    val inheritedFromName: String? = null
)

@JsonClass(generateAdapter = true)
data class CommentDto(
    val id: String,
    val nodeId: String,
    val authorName: String,
    val body: String,
    val createdAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class ActivityDto(
    val id: String,
    val nodeId: String,
    val actorName: String,
    val kind: String,
    val summary: String,
    val createdAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class ChangeFeedItemDto(
    val seq: Long,
    val nodeId: String,
    val kind: String,
    val ts: Long = 0L
)

@JsonClass(generateAdapter = true)
data class ChangeFeedResponse(
    val cursor: Long = 0L,
    val changes: List<ChangeFeedItemDto> = emptyList(),
    val fullRefreshRequired: Boolean = false
)
