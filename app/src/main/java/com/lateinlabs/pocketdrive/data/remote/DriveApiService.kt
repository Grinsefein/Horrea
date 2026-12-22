package com.lateinlabs.pocketdrive.data.remote

import android.content.Context
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import java.io.File
import java.util.concurrent.TimeUnit

interface DriveApiService {

    @GET("api/v1/health")
    suspend fun health(): HealthResponse

    @GET("api/v1/auth/status")
    suspend fun authStatus(): AuthStatusResponse

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: AuthRequest): AuthResponse

    @GET("api/v1/auth/me")
    suspend fun me(): MeResponse

    @POST("api/v1/auth/logout")
    suspend fun logout(): LogoutResponse

    @POST("api/v1/auth/pair-exchange")
    suspend fun exchangePairCode(@Body body: PairExchangeRequest): AuthResponse

    @POST("api/v1/auth/app-challenge/exchange")
    suspend fun exchangeAppChallenge(@Body body: AppChallengeExchangeRequest): AuthResponse

    @GET("api/quota")
    suspend fun getQuota(): QuotaResponse

    @GET("api/files")
    suspend fun listFiles(
        @Query("all") all: Boolean = true,
        @Query("since") since: Long? = null,
        @Query("limit") limit: Int = 1000
    ): FileListResponse

    @POST("api/folders")
    suspend fun createFolder(@Body body: CreateFolderRequest): FileDto

    @Multipart
    @POST("api/files/upload")
    suspend fun uploadFile(
        @Part file: MultipartBody.Part,
        @Part("id") id: RequestBody,
        @Part("name") name: RequestBody,
        @Part("parentId") parentId: RequestBody?,
        @Part("mimeType") mimeType: RequestBody
    ): FileDto

    @POST("api/files/upload-init")
    suspend fun uploadInit(@Body body: UploadInitRequest): UploadInitResponse

    @PUT("api/files/upload-chunk/{uploadId}")
    suspend fun uploadChunk(
        @Path("uploadId") uploadId: String,
        @Body chunk: RequestBody
    ): UploadInitResponse

    @POST("api/files/upload-complete/{uploadId}")
    suspend fun uploadComplete(@Path("uploadId") uploadId: String): FileDto

    @PUT("api/files/{id}/content")
    suspend fun updateFileContent(
        @Path("id") id: String,
        @Body content: RequestBody,
        @Header("If-Match") ifMatchVersion: String? = null
    ): FileDto

    @GET("api/files/{id}/versions")
    suspend fun listFileVersions(@Path("id") id: String): FileVersionsResponse

    @POST("api/files/{id}/versions/{versionId}/restore")
    suspend fun restoreFileVersion(
        @Path("id") id: String,
        @Path("versionId") versionId: String
    ): FileDto

    @POST("api/files/{id}/copy")
    suspend fun copyFile(
        @Path("id") id: String,
        @Body body: CopyFileRequest
    ): FileDto

    @POST("api/files/batch")
    suspend fun batchAction(@Body body: BatchFileRequest): BatchFileResponse

    @Streaming
    @GET("api/files/{id}/download")
    suspend fun downloadFile(
        @Path("id") id: String,
        @Query("quality") quality: String? = null,
        @Query("maxDim") maxDim: Int? = null
    ): Response<ResponseBody>

    @PATCH("api/files/{id}")
    suspend fun patchFile(
        @Path("id") id: String,
        @Body body: PatchFileRequest
    ): FileDto

    @DELETE("api/files/{id}")
    suspend fun deleteFile(@Path("id") id: String)

    @DELETE("api/trash")
    suspend fun emptyTrash()

    @DELETE("api/trash/expired")
    suspend fun purgeExpiredTrash(@Query("days") days: Int = 30)

    @DELETE("api/spam")
    suspend fun emptySpam()

    @POST("api/shares")
    suspend fun createShare(@Body body: CreateShareRequest): ShareDto

    @DELETE("api/shares/{fileId}")
    suspend fun revokeShare(@Path("fileId") fileId: String)

    @PATCH("api/users/me")
    suspend fun updateProfile(@Body body: UpdateProfileRequest): UserDto

    @GET("api/public/{token}")
    suspend fun getPublicShareInfo(
        @Path("token") token: String,
        @Query("folderId") folderId: String? = null,
        @Header("X-Share-Password") sharePassword: String? = null
    ): PublicShareInfoResponse

    @Streaming
    @GET("api/public/{token}/download")
    suspend fun downloadPublicShare(
        @Path("token") token: String,
        @Query("fileId") fileId: String? = null,
        @Query("download") download: String? = "1",
        @Query("quality") quality: String? = null,
        @Query("maxDim") maxDim: Int? = null,
        @Header("X-Share-Password") sharePassword: String? = null
    ): Response<ResponseBody>

    // Forward-compatible Rust Drive Blueprint endpoints (optional on Node.js runtime)
    @POST("api/drive/files/{id}/signed-url")
    suspend fun getSignedUrl(
        @Path("id") id: String,
        @Query("quality") quality: String? = null,
        @Query("maxDim") maxDim: Int? = null
    ): SignedUrlResponse

    @GET("api/drive/changes")
    suspend fun getChanges(
        @Query("cursor") cursor: Long = 0L,
        @Query("limit") limit: Int = 200
    ): ChangeFeedResponse
}

object DriveApiClientFactory {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val sharedPool = ConnectionPool(6, 5, TimeUnit.MINUTES)

    @Volatile
    private var sharedCache: Cache? = null

    private fun getOrCreateCache(cacheDir: File?): Cache? {
        if (cacheDir == null) return null
        return sharedCache ?: synchronized(this) {
            sharedCache ?: Cache(File(cacheDir, "http_cache"), 25L * 1024L * 1024L).also {
                sharedCache = it
            }
        }
    }

    fun createOkHttp(authToken: String = "", cacheDir: File? = null): OkHttpClient {
        return OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .apply {
                getOrCreateCache(cacheDir)?.let { cache(it) }
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                    .header("X-PocketDrive-Client", "android")
                if (authToken.isNotBlank()) {
                    builder.header("Authorization", "Bearer $authToken")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    fun normalizeBaseUrl(rawUrl: String): String {
        var cleaned = rawUrl.trim()
        require(cleaned.isNotEmpty()) { "Enter a valid server URL (e.g. http://192.168.1.50:8443)" }
        if (!cleaned.startsWith("http://", ignoreCase = true) && !cleaned.startsWith("https://", ignoreCase = true)) {
            cleaned = "http://$cleaned"
        }
        val normalized = if (cleaned.endsWith("/")) cleaned else "$cleaned/"
        val parsed = normalized.toHttpUrlOrNull()
        require(parsed != null && parsed.host.isNotBlank()) {
            "Invalid server URL. Example: http://192.168.1.50:8443"
        }
        return parsed.toString()
    }

    fun create(baseUrl: String, authToken: String = "", context: Context? = null): DriveApiService {
        val normalized = normalizeBaseUrl(baseUrl)
        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(createOkHttp(authToken, context?.cacheDir))
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(DriveApiService::class.java)
    }
}
