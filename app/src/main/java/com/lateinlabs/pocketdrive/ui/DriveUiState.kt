package com.lateinlabs.pocketdrive.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.DriveRole
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.SavedAccount
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import com.lateinlabs.pocketdrive.data.local.ShareQuality
import com.lateinlabs.pocketdrive.data.local.SharedDriveEntity
import com.lateinlabs.pocketdrive.data.local.SortOption
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.local.SyncOpEntity
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.data.network.NetworkStatusSnapshot
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import com.lateinlabs.pocketdrive.data.remote.PublicShareInfoResponse
import com.lateinlabs.pocketdrive.data.remote.PublicShareItemDto
import com.lateinlabs.pocketdrive.data.repository.ConflictChoice
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.repository.FileVersionSummary
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import retrofit2.HttpException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File

enum class DriveTab(val label: String) {
    HOME("Home"),
    STARRED("Starred"),
    SHARED("Shared"),
    FILES("Files")
}

enum class HomeSubTab(val label: String) {
    SUGGESTED("Suggested"),
    ACTIVITY("Activity")
}

enum class FilesSubTab(val label: String) {
    MY_DRIVE("My Drive"),
    OFFLINE("Offline")
}

enum class DrawerDestination(val label: String) {
    SHARED_DRIVES("Shared Drives"),
    RECENT("Recent"),
    OFFLINE("Offline"),
    SPAM("Spam"),
    TRASH("Trash"),
    SYNC_QUEUE("Sync Queue"),
    SERVER_HUB("Self-Host Server"),
    STORAGE("Storage"),
    SETTINGS("Settings"),
    GUEST_SHARE("Guest Share Viewer")
}

enum class MimeFilter(val label: String) {
    ALL("All"),
    FOLDERS("Folders"),
    PDFS("PDFs"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCS("Docs & Text"),
    STARRED("Starred"),
    SHARED("Shared"),
    OFFLINE("Offline")
}

data class FolderCrumb(
    val id: String?,
    val name: String
)

data class SnackbarEvent(
    val id: Long = System.currentTimeMillis(),
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

data class GuestShareState(
    val inputUrl: String = "",
    val baseUrl: String = "",
    val token: String = "",
    val sharePassword: String = "",
    val passwordRequired: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
    val info: PublicShareInfoResponse? = null
)

data class DriveUiState(
    val config: ServerConfig = ServerConfig(),
    val selectedTab: DriveTab = DriveTab.HOME,
    val homeSubTab: HomeSubTab = HomeSubTab.SUGGESTED,
    val filesSubTab: FilesSubTab = FilesSubTab.MY_DRIVE,
    val drawerDestination: DrawerDestination? = null,
    val folderStack: List<FolderCrumb> = listOf(FolderCrumb(null, "My Drive")),
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val selectedMimeFilter: MimeFilter = MimeFilter.ALL,
    val selectedIds: Set<String> = emptySet(),
    val displayedItems: List<FileItemEntity> = emptyList(),
    val suggestedItems: List<FileItemEntity> = emptyList(),
    val allFolders: List<FileItemEntity> = emptyList(),
    val syncOps: List<SyncOpEntity> = emptyList(),
    val pendingSyncCount: Int = 0,
    val localUsedBytes: Long = 0L,
    val isConnecting: Boolean = false,
    val isRefreshing: Boolean = false,
    val isExportingBundle: Boolean = false,
    val errorBanner: String? = null,
    val snackbarEvent: SnackbarEvent? = null,
    val previewFile: FileItemEntity? = null,
    val previewLocalFile: File? = null,
    val previewStreamInfo: Pair<String, String>? = null,
    val isLoadingPreview: Boolean = false,
    val isGuestPreview: Boolean = false,
    val guestShare: GuestShareState = GuestShareState(),
    val networkStatus: NetworkStatusSnapshot = NetworkStatusSnapshot(),
    val tabletSelectedItem: FileItemEntity? = null,
    val versionHistoryItem: FileItemEntity? = null,
    val versionHistoryItems: List<FileVersionSummary> = emptyList(),
    val isLoadingVersions: Boolean = false,
    val conflictItem: FileItemEntity? = null,
    val sharedDrives: List<SharedDriveEntity> = emptyList(),
    val evictableCacheBytes: Long = 0L
)

private data class NavFilterInput(
    val tab: DriveTab,
    val homeSubTab: HomeSubTab,
    val filesSubTab: FilesSubTab,
    val drawer: DrawerDestination?,
    val folderStack: List<FolderCrumb>,
    val searchQuery: String,
    val isSearchActive: Boolean,
    val mimeFilter: MimeFilter
)

private data class TransientStatus(
    val selectedIds: Set<String> = emptySet(),
    val isConnecting: Boolean = false,
    val isRefreshing: Boolean = false,
    val isExportingBundle: Boolean = false,
    val errorBanner: String? = null,
    val snackbarEvent: SnackbarEvent? = null,
    val previewFile: FileItemEntity? = null,
    val previewLocalFile: File? = null,
    val previewStreamInfo: Pair<String, String>? = null,
    val isLoadingPreview: Boolean = false,
    val isGuestPreview: Boolean = false,
    val guestShare: GuestShareState = GuestShareState(),
    val tabletSelectedItem: FileItemEntity? = null,
    val versionHistoryItem: FileItemEntity? = null,
    val versionHistoryItems: List<FileVersionSummary> = emptyList(),
    val isLoadingVersions: Boolean = false,
    val conflictItem: FileItemEntity? = null,
    val evictableCacheBytes: Long = 0L
)
