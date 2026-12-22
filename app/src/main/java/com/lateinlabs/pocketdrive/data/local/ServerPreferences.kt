package com.lateinlabs.pocketdrive.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "pocketdrive_prefs")

enum class StorageMode {
    LOCAL_VAULT,
    SELF_HOSTED
}

enum class ViewLayout {
    LIST,
    GRID
}

enum class SortOption(val label: String) {
    MODIFIED("Last modified"),
    NAME("Name"),
    SIZE("Size"),
    TYPE("Type")
}

enum class AppLanguage(val tag: String, val nativeLabel: String) {
    SYSTEM("", "System default"),
    ENGLISH("en", "English"),
    GERMAN("de", "Deutsch"),
    SPANISH("es", "Español"),
    FRENCH("fr", "Français")
}

enum class SyncNetworkPolicy(val label: String, val description: String) {
    WIFI_ONLY("Wi-Fi only", "Sync & back up only on unmetered Wi-Fi"),
    WIFI_AND_MOBILE("Wi-Fi & mobile data", "Use any active connection for sync & backups")
}

enum class ShareQuality(
    val label: String,
    val description: String,
    val maxDimensionPx: Int?,
    val jpegQuality: Int
) {
    ORIGINAL("Original", "Full quality without compression", null, 100),
    HIGH("High (2048px)", "Sharp images with smaller file size", 2048, 88),
    DATA_SAVER("Data saver (1280px)", "Fastest upload & sharing on slow links", 1280, 72)
}

enum class DownloadQuality(
    val apiValue: String,
    val label: String,
    val description: String,
    val maxDimensionPx: Int?,
    val jpegQuality: Int
) {
    ORIGINAL("original", "Original", "Full resolution & exact file size", null, 100),
    HIGH("high", "Balanced (2048px)", "Sharp previews, ~50–70% smaller", 2048, 86),
    MEDIUM("medium", "Compact (1280px)", "Faster downloads, ~75–85% smaller", 1280, 74),
    LOW("low", "Ultra saver (800px)", "Minimal data use on slow or metered links", 800, 62)
}

data class SavedAccount(
    val serverUrl: String,
    val username: String,
    val displayName: String,
    val authToken: String,
    val role: String = "user"
)

data class ServerConfig(
    val serverUrl: String = "",
    val username: String = "Local User",
    val displayName: String = "Local Vault",
    val authToken: String = "",
    val activeMode: StorageMode = StorageMode.LOCAL_VAULT,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorPreset: ThemeColorPreset = ThemeColorPreset.DRIVE_BLUE,
    val hapticsEnabled: Boolean = true,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val autoBackupEnabled: Boolean = false,
    val backupFolderUri: String = "",
    val backupFolderLabel: String = "",
    val lastAutoBackupAt: Long = 0L,
    val autoPurgeEnabled: Boolean = true,
    val trashRetentionDays: Int = 30,
    val syncNetworkPolicy: SyncNetworkPolicy = SyncNetworkPolicy.WIFI_AND_MOBILE,
    val downloadQualityWifi: DownloadQuality = DownloadQuality.ORIGINAL,
    val downloadQualityMetered: DownloadQuality = DownloadQuality.MEDIUM,
    val respectSystemDataSaver: Boolean = true,
    val shareQuality: ShareQuality = ShareQuality.ORIGINAL,
    val readOnlyMode: Boolean = false,
    val notifySyncAndBackup: Boolean = true,
    val notifySharingActivity: Boolean = true,
    val notifyStorageAlerts: Boolean = true,
    val viewLayout: ViewLayout = ViewLayout.LIST,
    val sortOption: SortOption = SortOption.MODIFIED,
    val quotaUsedBytes: Long = 0L,
    val quotaTotalBytes: Long = 10L * 1024L * 1024L * 1024L,
    val lastSyncAt: Long = 0L,
    val savedAccounts: List<SavedAccount> = emptyList(),
    val lruCacheLimitBytes: Long = 512L * 1024L * 1024L,
    val filesOriginUrl: String = "",
    val changeFeedCursor: Long = 0L,
    val signedUrlsEnabled: Boolean = true,
    val mimeSniffingStrict: Boolean = true,
    val grpcPort: Int = 50051,
    val grpcSyncEnabled: Boolean = true
)

class ServerPreferences(private val context: Context) {

    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val USERNAME = stringPreferencesKey("username")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val ACTIVE_MODE = stringPreferencesKey("active_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val COLOR_PRESET = stringPreferencesKey("color_preset")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val BACKUP_FOLDER_URI = stringPreferencesKey("backup_folder_uri")
        val BACKUP_FOLDER_LABEL = stringPreferencesKey("backup_folder_label")
        val LAST_AUTO_BACKUP_AT = longPreferencesKey("last_auto_backup_at")
        val BACKUP_MANIFEST_JSON = stringPreferencesKey("backup_manifest_json")
        val AUTO_PURGE_ENABLED = booleanPreferencesKey("auto_purge_enabled")
        val TRASH_RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        val SYNC_NETWORK_POLICY = stringPreferencesKey("sync_network_policy")
        val DOWNLOAD_QUALITY_WIFI = stringPreferencesKey("download_quality_wifi")
        val DOWNLOAD_QUALITY_METERED = stringPreferencesKey("download_quality_metered")
        val RESPECT_SYSTEM_DATA_SAVER = booleanPreferencesKey("respect_system_data_saver")
        val SHARE_QUALITY = stringPreferencesKey("share_quality")
        val READ_ONLY_MODE = booleanPreferencesKey("read_only_mode")
        val NOTIFY_SYNC = booleanPreferencesKey("notify_sync")
        val NOTIFY_SHARING = booleanPreferencesKey("notify_sharing")
        val NOTIFY_STORAGE = booleanPreferencesKey("notify_storage")
        val VIEW_LAYOUT = stringPreferencesKey("view_layout")
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val QUOTA_USED = longPreferencesKey("quota_used")
        val QUOTA_TOTAL = longPreferencesKey("quota_total")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val SAVED_ACCOUNTS_JSON = stringPreferencesKey("saved_accounts_json")
        val LRU_CACHE_LIMIT_BYTES = longPreferencesKey("lru_cache_limit_bytes")
        val FILES_ORIGIN_URL = stringPreferencesKey("files_origin_url")
        val CHANGE_FEED_CURSOR = longPreferencesKey("change_feed_cursor")
        val SIGNED_URLS_ENABLED = booleanPreferencesKey("signed_urls_enabled")
        val MIME_SNIFFING_STRICT = booleanPreferencesKey("mime_sniffing_strict")
        val GRPC_PORT = intPreferencesKey("grpc_port")
        val GRPC_SYNC_ENABLED = booleanPreferencesKey("grpc_sync_enabled")
    }

    val configFlow: Flow<ServerConfig> = context.dataStore.data.map { prefs ->
        prefs.toServerConfig()
    }

    suspend fun getConfig(): ServerConfig = configFlow.first()

    suspend fun saveServerSession(
        serverUrl: String,
        username: String,
        displayName: String,
        authToken: String,
        role: String = "user"
    ) {
        val cleanUrl = serverUrl.trimEnd('/')
        context.dataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = cleanUrl
            prefs[Keys.USERNAME] = username
            prefs[Keys.DISPLAY_NAME] = displayName
            prefs[Keys.AUTH_TOKEN] = authToken
            prefs[Keys.ACTIVE_MODE] = StorageMode.SELF_HOSTED.name

            val existing = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON])
                .filterNot { it.serverUrl == cleanUrl && it.username.equals(username, ignoreCase = true) }
            val updated = listOf(
                SavedAccount(
                    serverUrl = cleanUrl,
                    username = username,
                    displayName = displayName,
                    authToken = authToken,
                    role = role
                )
            ) + existing
            prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(updated)
        }
    }

    suspend fun updateActiveDisplayName(displayName: String) {
        context.dataStore.edit { prefs ->
            val currentUrl = prefs[Keys.SERVER_URL] ?: ""
            val currentUser = prefs[Keys.USERNAME] ?: ""
            prefs[Keys.DISPLAY_NAME] = displayName
            val existing = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON]).map { acc ->
                if (acc.serverUrl == currentUrl && acc.username.equals(currentUser, ignoreCase = true)) {
                    acc.copy(displayName = displayName)
                } else {
                    acc
                }
            }
            prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(existing)
        }
    }

    suspend fun activateSavedAccount(account: SavedAccount) {
        saveServerSession(
            serverUrl = account.serverUrl,
            username = account.username,
            displayName = account.displayName,
            authToken = account.authToken,
            role = account.role
        )
    }

    suspend fun switchToLocalVault() {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_MODE] = StorageMode.LOCAL_VAULT.name
            prefs[Keys.AUTH_TOKEN] = ""
            prefs[Keys.USERNAME] = "Local User"
            prefs[Keys.DISPLAY_NAME] = "Local Vault"
        }
    }

    suspend fun disconnectServer(removeCurrentAccount: Boolean = true) {
        context.dataStore.edit { prefs ->
            val currentUrl = prefs[Keys.SERVER_URL] ?: ""
            val currentUser = prefs[Keys.USERNAME] ?: ""
            if (removeCurrentAccount && currentUrl.isNotBlank() && currentUser.isNotBlank()) {
                val remaining = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON])
                    .filterNot { it.serverUrl == currentUrl && it.username.equals(currentUser, ignoreCase = true) }
                prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(remaining)
            }
            prefs[Keys.AUTH_TOKEN] = ""
            prefs[Keys.ACTIVE_MODE] = StorageMode.LOCAL_VAULT.name
            prefs[Keys.USERNAME] = "Local User"
            prefs[Keys.DISPLAY_NAME] = "Local Vault"
            prefs[Keys.QUOTA_USED] = 0L
            prefs[Keys.LAST_SYNC_AT] = 0L
        }
    }

    suspend fun removeSavedAccount(serverUrl: String, username: String) {
        val cleanUrl = serverUrl.trimEnd('/')
        context.dataStore.edit { prefs ->
            val remaining = parseSavedAccounts(prefs[Keys.SAVED_ACCOUNTS_JSON])
                .filterNot { it.serverUrl == cleanUrl && it.username.equals(username, ignoreCase = true) }
            prefs[Keys.SAVED_ACCOUNTS_JSON] = encodeSavedAccounts(remaining)

            if (prefs[Keys.SERVER_URL] == cleanUrl &&
                (prefs[Keys.USERNAME] ?: "").equals(username, ignoreCase = true)
            ) {
                prefs[Keys.AUTH_TOKEN] = ""
                prefs[Keys.ACTIVE_MODE] = StorageMode.LOCAL_VAULT.name
                prefs[Keys.USERNAME] = "Local User"
                prefs[Keys.DISPLAY_NAME] = "Local Vault"
                prefs[Keys.QUOTA_USED] = 0L
                prefs[Keys.LAST_SYNC_AT] = 0L
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setColorPreset(preset: ThemeColorPreset) {
        context.dataStore.edit { it[Keys.COLOR_PRESET] = preset.name }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setAutoBackupEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_BACKUP_ENABLED] = enabled }
    }

    suspend fun setBackupFolder(uri: String, label: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BACKUP_FOLDER_URI] = uri
            prefs[Keys.BACKUP_FOLDER_LABEL] = label
            prefs[Keys.BACKUP_MANIFEST_JSON] = "{}"
        }
    }

    suspend fun setAutoPurgeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PURGE_ENABLED] = enabled }
    }

    suspend fun setTrashRetentionDays(days: Int) {
        val safeDays = days.coerceIn(1, 365)
        context.dataStore.edit { it[Keys.TRASH_RETENTION_DAYS] = safeDays }
    }

    suspend fun getBackupManifest(): Map<String, String> {
        val raw = context.dataStore.data.first()[Keys.BACKUP_MANIFEST_JSON].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, obj.optString(k))
                }
            }
        }.getOrDefault(emptyMap())
    }

    suspend fun saveBackupManifestAndTimestamp(manifest: Map<String, String>, timestamp: Long) {
        val obj = JSONObject()
        manifest.forEach { (k, v) -> obj.put(k, v) }
        context.dataStore.edit { prefs ->
            prefs[Keys.BACKUP_MANIFEST_JSON] = obj.toString()
            prefs[Keys.LAST_AUTO_BACKUP_AT] = timestamp
        }
    }

    suspend fun setSyncNetworkPolicy(policy: SyncNetworkPolicy) {
        context.dataStore.edit { it[Keys.SYNC_NETWORK_POLICY] = policy.name }
    }

    suspend fun setDownloadQualityWifi(quality: DownloadQuality) {
        context.dataStore.edit { it[Keys.DOWNLOAD_QUALITY_WIFI] = quality.name }
    }

    suspend fun setDownloadQualityMetered(quality: DownloadQuality) {
        context.dataStore.edit { it[Keys.DOWNLOAD_QUALITY_METERED] = quality.name }
    }

    suspend fun setRespectSystemDataSaver(enabled: Boolean) {
        context.dataStore.edit { it[Keys.RESPECT_SYSTEM_DATA_SAVER] = enabled }
    }

    suspend fun setShareQuality(quality: ShareQuality) {
        context.dataStore.edit { it[Keys.SHARE_QUALITY] = quality.name }
    }

    suspend fun setReadOnlyMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.READ_ONLY_MODE] = enabled }
    }

    suspend fun setNotificationCategories(sync: Boolean, sharing: Boolean, storage: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.NOTIFY_SYNC] = sync
            prefs[Keys.NOTIFY_SHARING] = sharing
            prefs[Keys.NOTIFY_STORAGE] = storage
        }
    }

    suspend fun setViewLayout(layout: ViewLayout) {
        context.dataStore.edit { it[Keys.VIEW_LAYOUT] = layout.name }
    }

    suspend fun setSortOption(option: SortOption) {
        context.dataStore.edit { it[Keys.SORT_OPTION] = option.name }
    }

    suspend fun updateQuotaAndSync(usedBytes: Long, totalBytes: Long, lastSyncAt: Long) {
        context.dataStore.edit { prefs ->
            prefs[Keys.QUOTA_USED] = usedBytes
            prefs[Keys.QUOTA_TOTAL] = totalBytes
            prefs[Keys.LAST_SYNC_AT] = lastSyncAt
        }
    }

    suspend fun setLruCacheLimitBytes(bytes: Long) {
        context.dataStore.edit { it[Keys.LRU_CACHE_LIMIT_BYTES] = bytes.coerceAtLeast(0L) }
    }

    suspend fun setFilesOriginUrl(url: String) {
        context.dataStore.edit { it[Keys.FILES_ORIGIN_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setChangeFeedCursor(cursor: Long) {
        context.dataStore.edit { it[Keys.CHANGE_FEED_CURSOR] = cursor.coerceAtLeast(0L) }
    }

    suspend fun setSignedUrlsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SIGNED_URLS_ENABLED] = enabled }
    }

    suspend fun setMimeSniffingStrict(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MIME_SNIFFING_STRICT] = enabled }
    }

    suspend fun setGrpcPort(port: Int) {
        context.dataStore.edit { it[Keys.GRPC_PORT] = port.coerceIn(1, 65535) }
    }

    suspend fun setGrpcSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GRPC_SYNC_ENABLED] = enabled }
    }

    private fun parseSavedAccounts(raw: String?): List<SavedAccount> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val url = obj.optString("serverUrl")
                    val user = obj.optString("username")
                    val token = obj.optString("authToken")
                    if (url.isNotBlank() && user.isNotBlank() && token.isNotBlank()) {
                        add(
                            SavedAccount(
                                serverUrl = url,
                                username = user,
                                displayName = obj.optString("displayName", user),
                                authToken = token,
                                role = obj.optString("role", "user")
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSavedAccounts(accounts: List<SavedAccount>): String {
        val arr = JSONArray()
        accounts.forEach { acc ->
            arr.put(
                JSONObject()
                    .put("serverUrl", acc.serverUrl)
                    .put("username", acc.username)
                    .put("displayName", acc.displayName)
                    .put("authToken", acc.authToken)
                    .put("role", acc.role)
            )
        }
        return arr.toString()
    }

    private fun Preferences.toServerConfig(): ServerConfig {
        val mode = this[Keys.ACTIVE_MODE]?.let {
            runCatching { StorageMode.valueOf(it) }.getOrNull()
        } ?: StorageMode.LOCAL_VAULT
        val theme = this[Keys.THEME_MODE]?.let {
            runCatching { ThemeMode.valueOf(it) }.getOrNull()
        } ?: ThemeMode.SYSTEM
        val colorPreset = this[Keys.COLOR_PRESET]?.let {
            runCatching { ThemeColorPreset.valueOf(it) }.getOrNull()
        } ?: ThemeColorPreset.DRIVE_BLUE
        val appLanguage = this[Keys.APP_LANGUAGE]?.let {
            runCatching { AppLanguage.valueOf(it) }.getOrNull()
        } ?: AppLanguage.SYSTEM
        val networkPolicy = this[Keys.SYNC_NETWORK_POLICY]?.let {
            runCatching { SyncNetworkPolicy.valueOf(it) }.getOrNull()
        } ?: SyncNetworkPolicy.WIFI_AND_MOBILE
        val downloadQualityWifi = this[Keys.DOWNLOAD_QUALITY_WIFI]?.let {
            runCatching { DownloadQuality.valueOf(it) }.getOrNull()
        } ?: DownloadQuality.ORIGINAL
        val downloadQualityMetered = this[Keys.DOWNLOAD_QUALITY_METERED]?.let {
            runCatching { DownloadQuality.valueOf(it) }.getOrNull()
        } ?: DownloadQuality.MEDIUM
        val shareQuality = this[Keys.SHARE_QUALITY]?.let {
            runCatching { ShareQuality.valueOf(it) }.getOrNull()
        } ?: ShareQuality.ORIGINAL
        val layout = this[Keys.VIEW_LAYOUT]?.let {
            runCatching { ViewLayout.valueOf(it) }.getOrNull()
        } ?: ViewLayout.LIST
        val sort = this[Keys.SORT_OPTION]?.let {
            runCatching { SortOption.valueOf(it) }.getOrNull()
        } ?: SortOption.MODIFIED

        return ServerConfig(
            serverUrl = this[Keys.SERVER_URL] ?: "",
            username = this[Keys.USERNAME] ?: "Local User",
            displayName = this[Keys.DISPLAY_NAME] ?: "Local Vault",
            authToken = this[Keys.AUTH_TOKEN] ?: "",
            activeMode = mode,
            themeMode = theme,
            colorPreset = colorPreset,
            hapticsEnabled = this[Keys.HAPTICS_ENABLED] ?: true,
            appLanguage = appLanguage,
            autoBackupEnabled = this[Keys.AUTO_BACKUP_ENABLED] ?: false,
            backupFolderUri = this[Keys.BACKUP_FOLDER_URI] ?: "",
            backupFolderLabel = this[Keys.BACKUP_FOLDER_LABEL] ?: "",
            lastAutoBackupAt = this[Keys.LAST_AUTO_BACKUP_AT] ?: 0L,
            autoPurgeEnabled = this[Keys.AUTO_PURGE_ENABLED] ?: true,
            trashRetentionDays = (this[Keys.TRASH_RETENTION_DAYS] ?: 30).coerceIn(1, 365),
            syncNetworkPolicy = networkPolicy,
            downloadQualityWifi = downloadQualityWifi,
            downloadQualityMetered = downloadQualityMetered,
            respectSystemDataSaver = this[Keys.RESPECT_SYSTEM_DATA_SAVER] ?: true,
            shareQuality = shareQuality,
            readOnlyMode = this[Keys.READ_ONLY_MODE] ?: false,
            notifySyncAndBackup = this[Keys.NOTIFY_SYNC] ?: true,
            notifySharingActivity = this[Keys.NOTIFY_SHARING] ?: true,
            notifyStorageAlerts = this[Keys.NOTIFY_STORAGE] ?: true,
            viewLayout = layout,
            sortOption = sort,
            quotaUsedBytes = this[Keys.QUOTA_USED] ?: 0L,
            quotaTotalBytes = this[Keys.QUOTA_TOTAL] ?: (10L * 1024L * 1024L * 1024L),
            lastSyncAt = this[Keys.LAST_SYNC_AT] ?: 0L,
            savedAccounts = parseSavedAccounts(this[Keys.SAVED_ACCOUNTS_JSON]),
            lruCacheLimitBytes = this[Keys.LRU_CACHE_LIMIT_BYTES] ?: (512L * 1024L * 1024L),
            filesOriginUrl = this[Keys.FILES_ORIGIN_URL] ?: "",
            changeFeedCursor = this[Keys.CHANGE_FEED_CURSOR] ?: 0L,
            signedUrlsEnabled = this[Keys.SIGNED_URLS_ENABLED] ?: true,
            mimeSniffingStrict = this[Keys.MIME_SNIFFING_STRICT] ?: true,
            grpcPort = (this[Keys.GRPC_PORT] ?: 50051).coerceIn(1, 65535),
            grpcSyncEnabled = this[Keys.GRPC_SYNC_ENABLED] ?: true
        )
    }
}
