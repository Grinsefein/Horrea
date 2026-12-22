package com.lateinlabs.pocketdrive.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import com.lateinlabs.pocketdrive.data.local.CachedFileEntity
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.DriveRole
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.OfflineCacheStatus
import com.lateinlabs.pocketdrive.data.local.OfflineCacheSummary
import com.lateinlabs.pocketdrive.data.local.SavedAccount
import com.lateinlabs.pocketdrive.data.local.ServerConfig
import com.lateinlabs.pocketdrive.data.local.ShareQuality
import com.lateinlabs.pocketdrive.data.local.SharedDriveEntity
import com.lateinlabs.pocketdrive.data.local.SortOption
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.local.SyncOpEntity
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.data.grpc.GrpcConnectionStatus
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncClient
import com.lateinlabs.pocketdrive.data.network.NetworkStatusSnapshot
import com.lateinlabs.pocketdrive.data.remote.BackendConfig
import com.lateinlabs.pocketdrive.data.remote.DriveApiClientFactory
import com.lateinlabs.pocketdrive.data.remote.PendingBrowserAuth
import com.lateinlabs.pocketdrive.data.remote.PublicShareInfoResponse
import com.lateinlabs.pocketdrive.data.remote.PublicShareItemDto
import com.lateinlabs.pocketdrive.data.repository.ConflictChoice
import com.lateinlabs.pocketdrive.data.repository.DriveRepository
import com.lateinlabs.pocketdrive.data.repository.FileVersionSummary
import com.lateinlabs.pocketdrive.data.sync.DriveSyncScheduler
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import retrofit2.HttpException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File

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
    private val grpcClient = GrpcSyncClient()
    private var previewJob: Job? = null
    private var activePreviewId: String? = null
    private var pendingBrowserAuth: PendingBrowserAuth? = null

    init {
        viewModelScope.launch {
            grpcClient.statusFlow.collect { status ->
                transientFlow.update { it.copy(grpcStatus = status) }
            }
        }
        viewModelScope.launch {
            repository.configFlow
                .map { Triple(it.activeMode, it.serverUrl to it.authToken, it.grpcSyncEnabled to it.grpcPort) }
                .distinctUntilChanged()
                .collect { (mode, endpointAuth, grpcCfg) ->
                    val (url, token) = endpointAuth
                    val (enabled, port) = grpcCfg
                    if (mode == StorageMode.SELF_HOSTED && enabled && url.isNotBlank() && token.isNotBlank()) {
                        grpcClient.startBidirectionalStream(
                            serverUrl = url,
                            authToken = token,
                            grpcPort = port,
                            onRemoteDelta = { frame ->
                                if (frame.serverCursor > 0L) {
                                    viewModelScope.launch {
                                        runCatching { repository.prefs.setChangeFeedCursor(frame.serverCursor) }
                                    }
                                }
                                repository.triggerSyncNow()
                            }
                        )
                    } else {
                        grpcClient.stop()
                    }
                }
        }
        viewModelScope.launch {
            runCatching {
                DriveSyncScheduler.schedulePeriodicTrashPurge(
                    getApplication(),
                    repository.prefs.getConfig().autoPurgeEnabled
                )
            }
            runCatching { repository.autoPurgeExpiredTrashAndSpam() }
            runCatching { repository.scheduleOrRefreshOfflineCache(periodic = true) }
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
        repository.sharedDrivesFlow,
        repository.offlineCacheEntriesFlow
    ) { values ->
        ListsBundle(
            allActive = @Suppress("UNCHECKED_CAST") (values[0] as List<FileItemEntity>),
            spam = @Suppress("UNCHECKED_CAST") (values[1] as List<FileItemEntity>),
            trashed = @Suppress("UNCHECKED_CAST") (values[2] as List<FileItemEntity>),
            allFolders = @Suppress("UNCHECKED_CAST") (values[3] as List<FileItemEntity>),
            syncOps = @Suppress("UNCHECKED_CAST") (values[4] as List<SyncOpEntity>),
            pendingSyncCount = values[5] as Int,
            localUsedBytes = values[6] as Long,
            sharedDrives = @Suppress("UNCHECKED_CAST") (values[7] as List<SharedDriveEntity>),
            offlineCacheEntries = @Suppress("UNCHECKED_CAST") (values[8] as List<CachedFileEntity>)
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
            isSelectionModeExplicit = transient.isSelectionModeExplicit,
            isBatchDownloading = transient.isBatchDownloading,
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
            evictableCacheBytes = transient.evictableCacheBytes,
            offlineCacheMap = lists.offlineCacheEntries.associateBy { it.fileId },
            offlineCacheSummary = OfflineCacheSummary.fromEntries(lists.offlineCacheEntries),
            activeDownloadProgress = transient.activeDownloadProgress,
            activeUploadProgress = transient.activeUploadProgress,
            grpcStatus = transient.grpcStatus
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
    fun enterSelectionMode() {
        transientFlow.update { it.copy(isSelectionModeExplicit = true) }
    }

    fun toggleSelection(fileId: String) {
        transientFlow.update { state ->
            val next = if (fileId in state.selectedIds) state.selectedIds - fileId else state.selectedIds + fileId
            state.copy(
                selectedIds = next,
                isSelectionModeExplicit = next.isNotEmpty()
            )
        }
    }

    fun selectAllDisplayed() {
        val ids = uiState.value.displayedItems.map { it.id }.toSet()
        transientFlow.update {
            it.copy(
                selectedIds = ids,
                isSelectionModeExplicit = ids.isNotEmpty() || it.isSelectionModeExplicit
            )
        }
    }

    fun toggleSelectAllDisplayed() {
        val displayedIds = uiState.value.displayedItems.map { it.id }.toSet()
        if (displayedIds.isEmpty()) return
        transientFlow.update { state ->
            if (state.selectedIds.containsAll(displayedIds) && displayedIds.isNotEmpty()) {
                state.copy(selectedIds = emptySet(), isSelectionModeExplicit = false)
            } else {
                state.copy(selectedIds = displayedIds, isSelectionModeExplicit = true)
            }
        }
    }

    fun clearSelection() {
        transientFlow.update { it.copy(selectedIds = emptySet(), isSelectionModeExplicit = false) }
    }

    fun batchStar(star: Boolean) {
        val ids = uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, if (star) "star" else "unstar")
                .onSuccess {
                    val label = if (ids.size == 1) "1 item" else "${ids.size} items"
                    postMessage(if (star) "Added $label to Starred" else "Removed $label from Starred")
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't update starred items") }
        }
    }

    fun batchMove(targetParentId: String?) {
        val ids = uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, "move", targetParentId)
                .onSuccess {
                    val label = if (ids.size == 1) "1 item" else "${ids.size} items"
                    postMessage("Moved $label")
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't move items") }
        }
    }

    fun batchTrash() {
        val ids = uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, "trash")
                .onSuccess {
                    val label = if (ids.size == 1) "1 item" else "${ids.size} items"
                    postUndoMessage("$label moved to trash") {
                        viewModelScope.launch { repository.batchAction(ids, "restore") }
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't move items to trash") }
        }
    }

    fun batchRestore(isSpamView: Boolean = false) {
        val ids = uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            if (isSpamView) {
                repository.batchAction(ids, "unspam")
                    .onSuccess {
                        val label = if (ids.size == 1) "1 item" else "${ids.size} items"
                        postMessage("Removed $label from Spam")
                    }
                    .onFailure { setErrorBanner(it.message ?: "Couldn't restore items") }
            } else {
                repository.batchRestoreFromTrashDetailed(ids)
                    .onSuccess { result ->
                        val label = if (result.restoredCount == 1) "1 item" else "${result.restoredCount} items"
                        val suffix = if (result.restoredToRootCount > 0) {
                            " (${result.restoredToRootCount} moved to My Drive)"
                        } else {
                            ""
                        }
                        postMessage("Restored $label$suffix")
                    }
                    .onFailure { setErrorBanner(it.message ?: "Couldn't restore items") }
            }
        }
    }

    fun batchDeleteForever() {
        val ids = uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            repository.batchAction(ids, "delete")
                .onSuccess {
                    val label = if (ids.size == 1) "1 item" else "${ids.size} items"
                    postMessage("Deleted $label forever")
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't delete items") }
        }
    }

    fun dismissTransferProgress(kind: TransferKind) {
        transientFlow.update {
            if (kind == TransferKind.DOWNLOAD) it.copy(activeDownloadProgress = null)
            else it.copy(activeUploadProgress = null)
        }
    }

    private fun scheduleTransferAutoDismiss(kind: TransferKind) {
        viewModelScope.launch {
            delay(2400L)
            transientFlow.update { state ->
                val target = if (kind == TransferKind.DOWNLOAD) state.activeDownloadProgress else state.activeUploadProgress
                if (target != null && target.phase != TransferPhase.ACTIVE) {
                    if (kind == TransferKind.DOWNLOAD) state.copy(activeDownloadProgress = null)
                    else state.copy(activeUploadProgress = null)
                } else {
                    state
                }
            }
        }
    }

    fun batchDownload() {
        val selectedIds = uiState.value.selectedIds
        if (selectedIds.isEmpty()) return
        val items = uiState.value.displayedItems.filter { it.id in selectedIds }
        if (items.isEmpty()) return
        if (items.all { it.isFolder }) {
            postMessage("Folders can't be downloaded directly — select files")
            return
        }
        val downloadableItems = items.filter { !it.isFolder }
        val totalBytes = downloadableItems.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        clearSelection()
        viewModelScope.launch {
            val itemProgress = mutableMapOf<String, Float>()
            transientFlow.update {
                it.copy(
                    isBatchDownloading = true,
                    activeDownloadProgress = BatchTransferProgress(
                        kind = TransferKind.DOWNLOAD,
                        phase = TransferPhase.ACTIVE,
                        completedCount = 0,
                        totalCount = downloadableItems.size,
                        currentFileName = downloadableItems.firstOrNull()?.name,
                        bytesTransferred = 0L,
                        totalBytes = totalBytes
                    )
                )
            }
            repository.batchDownloadToDownloads(items) { update ->
                update.activeFileId?.let { id ->
                    itemProgress[id] = update.activeFileFraction
                }
                transientFlow.update { state ->
                    state.copy(
                        activeDownloadProgress = BatchTransferProgress(
                            kind = TransferKind.DOWNLOAD,
                            phase = TransferPhase.ACTIVE,
                            completedCount = update.completedCount,
                            totalCount = update.totalCount,
                            failedCount = update.failedCount,
                            skippedCount = update.skippedFolderCount,
                            currentFileName = update.currentFileName,
                            bytesTransferred = update.bytesTransferred,
                            totalBytes = update.totalBytes,
                            itemProgress = itemProgress.toMap()
                        )
                    )
                }
            }
                .onSuccess { result ->
                    val phase = if (result.failedCount > 0 && result.savedCount == 0) {
                        TransferPhase.FAILED
                    } else {
                        TransferPhase.COMPLETED
                    }
                    transientFlow.update { state ->
                        state.copy(
                            isBatchDownloading = false,
                            activeDownloadProgress = state.activeDownloadProgress?.copy(
                                phase = phase,
                                completedCount = result.savedCount,
                                failedCount = result.failedCount,
                                skippedCount = result.skippedFolderCount,
                                errorMessage = result.lastError
                            )
                        )
                    }
                    scheduleTransferAutoDismiss(TransferKind.DOWNLOAD)
                    when {
                        result.savedCount > 0 && result.failedCount == 0 && result.skippedFolderCount == 0 -> {
                            val label = if (result.savedCount == 1) "1 file" else "${result.savedCount} files"
                            postMessage("Downloaded $label to Downloads")
                        }
                        result.savedCount > 0 -> {
                            val parts = buildList {
                                add("Downloaded ${result.savedCount} file${if (result.savedCount == 1) "" else "s"}")
                                if (result.skippedFolderCount > 0) {
                                    add("${result.skippedFolderCount} folder${if (result.skippedFolderCount == 1) "" else "s"} skipped")
                                }
                                if (result.failedCount > 0) {
                                    add("${result.failedCount} failed")
                                }
                            }
                            postMessage(parts.joinToString(" · "))
                        }
                        result.failedCount > 0 -> {
                            setErrorBanner(result.lastError ?: "Couldn't download selected files")
                        }
                        else -> {
                            postMessage("Folders can't be downloaded directly — select files")
                        }
                    }
                }
                .onFailure { err ->
                    transientFlow.update { state ->
                        state.copy(
                            isBatchDownloading = false,
                            activeDownloadProgress = state.activeDownloadProgress?.copy(
                                phase = TransferPhase.FAILED,
                                errorMessage = err.message ?: "Couldn't download selected files"
                            )
                        )
                    }
                    scheduleTransferAutoDismiss(TransferKind.DOWNLOAD)
                    setErrorBanner(err.message ?: "Couldn't download selected files")
                }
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
            val days = uiState.value.config.trashRetentionDays
            postMessage(
                if (enabled) "$days-day Trash & Spam auto-purge enabled"
                else "Auto-purge paused"
            )
        }
    }

    fun setTrashRetentionDays(days: Int) {
        val safeDays = days.coerceIn(1, 365)
        viewModelScope.launch {
            repository.setTrashRetentionDays(safeDays)
            postMessage("Trash auto-delete set to $safeDays days")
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
            var failed = 0
            var lastError: String? = null
            var completedBytes = 0L
            transientFlow.update {
                it.copy(
                    activeUploadProgress = BatchTransferProgress(
                        kind = TransferKind.UPLOAD,
                        phase = TransferPhase.ACTIVE,
                        completedCount = 0,
                        totalCount = uris.size,
                        currentFileName = uris.firstOrNull()?.lastPathSegment
                    )
                )
            }
            uris.forEach { uri ->
                var lastBytesForUri = 0L
                var lastTotalForUri = 0L
                repository.importFromUri(uri, targetParentId) { read, total, name ->
                    lastBytesForUri = read
                    lastTotalForUri = total
                    transientFlow.update { state ->
                        state.copy(
                            activeUploadProgress = BatchTransferProgress(
                                kind = TransferKind.UPLOAD,
                                phase = TransferPhase.ACTIVE,
                                completedCount = imported,
                                totalCount = uris.size,
                                failedCount = failed,
                                currentFileName = name,
                                bytesTransferred = completedBytes + read,
                                totalBytes = (completedBytes + total).coerceAtLeast(completedBytes + read)
                            )
                        )
                    }
                }
                    .onSuccess {
                        imported++
                        completedBytes += if (lastBytesForUri > 0L) lastBytesForUri else it.sizeBytes
                    }
                    .onFailure {
                        failed++
                        completedBytes += lastTotalForUri.coerceAtLeast(0L)
                        lastError = it.message
                    }
                transientFlow.update { state ->
                    state.copy(
                        activeUploadProgress = state.activeUploadProgress?.copy(
                            completedCount = imported,
                            failedCount = failed,
                            bytesTransferred = completedBytes
                        )
                    )
                }
            }
            transientFlow.update { state ->
                state.copy(
                    activeUploadProgress = state.activeUploadProgress?.copy(
                        phase = if (failed > 0 && imported == 0) TransferPhase.FAILED else TransferPhase.COMPLETED,
                        completedCount = imported,
                        failedCount = failed,
                        errorMessage = lastError
                    )
                )
            }
            scheduleTransferAutoDismiss(TransferKind.UPLOAD)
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
            runCatching { repository.restoreFromTrashDetailed(fileId) }
                .onSuccess { result ->
                    if (result.restored) {
                        val message = if (result.restoredToRootFallback) {
                            "Restored to My Drive (original folder unavailable)"
                        } else {
                            "Restored from trash"
                        }
                        postMessage(message)
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't restore item") }
        }
    }

    fun restoreAllFromTrash() {
        viewModelScope.launch {
            runCatching { repository.restoreAllFromTrash() }
                .onSuccess { count ->
                    if (count > 0) {
                        postMessage(if (count == 1) "Restored 1 item" else "Restored $count items")
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't restore trash") }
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
                    if (pinned) {
                        val entry = repository.getOfflineCacheEntry(fileId)
                        postMessage(
                            if (entry?.status == OfflineCacheStatus.QUEUED.name) {
                                "Queued for offline download when connected"
                            } else {
                                "File made available offline"
                            }
                        )
                    } else {
                        postMessage("Removed from offline")
                    }
                }
                .onFailure { setErrorBanner(it.message ?: "Couldn't update offline cache") }
        }
    }

    fun refreshOfflineCache() {
        viewModelScope.launch {
            repository.scheduleOrRefreshOfflineCache(periodic = false)
            postMessage("Refreshing offline cache in background…")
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

    fun signIn(username: String, password: String) {
        viewModelScope.launch {
            transientFlow.update { it.copy(isConnecting = true, errorBanner = null) }
            repository.connectWithCredentials(
                rawUrl = BackendConfig.baseUrl,
                username = username,
                password = password
            )
                .onSuccess {
                    folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = null,
                            snackbarEvent = SnackbarEvent(message = "Signed in to PocketDrive")
                        )
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = "Couldn't sign in · ${err.message ?: "Check your email and password"}"
                        )
                    }
                }
        }
    }

    fun startBrowserAuth(): String {
        val session = repository.createBrowserAuthSession(BackendConfig.baseUrl)
        pendingBrowserAuth = session
        return session.authUrl
    }

    fun signInWithCode(code: String) {
        viewModelScope.launch {
            transientFlow.update { it.copy(isConnecting = true, errorBanner = null) }
            repository.signInWithCode(code, BackendConfig.baseUrl)
                .onSuccess {
                    folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = null,
                            snackbarEvent = SnackbarEvent(message = "Signed in to PocketDrive")
                        )
                    }
                }
                .onFailure { err ->
                    transientFlow.update {
                        it.copy(
                            isConnecting = false,
                            errorBanner = "Couldn't verify code · ${err.message ?: "Request a new code on PocketDrive Web"}"
                        )
                    }
                }
        }
    }

    fun handleAuthDeepLink(uri: Uri) {
        val code = uri.getQueryParameter("code").orEmpty()
        val state = uri.getQueryParameter("state").orEmpty()
        val pairCode = uri.getQueryParameter("pairCode").orEmpty()
        if (code.isNotBlank() && state.isNotBlank()) {
            val expected = pendingBrowserAuth
            pendingBrowserAuth = null
            viewModelScope.launch {
                transientFlow.update { it.copy(isConnecting = true, errorBanner = null) }
                repository.completeBrowserAuth(code, state, expected, BackendConfig.baseUrl)
                    .onSuccess {
                        folderStackFlow.value = listOf(FolderCrumb(null, "My Drive"))
                        drawerDestFlow.value = null
                        transientFlow.update {
                            it.copy(
                                isConnecting = false,
                                errorBanner = null,
                                snackbarEvent = SnackbarEvent(message = "Signed in via browser")
                            )
                        }
                    }
                    .onFailure { err ->
                        transientFlow.update {
                            it.copy(
                                isConnecting = false,
                                errorBanner = "Browser sign-in failed · ${err.message ?: "Please try again"}"
                            )
                        }
                    }
            }
        } else if (pairCode.isNotBlank()) {
            signInWithCode(pairCode)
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
            postMessage("Signed out of PocketDrive")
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
        val cfg = uiState.value.config
        if (cfg.activeMode == StorageMode.SELF_HOSTED && cfg.grpcSyncEnabled && cfg.serverUrl.isNotBlank()) {
            viewModelScope.launch {
                grpcClient.syncBatchViaBridge(
                    serverUrl = cfg.serverUrl,
                    authToken = cfg.authToken,
                    sinceCursor = cfg.changeFeedCursor,
                    grpcPort = cfg.grpcPort
                )
            }
        }
        postMessage("Syncing with server...")
    }

    fun pingGrpcNow() {
        val cfg = uiState.value.config
        val targetUrl = cfg.serverUrl.ifBlank { "http://127.0.0.1:8443" }
        viewModelScope.launch {
            grpcClient.ping(targetUrl, cfg.grpcPort)
                .onSuccess { resp ->
                    val lat = uiState.value.grpcStatus.latencyMs
                    postMessage("gRPC Pong · ${lat} ms (${resp.activeStreams} active streams)")
                }
                .onFailure { err ->
                    setErrorBanner("gRPC ping failed · ${err.message ?: "Server unreachable"}")
                }
        }
    }

    fun syncViaGrpcNow() {
        val cfg = uiState.value.config
        if (cfg.activeMode != StorageMode.SELF_HOSTED || cfg.serverUrl.isBlank()) {
            postMessage("Sign in to start real-time sync")
            return
        }
        viewModelScope.launch {
            grpcClient.syncBatchViaBridge(
                serverUrl = cfg.serverUrl,
                authToken = cfg.authToken,
                sinceCursor = cfg.changeFeedCursor,
                grpcPort = cfg.grpcPort
            ).onSuccess { frames ->
                postMessage("gRPC stream synced · ${frames.size} frame(s)")
                repository.triggerSyncNow()
            }.onFailure { err ->
                setErrorBanner("gRPC sync failed · ${err.message ?: "Try again"}")
            }
        }
    }

    override fun onCleared() {
        grpcClient.stop()
        super.onCleared()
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

    fun importScannedPdf(
        pdfFile: File,
        suggestedName: String,
        targetParentId: String? = null,
        useExplicitParent: Boolean = false
    ) {
        val resolvedParentId = if (useExplicitParent) {
            targetParentId
        } else if (selectedTabFlow.value == DriveTab.FILES) {
            folderStackFlow.value.lastOrNull()?.id
        } else null
        viewModelScope.launch {
            val uri = Uri.fromFile(pdfFile)
            repository.importFromUri(uri, resolvedParentId, overrideName = suggestedName)
                .onSuccess {
                    runCatching { pdfFile.delete() }
                    val folderLabel = resolvedParentId?.let { id ->
                        uiState.value.allFolders.find { f -> f.id == id }?.name
                    } ?: "My Drive"
                    postMessage("Saved \"${it.name}\" to $folderLabel")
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
        val sharedDrives: List<SharedDriveEntity>,
        val offlineCacheEntries: List<CachedFileEntity>
    )
}
