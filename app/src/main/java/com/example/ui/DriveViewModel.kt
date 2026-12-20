package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppLanguage
import com.example.data.local.DownloadQuality
import com.example.data.local.DriveRole
import com.example.data.local.FileItemEntity
import com.example.data.local.SavedAccount
import com.example.data.local.ServerConfig
import com.example.data.local.ShareQuality
import com.example.data.local.SharedDriveEntity
import com.example.data.local.SortOption
import com.example.data.local.StorageMode
import com.example.data.local.SyncNetworkPolicy
import com.example.data.local.SyncOpEntity
import com.example.data.local.ViewLayout
import com.example.data.network.NetworkStatusSnapshot
import com.example.data.remote.DriveApiClientFactory
import com.example.data.remote.PublicShareInfoResponse
import com.example.data.remote.PublicShareItemDto
import com.example.data.repository.ConflictChoice
import com.example.data.repository.DriveRepository
import com.example.data.repository.FileVersionSummary
import com.example.ui.theme.ThemeColorPreset
import com.example.ui.theme.ThemeMode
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

class DriveViewModel(application: Application) : AndroidViewModel(application) {

    val repository = DriveRepository(application.applicationContext)

    private val selectedTabFlow = MutableStateFlow(DriveTab.HOME)
    private val homeSubTabFlow = MutableStateFlow(HomeSubTab.SUGGESTED)
    private val filesSubTabFlow = MutableStateFlow(FilesSubTab.MY_DRIVE)
    private val drawerDestFlow = MutableStateFlow<DrawerDestination?>(null)
    private val folderStackFlow = MutableStateFlow(listOf(FolderCrumb(null, "My Drive")))
    private val searchQueryFlow = MutableStateFlow("")
    private val isSearchActiveFlow = MutableStateFlow(false)
    private val mimeFilterFlow = MutableStateFlow(MimeFilter.ALL)
    private val transientFlow = MutableStateFlow(TransientStatus())
    private var previewJob: Job? = null
    private var activePreviewId: String? = null

    init {
        viewModelScope.launch {
            runCatching { repository.autoPurgeExpiredTrashAndSpam(30) }
        }
    }

    private val navSubTabsFlow = combine(
        selectedTabFlow,
        homeSubTabFlow,
        filesSubTabFlow,
        drawerDestFlow
    ) { tab, homeSub, filesSub, drawer ->
        Quad(tab, homeSub, filesSub, drawer)
    }

    private val navFilterFlow = combine(
        navSubTabsFlow,
        folderStackFlow,
        searchQueryFlow,
        isSearchActiveFlow,
        mimeFilterFlow
    ) { tabs, stack, query, searchActive, mime ->
        NavFilterInput(
            tab = tabs.first,
            homeSubTab = tabs.second,
            filesSubTab = tabs.third,
            drawer = tabs.fourth,
            folderStack = stack,
            searchQuery = query,
            isSearchActive = searchActive,
            mimeFilter = mime
        )
    }

    private val listsFlow = combine(
        repository.allActiveFlow,
        repository.spamFlow,
        repository.trashedFlow,
        repository.allFoldersFlow,
        repository.syncOpsFlow,
        repository.pendingSyncCountFlow,
        repository.localUsedBytesFlow,
        repository.sharedDrivesFlow
    ) { values ->
        ListsBundle(
            allActive = @Suppress("UNCHECKED_CAST") (values[0] as List<FileItemEntity>),
            spam = @Suppress("UNCHECKED_CAST") (values[1] as List<FileItemEntity>),
            trashed = @Suppress("UNCHECKED_CAST") (values[2] as List<FileItemEntity>),
            allFolders = @Suppress("UNCHECKED_CAST") (values[3] as List<FileItemEntity>),
            syncOps = @Suppress("UNCHECKED_CAST") (values[4] as List<SyncOpEntity>),
            pendingSyncCount = values[5] as Int,
            localUsedBytes = values[6] as Long,
            sharedDrives = @Suppress("UNCHECKED_CAST") (values[7] as List<SharedDriveEntity>)
        )
    }

    private val networkStatusFlow: StateFlow<NetworkStatusSnapshot> = repository.observeNetworkStatus()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = repository.currentNetworkStatus()
        )

    val uiState: StateFlow<DriveUiState> = combine(
        repository.configFlow,
        navFilterFlow,
        listsFlow,
        transientFlow,
        networkStatusFlow
    ) { config, nav, lists, transient, networkStatus ->
        val activeItems = DriveRepository.filterEffectivelyActive(lists.allActive)
        val activeFolderIds = activeItems.asSequence().filter { it.isFolder }.map { it.id }.toSet()
        val safeFolderStack = if (nav.folderStack.size <= 1) {
            nav.folderStack
        } else {
            val validTail = nav.folderStack.drop(1).takeWhile { it.id == null || it.id in activeFolderIds }
            listOf(nav.folderStack.first()) + validTail
        }
        val currentFolderId = safeFolderStack.lastOrNull()?.id
        val baseList = when {
            nav.isSearchActive || nav.searchQuery.isNotBlank() || nav.mimeFilter != MimeFilter.ALL -> {
                activeItems
            }
            nav.drawer == DrawerDestination.SPAM -> lists.spam
            nav.drawer == DrawerDestination.TRASH -> lists.trashed
            nav.drawer == DrawerDestination.RECENT -> activeItems.filter { !it.isFolder }.take(40)
            nav.drawer == DrawerDestination.OFFLINE -> activeItems.filter { !it.isFolder && (it.isOfflinePinned || it.localCachePath != null) }
            nav.tab == DriveTab.HOME -> {
                if (nav.homeSubTab == HomeSubTab.ACTIVITY) {
                    activeItems.sortedByDescending { it.updatedAt }.take(40)
                } else {
                    activeItems.filter { !it.isFolder }
                }
            }
            nav.tab == DriveTab.STARRED -> activeItems.filter { it.isStarred }
            nav.tab == DriveTab.SHARED -> activeItems.filter { it.shareToken != null }
            nav.tab == DriveTab.FILES -> {
                if (nav.filesSubTab == FilesSubTab.OFFLINE) {
                    activeItems.filter { !it.isFolder && (it.isOfflinePinned || it.localCachePath != null) }
                } else {
                    activeItems.filter { it.parentId == currentFolderId }
                }
            }
            else -> activeItems
        }

        val queryFiltered = if (nav.searchQuery.isBlank()) {
            baseList
        } else {
            val q = nav.searchQuery.trim().lowercase()
            baseList.filter { it.name.lowercase().contains(q) || it.mimeType.lowercase().contains(q) }
        }

        val mimeFiltered = queryFiltered.filter { item ->
            when (nav.mimeFilter) {
                MimeFilter.ALL -> true
                MimeFilter.FOLDERS -> item.isFolder
                MimeFilter.PDFS -> !item.isFolder && item.mimeType == "application/pdf"
                MimeFilter.IMAGES -> !item.isFolder && item.mimeType.startsWith("image/")
                MimeFilter.VIDEOS -> !item.isFolder && item.mimeType.startsWith("video/")
                MimeFilter.AUDIO -> !item.isFolder && item.mimeType.startsWith("audio/")
                MimeFilter.DOCS -> !item.isFolder && (
                    item.mimeType.startsWith("text/") ||
                        item.mimeType.contains("json") ||
                        item.mimeType.contains("xml") ||
                        item.mimeType.contains("document") ||
                        item.name.endsWith(".md", true)
                    )
                MimeFilter.STARRED -> item.isStarred
                MimeFilter.SHARED -> item.shareToken != null
                MimeFilter.OFFLINE -> !item.isFolder && (item.isOfflinePinned || item.localCachePath != null)
            }
        }

        val sorted = sortItems(mimeFiltered, config.sortOption)
        val suggested = activeItems
            .filter { !it.isFolder }
            .sortedByDescending { it.updatedAt }
            .take(8)

        DriveUiState(
            config = config,
            selectedTab = nav.tab,
            homeSubTab = nav.homeSubTab,
            filesSubTab = nav.filesSubTab,
            drawerDestination = nav.drawer,
            folderStack = safeFolderStack,
            searchQuery = nav.searchQuery,
            isSearchActive = nav.isSearchActive,
            selectedMimeFilter = nav.mimeFilter,
            selectedIds = transient.selectedIds,
            displayedItems = sorted,
            suggestedItems = suggested,
            allFolders = activeItems.filter { it.isFolder },
            syncOps = lists.syncOps,
            pendingSyncCount = lists.pendingSyncCount,
            localUsedBytes = lists.localUsedBytes,
            isConnecting = transient.isConnecting,
            isRefreshing = transient.isRefreshing,
            isExportingBundle = transient.isExportingBundle,
            errorBanner = transient.errorBanner,
            snackbarEvent = transient.snackbarEvent,
            previewFile = transient.previewFile,
            previewLocalFile = transient.previewLocalFile,
            previewStreamInfo = transient.previewStreamInfo,
            isLoadingPreview = transient.isLoadingPreview,
            isGuestPreview = transient.isGuestPreview,
            guestShare = transient.guestShare,
            networkStatus = networkStatus,
            tabletSelectedItem = transient.tabletSelectedItem?.let { sel ->
                (lists.allActive + lists.spam + lists.trashed).firstOrNull { it.id == sel.id }
            },
            versionHistoryItem = transient.versionHistoryItem,
            versionHistoryItems = transient.versionHistoryItems,
            isLoadingVersions = transient.isLoadingVersions,
            conflictItem = transient.conflictItem,
            sharedDrives = lists.sharedDrives,
            evictableCacheBytes = transient.evictableCacheBytes
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DriveUiState()
    )

    private fun sortItems(items: List<FileItemEntity>, sort: SortOption): List<FileItemEntity> {
        val comparator = when (sort) {
            SortOption.MODIFIED -> compareByDescending<FileItemEntity> { it.isFolder }.thenByDescending { it.updatedAt }
            SortOption.NAME -> compareByDescending<FileItemEntity> { it.isFolder }.thenBy { it.name.lowercase() }
            SortOption.SIZE -> compareByDescending<FileItemEntity> { it.isFolder }.thenByDescending { it.sizeBytes }
            SortOption.TYPE -> compareByDescending<FileItemEntity> { it.isFolder }.thenBy { it.mimeType }.thenBy { it.name.lowercase() }
        }
        return items.sortedWith(comparator)
    }

    fun selectTab(tab: DriveTab) {
        clearSelection()
        drawerDestFlow.value = null
        selectedTabFlow.value = tab
    }

    fun selectHomeSubTab(subTab: HomeSubTab) {
        clearSelection()
        homeSubTabFlow.value = subTab
    }

    fun selectFilesSubTab(subTab: FilesSubTab) {
        clearSelection()
        filesSubTabFlow.value = subTab
    }

    fun openDrawerDestination(dest: DrawerDestination) {
        clearSelection()
        drawerDestFlow.value = dest
    }

    fun clearDrawerDestination() {
        clearSelection()
        drawerDestFlow.value = null
    }

    fun openFolder(folder: FileItemEntity) {
        if (!folder.isFolder) return
        clearSelection()
        drawerDestFlow.value = null
        selectedTabFlow.value = DriveTab.FILES
        filesSubTabFlow.value = FilesSubTab.MY_DRIVE
        isSearchActiveFlow.value = false
        searchQueryFlow.value = ""
        mimeFilterFlow.value = MimeFilter.ALL
        val current = folderStackFlow.value
        if (current.lastOrNull()?.id != folder.id) {
            folderStackFlow.value = current + FolderCrumb(folder.id, folder.name)
        }
    }

    fun navigateToCrumb(index: Int) {
        clearSelection()
        val current = folderStackFlow.value
        if (index in current.indices) {
            folderStackFlow.value = current.take(index + 1)
        }
    }

    fun navigateUpFolder(): Boolean {
        val current = folderStackFlow.value
        return if (current.size > 1) {
            clearSelection()
            folderStackFlow.value = current.dropLast(1)
            true
        } else {
            false
        }
    }

    // Multi-select contextual actions
    fun toggleSelection(fileId: String) {
        transientFlow.update { state ->
            val next = if (fileId in state.selectedIds) state.selectedIds - fileId else state.selectedIds + fileId
            state.copy(selectedIds = next)
        }
    }

    fun selectAllDisplayed() {
        val ids = uiState.value.displayedItems.map { it.id }.toSet()
        transientFlow.update { it.copy(selectedIds = ids) }
    }

    fun clearSelection() {
        transientFlow.update { it.copy(selectedIds = emptySet()) }
    }

    fun batchStar(star: Boolean) {
        val ids = uiState.value.selectedIds.toList()
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, if (star) "star" else "unstar")
                .onSuccess { postMessage(if (star) "Added ${ids.size} to Starred" else "Removed ${ids.size} from Starred") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't update starred items") }
        }
    }

    fun batchMove(targetParentId: String?) {
        val ids = uiState.value.selectedIds.toList()
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, "move", targetParentId)
                .onSuccess { postMessage("Moved ${ids.size} items") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't move items") }
        }
    }

    fun batchTrash() {
        val ids = uiState.value.selectedIds.toList()
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, "trash")
                .onSuccess {
                    postUndoMessage("${ids.size} moved to trash") {
                        viewModelScope.launch { repository.batchAction(ids, "restore") }
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't move items to trash") }
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun setSearchActive(active: Boolean) {
        isSearchActiveFlow.value = active
        if (!active) {
            searchQueryFlow.value = ""
            mimeFilterFlow.value = MimeFilter.ALL
        }
    }

    fun selectMimeFilter(filter: MimeFilter) {
        mimeFilterFlow.value = filter
    }

    fun toggleViewLayout() {
        viewModelScope.launch {
            val next = if (uiState.value.config.viewLayout == ViewLayout.LIST) ViewLayout.GRID else ViewLayout.LIST
            repository.setViewLayout(next)
        }
    }

    fun setSortOption(option: SortOption) {
        viewModelScope.launch { repository.setSortOption(option) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setColorPreset(preset: ThemeColorPreset) {
        viewModelScope.launch { repository.setColorPreset(preset) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setHapticsEnabled(enabled) }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch { repository.setAppLanguage(language) }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoBackupEnabled(enabled)
            postMessage(if (enabled) "Automatic backup enabled" else "Automatic backup paused")
        }
    }

    fun setBackupFolder(uri: String, label: String) {
        viewModelScope.launch {
            repository.setBackupFolder(uri, label)
            postMessage("Backup folder set to $label")
        }
    }

    fun runAutoBackupNow() {
        viewModelScope.launch {
            repository.runAutoBackupNow()
                .onSuccess { count ->
                    postMessage(
                        if (count > 0) "Backed up $count new file${if (count == 1) "" else "s"}"
                        else "Folder backup is already up to date"
                    )
                }
                .onFailure { setErrorBanner(it.message ?: "Folder backup failed") }
        }
    }

    fun setAutoPurgeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoPurgeEnabled(enabled)
            postMessage(
                if (enabled) "30-day Trash & Spam auto-purge enabled"
                else "Auto-purge paused"
            )
        }
    }

    fun selectTabletDetailItem(item: FileItemEntity?) {
        transientFlow.update { it.copy(tabletSelectedItem = item) }
    }

    fun openVersionHistory(item: FileItemEntity) {
        viewModelScope.launch {
            transientFlow.update {
                it.copy(
                    versionHistoryItem = item,
                    versionHistoryItems = emptyList(),
                    isLoadingVersions = true
                )
            }
            repository.listFileVersions(item.id)
                .onSuccess { versions ->
                    transientFlow.update {
                        it.copy(versionHistoryItems = versions, isLoadingVersions = false)
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(isLoadingVersions = false, errorBanner = err.message ?: "Couldn't load versions")
                    }
                }
        }
    }

    fun restoreFileVersion(version: FileVersionSummary) {
        val target = transientFlow.value.versionHistoryItem ?: return
        viewModelScope.launch {
            repository.restoreFileVersion(target.id, version)
                .onSuccess { restored ->
                    transientFlow.update {
                        it.copy(
                            versionHistoryItem = null,
                            versionHistoryItems = emptyList(),
                            previewFile = if (it.previewFile?.id == restored.id) restored else it.previewFile,
                            snackbarEvent = SnackbarEvent(message = "Restored version ${version.version}")
                        )
                    }
                    if (activePreviewId == restored.id) {
                        openFilePreview(restored)
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't restore version") }
        }
    }

    fun closeVersionHistory() {
        transientFlow.update { it.copy(versionHistoryItem = null, versionHistoryItems = emptyList(), isLoadingVersions = false) }
    }

    fun openConflictResolver(item: FileItemEntity) {
        transientFlow.update { it.copy(conflictItem = item) }
    }

    fun closeConflictResolver() {
        transientFlow.update { it.copy(conflictItem = null) }
    }

    fun resolveConflict(choice: ConflictChoice) {
        val item = transientFlow.value.conflictItem ?: return
        viewModelScope.launch {
            val localText = withContext(Dispatchers.IO) {
                item.localCachePath?.let { File(it) }?.takeIf { it.exists() }?.readText().orEmpty()
            }
            repository.resolveConflict(item.id, choice, localText)
                .onSuccess {
                    transientFlow.update { state -> state.copy(conflictItem = null) }
                    val msg = when (choice) {
                        ConflictChoice.KEEP_MINE -> "Keeping your version and syncing"
                        ConflictChoice.KEEP_SERVER -> "Restored server version"
                        ConflictChoice.KEEP_BOTH -> "Saved local copy alongside server version"
                    }
                    postMessage(msg)
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't resolve conflict") }
        }
    }

    fun setSyncNetworkPolicy(policy: SyncNetworkPolicy) {
        viewModelScope.launch {
            repository.setSyncNetworkPolicy(policy)
            postMessage("Network set to ${policy.label}")
        }
    }

    fun setShareQuality(quality: ShareQuality) {
        viewModelScope.launch { repository.setShareQuality(quality) }
    }

    fun setDownloadQualityWifi(quality: DownloadQuality) {
        viewModelScope.launch {
            repository.setDownloadQualityWifi(quality)
            postMessage("Wi-Fi downloads set to ${quality.label}")
        }
    }

    fun setDownloadQualityMetered(quality: DownloadQuality) {
        viewModelScope.launch {
            repository.setDownloadQualityMetered(quality)
            postMessage("Mobile downloads set to ${quality.label}")
        }
    }

    fun setRespectSystemDataSaver(enabled: Boolean) {
        viewModelScope.launch {
            repository.setRespectSystemDataSaver(enabled)
            postMessage(
                if (enabled) "Android Data Saver will lower download size"
                else "Android Data Saver override disabled"
            )
        }
    }

    fun setReadOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            repository.setReadOnlyMode(enabled)
            postMessage(
                if (enabled) "Read-only mode enabled · Server writes blocked"
                else "Read-only mode disabled"
            )
        }
    }

    fun setNotificationCategories(sync: Boolean, sharing: Boolean, storage: Boolean) {
        viewModelScope.launch {
            repository.setNotificationCategories(sync, sharing, storage)
        }
    }

    fun releaseDeviceStorage() {
        viewModelScope.launch {
            repository.releaseLocalStorageCache()
                .onSuccess { freed ->
                    val msg = if (freed > 0L) {
                        val mb = freed / (1024.0 * 1024.0)
                        val formatted = if (mb >= 1.0) String.format("%.1f MB", mb) else "${(freed / 1024L).coerceAtLeast(1L)} KB"
                        "Released $formatted of local cache"
                    } else {
                        "Storage is already clean — no synced cache to free"
                    }
                    postMessage(msg)
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't release storage") }
        }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val targetParentId = if (selectedTabFlow.value == DriveTab.FILES && filesSubTabFlow.value == FilesSubTab.MY_DRIVE) {
            folderStackFlow.value.lastOrNull()?.id
        } else null
        viewModelScope.launch {
            var imported = 0
            var lastError: String? = null
            uris.forEach { uri ->
                repository.importFromUri(uri, targetParentId)
                    .onSuccess { imported++ }
                    .onFailure { lastError = it.message }
            }
            if (imported > 0) {
                val msg = if (imported == 1) "Uploaded 1 file" else "Uploaded $imported files"
                postMessage(msg)
            }
            val errText = lastError
            if (errText != null && imported == 0) {
                setErrorBanner("Upload failed · $errText")
            }
        }
    }

    fun createFolder(name: String) {
        val targetParentId = if (selectedTabFlow.value == DriveTab.FILES) {
            uiState.value.folderStack.lastOrNull()?.id
        } else null
        viewModelScope.launch {
            runCatching { repository.createFolder(name, targetParentId) }
                .onSuccess { created -> postMessage("Folder \"${created.name}\" created") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't create folder") }
        }
    }

    fun createTextNote(name: String, content: String) {
        val targetParentId = if (selectedTabFlow.value == DriveTab.FILES) {
            uiState.value.folderStack.lastOrNull()?.id
        } else null
        viewModelScope.launch {
            runCatching { repository.createTextNote(name, content, targetParentId) }
                .onSuccess { item -> postMessage("Saved ${item.name}") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't create note") }
        }
    }

    fun updateTextNote(fileId: String, content: String) {
        viewModelScope.launch {
            repository.updateTextContent(fileId, content)
                .onSuccess { postMessage("Changes saved") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't save changes") }
        }
    }

    fun makeCopy(fileId: String) {
        viewModelScope.launch {
            repository.makeCopy(fileId)
                .onSuccess { copy -> postMessage("Created \"${copy.name}\"") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't make a copy") }
        }
    }

    fun renameItem(fileId: String, newName: String) {
        viewModelScope.launch {
            repository.renameItem(fileId, newName)
                .onSuccess { clean -> postMessage("Renamed to \"$clean\"") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't rename item") }
        }
    }

    fun moveItem(fileId: String, targetParentId: String?) {
        viewModelScope.launch {
            repository.moveItem(fileId, targetParentId)
                .onSuccess { postMessage("Moved item") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't move item") }
        }
    }

    fun toggleStar(fileId: String) {
        viewModelScope.launch {
            runCatching { repository.toggleStar(fileId) }
                .onSuccess { starred ->
                    if (starred != null) {
                        postMessage(if (starred) "Added to Starred" else "Removed from Starred")
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't update star") }
        }
    }

    fun moveToTrash(fileId: String) {
        viewModelScope.launch {
            runCatching { repository.moveToTrash(fileId) }
                .onSuccess { moved ->
                    if (moved) {
                        postUndoMessage("File moved to trash") {
                            viewModelScope.launch {
                                runCatching {
                                    if (repository.restoreFromTrash(fileId)) {
                                        postMessage("1 item restored")
                                    }
                                }
                            }
                        }
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't move to trash") }
        }
    }

    fun restoreFromTrash(fileId: String) {
        viewModelScope.launch {
            runCatching { repository.restoreFromTrash(fileId) }
                .onSuccess { restored -> if (restored) postMessage("Restored from trash") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't restore item") }
        }
    }

    fun deleteForever(fileId: String) {
        viewModelScope.launch {
            runCatching { repository.deleteForever(fileId) }
                .onSuccess { postMessage("Deleted forever") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't delete item") }
        }
    }

    fun markAsSpam(fileId: String) {
        viewModelScope.launch {
            runCatching { repository.markAsSpam(fileId) }
                .onSuccess { moved ->
                    if (moved) {
                        postUndoMessage("Reported as spam") {
                            viewModelScope.launch {
                                runCatching {
                                    if (repository.removeFromSpam(fileId)) {
                                        postMessage("Moved out of Spam")
                                    }
                                }
                            }
                        }
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't mark as spam") }
        }
    }

    fun removeFromSpam(fileId: String) {
        viewModelScope.launch {
            runCatching { repository.removeFromSpam(fileId) }
                .onSuccess { restored -> if (restored) postMessage("Removed from Spam") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't remove from spam") }
        }
    }

    fun emptySpam() {
        viewModelScope.launch {
            runCatching { repository.emptySpam() }
                .onSuccess { postMessage("Spam emptied") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't empty spam") }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            runCatching { repository.emptyTrash() }
                .onSuccess { postMessage("Trash emptied") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't empty trash") }
        }
    }

    fun toggleOfflinePin(fileId: String) {
        viewModelScope.launch {
            repository.toggleOfflinePin(fileId)
                .onSuccess { pinned ->
                    postMessage(if (pinned) "File made available offline" else "Removed from offline")
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't update offline cache") }
        }
    }

    fun createShareLink(fileId: String, expiresInHours: Int?, password: String? = null) {
        viewModelScope.launch {
            repository.createPublicShareLink(fileId, expiresInHours, password)
                .onSuccess {
                    postMessage(
                        if (!password.isNullOrBlank()) "Password-protected link ready"
                        else "Link updated · Anyone with link can view"
                    )
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't create share link") }
        }
    }

    fun revokeShareLink(fileId: String) {
        viewModelScope.launch {
            repository.revokePublicShareLink(fileId)
                .onSuccess { postMessage("Access restricted") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't update sharing") }
        }
    }

    fun exportItem(item: FileItemEntity, destUri: Uri) {
        viewModelScope.launch {
            repository.exportItemToUri(item, destUri)
                .onSuccess { postMessage("Saved ${item.name}") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't export file") }
        }
    }

    fun connectManual(
        serverUrl: String,
        username: String,
        password: String,
        isRegister: Boolean,
        adminPasscode: String?
    ) {
        viewModelScope.launch {
            transientFlow.update { it.copy(isConnecting = true, errorBanner = null) }
            repository.connectWithCredentials(serverUrl, username, password, isRegister, adminPasscode)
                .onSuccess {
                    folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = null,
                            snackbarEvent = SnackbarEvent(message = "Signed in to server")
                        )
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = "Couldn't connect to server · ${err.message ?: "Check URL or credentials"}"
                        )
                    }
                }
        }
    }

    fun connectWithQr(rawQr: String, onSuccess: () -> Unit) {
        val trimmed = rawQr.trim()
        if (trimmed.contains("/s/") && (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true))) {
            onSuccess()
            openPublicShareLink(trimmed)
            return
        }
        viewModelScope.launch {
            transientFlow.update { it.copy(isConnecting = true, errorBanner = null) }
            repository.connectWithQrPayload(trimmed)
                .onSuccess {
                    folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = null,
                            snackbarEvent = SnackbarEvent(message = "Paired via QR code")
                        )
                    }
                    onSuccess()
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = "QR pairing failed · ${err.message ?: "Try again"}"
                        )
                    }
                }
        }
    }

    fun switchSavedAccount(account: SavedAccount) {
        viewModelScope.launch {
            transientFlow.update { it.copy(isConnecting = true, errorBanner = null) }
            repository.switchSavedAccount(account)
                .onSuccess {
                    folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
                    drawerDestFlow.value = null
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            snackbarEvent = SnackbarEvent(message = "Switched to ${account.displayName}")
                        )
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = err.message ?: "Unable to switch account"
                        )
                    }
                }
        }
    }

    fun removeSavedAccount(account: SavedAccount) {
        viewModelScope.launch {
            repository.removeSavedAccount(account)
            postMessage("Removed ${account.username}")
        }
    }

    fun updateDisplayName(newName: String) {
        viewModelScope.launch {
            repository.updateDisplayName(newName)
                .onSuccess { updated -> postMessage("Updated profile name to $updated") }
                .onFailure { err -> setErrorBanner(err.message ?: "Couldn't update display name") }
        }
    }

    fun switchToLocalVault() {
        viewModelScope.launch {
            folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
            repository.switchToLocalVault()
            postMessage("Switched to Local Vault")
        }
    }

    fun disconnectServer() {
        viewModelScope.launch {
            folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
            repository.disconnectServer()
            postMessage("Signed out of server")
        }
    }

    // Guest Public Share methods
    fun openPublicShareLink(rawInput: String) {
        val parsed = runCatching {
            DriveRepository.parsePublicShareInput(rawInput, uiState.value.config.serverUrl)
        }
        parsed.onFailure { err ->
            transientFlow.update {
                it.copy(
                    guestShare = it.guestShare.copy(
                        inputUrl = rawInput,
                        isLoading = false,
                        error = err.message ?: "Invalid share link"
                    )
                )
            }
            return
        }
        val (baseUrl, token) = parsed.getOrThrow()
        drawerDestFlow.value = DrawerDestination.GUEST_SHARE
        loadPublicShare(rawInput = rawInput, baseUrl = baseUrl, token = token, folderId = null, sharePassword = "")
    }

    fun unlockPublicShareWithPassword(password: String) {
        val current = transientFlow.value.guestShare
        if (current.baseUrl.isBlank() || current.token.isBlank()) return
        loadPublicShare(
            rawInput = current.inputUrl,
            baseUrl = current.baseUrl,
            token = current.token,
            folderId = null,
            sharePassword = password
        )
    }

    fun browsePublicShareFolder(folderId: String?) {
        val current = transientFlow.value.guestShare
        if (current.baseUrl.isBlank() || current.token.isBlank()) return
        loadPublicShare(
            rawInput = current.inputUrl,
            baseUrl = current.baseUrl,
            token = current.token,
            folderId = folderId,
            sharePassword = current.sharePassword
        )
    }

    private fun loadPublicShare(
        rawInput: String,
        baseUrl: String,
        token: String,
        folderId: String?,
        sharePassword: String
    ) {
        viewModelScope.launch {
            transientFlow.update {
                it.copy(
                    guestShare = it.guestShare.copy(
                        inputUrl = rawInput,
                        baseUrl = baseUrl,
                        token = token,
                        sharePassword = sharePassword,
                        isLoading = true,
                        error = null,
                        passwordRequired = false
                    )
                )
            }
            repository.fetchPublicShare(baseUrl, token, folderId, sharePassword)
                .onSuccess { info ->
                    transientFlow.update {
                        it.copy(
                            guestShare = it.guestShare.copy(
                                isLoading = false,
                                error = null,
                                passwordRequired = false,
                                info = info
                            )
                        )
                    }
                }
                .onFailure { err ->
                    val code = (err as? HttpException)?.code()
                    val isLocked = code == 401 || code == 403
                    transientFlow.update {
                        it.copy(
                            guestShare = it.guestShare.copy(
                                isLoading = false,
                                passwordRequired = isLocked,
                                error = when {
                                    code == 403 -> "Incorrect password. Please try again."
                                    code == 401 -> "This shared link is protected by a password."
                                    else -> err.message ?: "Share link expired or unreachable"
                                }
                            )
                        )
                    }
                }
        }
    }

    fun openPublicShareItemPreview(item: PublicShareItemDto) {
        if (item.isFolder) {
            browsePublicShareFolder(item.id)
            return
        }
        val current = transientFlow.value.guestShare
        if (current.baseUrl.isBlank() || current.token.isBlank()) return
        previewJob?.cancel()
        activePreviewId = item.id
        val virtualEntity = FileItemEntity(
            id = item.id,
            parentId = item.parentId,
            name = item.name,
            isFolder = false,
            mimeType = item.mimeType,
            sizeBytes = item.sizeBytes,
            updatedAt = item.updatedAt,
            createdAt = item.updatedAt
        )
        previewJob = viewModelScope.launch {
            transientFlow.update {
                it.copy(
                    previewFile = virtualEntity,
                    previewLocalFile = null,
                    previewStreamInfo = null,
                    isLoadingPreview = true,
                    isGuestPreview = true
                )
            }
            val isMedia = item.mimeType.startsWith("video/") || item.mimeType.startsWith("audio/")
            if (isMedia) {
                val streamUrl = "${current.baseUrl.trimEnd('/')}/api/public/${current.token}/download?fileId=${item.id}"
                if (activePreviewId != item.id) return@launch
                transientFlow.update {
                    it.copy(
                        previewStreamInfo = streamUrl to "",
                        isLoadingPreview = false
                    )
                }
            } else {
                repository.downloadPublicShareToTempFile(
                    current.baseUrl,
                    current.token,
                    item,
                    sharePassword = current.sharePassword
                )
                    .onSuccess { file ->
                        if (activePreviewId != item.id) return@onSuccess
                        transientFlow.update {
                            it.copy(
                                previewLocalFile = file,
                                isLoadingPreview = false
                            )
                        }
                    }
                    .onFailure { err ->
                        if (activePreviewId != item.id) return@onFailure
                        transientFlow.update {
                            it.copy(
                                isLoadingPreview = false,
                                errorBanner = "Couldn't open shared file · ${err.message ?: "Check link"}"
                            )
                        }
                    }
            }
        }
    }

    fun savePublicShareItemToVault(item: PublicShareItemDto) {
        val current = transientFlow.value.guestShare
        if (current.baseUrl.isBlank() || current.token.isBlank() || item.isFolder) return
        viewModelScope.launch {
            repository.savePublicShareItemToVault(current.baseUrl, current.token, item)
                .onSuccess { saved -> postMessage("Saved \"${saved.name}\" to My Drive") }
                .onFailure { err -> setErrorBanner(err.message ?: "Couldn't save shared file") }
        }
    }

    fun clearGuestShare() {
        transientFlow.update { it.copy(guestShare = GuestShareState()) }
        if (drawerDestFlow.value == DrawerDestination.GUEST_SHARE) {
            drawerDestFlow.value = DrawerDestination.SETTINGS
        }
    }

    fun pullToRefresh() {
        viewModelScope.launch {
            transientFlow.update { it.copy(isRefreshing = true, errorBanner = null) }
            val cfg = uiState.value.config
            if (cfg.activeMode == StorageMode.SELF_HOSTED && cfg.serverUrl.isNotBlank()) {
                val healthResult = withContext(Dispatchers.IO) {
                    runCatching {
                        DriveApiClientFactory.create(cfg.serverUrl, cfg.authToken, getApplication()).health()
                    }
                }
                healthResult.onSuccess {
                    repository.triggerSyncNow()
                }.onFailure { err ->
                    setErrorBanner("Server unreachable · ${err.message ?: "Working from offline cache"}")
                }
            }
            delay(450)
            transientFlow.update { it.copy(isRefreshing = false) }
        }
    }

    fun triggerSyncNow() {
        repository.triggerSyncNow()
        postMessage("Syncing with server...")
    }

    fun retryFailedSyncOps() {
        viewModelScope.launch {
            repository.retryFailedSyncOps()
            postMessage("Retrying queued operations")
        }
    }

    fun exportServerBundle(destUri: Uri) {
        viewModelScope.launch {
            transientFlow.update { it.copy(isExportingBundle = true) }
            repository.exportServerBundleToUri(destUri)
                .onSuccess {
                    transientFlow.update {
                        it.copy(
                            isExportingBundle = false,
                            snackbarEvent = SnackbarEvent(message = "Saved pocketdrive-server.zip")
                        )
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isExportingBundle = false,
                            errorBanner = "Export failed · ${err.message ?: "Try again"}"
                        )
                    }
                }
        }
    }

    fun saveServerBundleToDownloads() {
        viewModelScope.launch {
            transientFlow.update { it.copy(isExportingBundle = true) }
            repository.saveServerBundleToDownloads()
                .onSuccess { msg ->
                    transientFlow.update {
                        it.copy(
                            isExportingBundle = false,
                            snackbarEvent = SnackbarEvent(message = msg)
                        )
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isExportingBundle = false,
                            errorBanner = "Download failed · ${err.message ?: "Try Save As"}"
                        )
                    }
                }
        }
    }

    fun openFilePreview(item: FileItemEntity) {
        if (item.isShortcut) {
            viewModelScope.launch {
                val target = repository.resolveShortcutTarget(item)
                if (target == null) {
                    setErrorBanner("Shortcut target is missing or circular.")
                } else {
                    openFilePreview(target)
                }
            }
            return
        }
        if (item.isFolder) {
            openFolder(item)
            return
        }
        previewJob?.cancel()
        activePreviewId = item.id
        previewJob = viewModelScope.launch {
            transientFlow.update {
                it.copy(
                    previewFile = item,
                    previewLocalFile = item.localCachePath?.let { p -> File(p) }?.takeIf { f -> f.exists() },
                    previewStreamInfo = null,
                    isLoadingPreview = true,
                    isGuestPreview = false
                )
            }
            val isMedia = item.mimeType.startsWith("video/") || item.mimeType.startsWith("audio/")
            val localExisting = item.localCachePath?.let { File(it) }?.takeIf { it.exists() }
            if (localExisting != null) {
                if (activePreviewId != item.id) return@launch
                transientFlow.update {
                    it.copy(previewLocalFile = localExisting, isLoadingPreview = false)
                }
            } else if (isMedia && uiState.value.config.activeMode == StorageMode.SELF_HOSTED) {
                val stream = repository.buildRemoteStreamUrl(item.id)
                if (activePreviewId != item.id) return@launch
                transientFlow.update {
                    it.copy(previewStreamInfo = stream, isLoadingPreview = false)
                }
            } else {
                repository.ensureCachedFile(item)
                    .onSuccess { file ->
                        if (activePreviewId != item.id) return@onSuccess
                        transientFlow.update {
                            it.copy(previewLocalFile = file, isLoadingPreview = false)
                        }
                    }
                    .onFailure { err ->
                        if (activePreviewId != item.id) return@onFailure
                        transientFlow.update {
                            it.copy(
                                isLoadingPreview = false,
                                errorBanner = "Couldn't open ${item.name} · ${err.message ?: "Check connection"}"
                            )
                        }
                    }
            }
        }
    }

    fun closeFilePreview() {
        previewJob?.cancel()
        previewJob = null
        activePreviewId = null
        transientFlow.update {
            it.copy(
                previewFile = null,
                previewLocalFile = null,
                previewStreamInfo = null,
                isLoadingPreview = false,
                isGuestPreview = false
            )
        }
    }

    fun postMessage(message: String) {
        transientFlow.update { it.copy(snackbarEvent = SnackbarEvent(message = message)) }
    }

    private fun postUndoMessage(message: String, onUndo: () -> Unit) {
        transientFlow.update {
            it.copy(
                snackbarEvent = SnackbarEvent(
                    message = message,
                    actionLabel = "Undo",
                    onAction = onUndo
                )
            )
        }
    }

    fun clearMessage() {
        transientFlow.update { it.copy(snackbarEvent = null) }
    }

    fun setErrorBanner(message: String?) {
        transientFlow.update { it.copy(errorBanner = message) }
    }

    // ---- Blueprint actions ----

    fun refreshEvictableCacheBytes() {
        viewModelScope.launch {
            val bytes = repository.getEvictableCacheBytes()
            transientFlow.update { it.copy(evictableCacheBytes = bytes) }
        }
    }

    fun setLruCacheLimitBytes(bytes: Long) {
        viewModelScope.launch {
            repository.setLruCacheLimitBytes(bytes)
            refreshEvictableCacheBytes()
            postMessage(if (bytes == 0L) "Cache cap set to Unlimited" else "Updated offline cache cap")
        }
    }

    fun trimLruCacheNow() {
        viewModelScope.launch {
            val (count, freed) = repository.trimLruCacheNow()
            refreshEvictableCacheBytes()
            val mb = freed / (1024L * 1024L)
            postMessage(
                if (count == 0 && freed == 0L) "No evictable cached files to trim"
                else "Trimmed $count cached file(s) · freed ${if (mb > 0) "$mb MB" else "${freed / 1024L} KB"}"
            )
        }
    }

    fun setFilesOriginUrl(rawUrl: String) {
        viewModelScope.launch {
            repository.setFilesOriginUrl(rawUrl)
                .onSuccess { clean ->
                    postMessage(if (clean.isBlank()) "Cleared separate files origin" else "Files origin saved")
                }
                .onFailure { setErrorBanner(it.message ?: "Invalid files origin URL") }
        }
    }

    fun setSignedUrlsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setSignedUrlsEnabled(enabled) }
    }

    fun setMimeSniffingStrict(enabled: Boolean) {
        viewModelScope.launch { repository.setMimeSniffingStrict(enabled) }
    }

    fun createSharedDrive(name: String) {
        viewModelScope.launch {
            repository.createSharedDrive(name)
                .onSuccess { postMessage("Created Shared Drive \"${it.name}\"") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't create Shared Drive") }
        }
    }

    fun deleteSharedDrive(driveId: String) {
        viewModelScope.launch {
            repository.deleteSharedDrive(driveId)
                .onSuccess { postMessage("Removed Shared Drive") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't delete Shared Drive") }
        }
    }

    fun createShortcut(targetId: String, parentId: String?, name: String) {
        viewModelScope.launch {
            repository.createShortcut(targetId = targetId, parentId = parentId, customName = name)
                .onSuccess { postMessage("Shortcut \"${it.name}\" created") }
                .onFailure { setErrorBanner(it.message ?: "Couldn't create shortcut") }
        }
    }

    fun importIncomingShare(
        uris: List<Uri>,
        sharedText: String?,
        title: String,
        parentId: String?,
        driveId: String?
    ) {
        viewModelScope.launch {
            var count = 0
            if (uris.isNotEmpty()) {
                uris.forEach { uri ->
                    repository.importFromUri(uri, parentId)
                        .onSuccess { item ->
                            if (driveId != null) {
                                repository.recordActivity(item.id, "created", "Saved from Share menu")
                            }
                            count++
                        }
                }
                if (count > 0) postMessage("Saved $count shared file(s) to Drive")
            } else if (!sharedText.isNullOrBlank()) {
                repository.importSharedText(title, sharedText, parentId, driveId)
                    .onSuccess { postMessage("Saved \"${it.name}\"") }
                    .onFailure { setErrorBanner(it.message ?: "Couldn't save shared note") }
            }
        }
    }

    fun importScannedPdf(pdfFile: File, suggestedName: String) {
        val targetParentId = if (selectedTabFlow.value == DriveTab.FILES) {
            folderStackFlow.value.lastOrNull()?.id
        } else null
        viewModelScope.launch {
            val uri = Uri.fromFile(pdfFile)
            repository.importFromUri(uri, targetParentId, overrideName = suggestedName)
                .onSuccess {
                    runCatching { pdfFile.delete() }
                    postMessage("Saved scanned PDF \"${it.name}\"")
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't save scanned PDF") }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private data class ListsBundle(
        val allActive: List<FileItemEntity>,
        val spam: List<FileItemEntity>,
        val trashed: List<FileItemEntity>,
        val allFolders: List<FileItemEntity>,
        val syncOps: List<SyncOpEntity>,
        val pendingSyncCount: Int,
        val localUsedBytes: Long,
        val sharedDrives: List<SharedDriveEntity>
    )
}
