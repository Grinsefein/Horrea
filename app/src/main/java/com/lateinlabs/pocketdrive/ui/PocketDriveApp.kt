package com.lateinlabs.pocketdrive.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lateinlabs.pocketdrive.BuildConfig
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.network.NetworkQualityManager
import com.lateinlabs.pocketdrive.data.notifications.DriveNotificationHelper
import com.lateinlabs.pocketdrive.ui.components.AccountSwitcherOverlayDialog
import com.lateinlabs.pocketdrive.ui.components.CreateFolderDialog
import com.lateinlabs.pocketdrive.ui.components.CreateNoteDialog
import com.lateinlabs.pocketdrive.ui.components.DriveBottomNavigationBar
import com.lateinlabs.pocketdrive.ui.components.DriveBrowserContent
import com.lateinlabs.pocketdrive.ui.components.DriveNavigationDrawerContent
import com.lateinlabs.pocketdrive.ui.components.DriveSelectionActionBar
import com.lateinlabs.pocketdrive.ui.components.DriveSideNavigationRail
import com.lateinlabs.pocketdrive.ui.components.DriveTopSearchBar
import com.lateinlabs.pocketdrive.ui.components.FileActionsBottomSheet
import com.lateinlabs.pocketdrive.ui.components.FileDetailsDialog
import com.lateinlabs.pocketdrive.ui.components.GuestShareLinkPromptDialog
import com.lateinlabs.pocketdrive.ui.components.ManageAccountDialog
import com.lateinlabs.pocketdrive.ui.components.MoveItemDialog
import com.lateinlabs.pocketdrive.ui.components.NewCreationBottomSheet
import com.lateinlabs.pocketdrive.ui.components.RenameItemDialog
import android.provider.DocumentsContract
import com.lateinlabs.pocketdrive.data.local.ActivityEventEntity
import com.lateinlabs.pocketdrive.data.local.CommentEntity
import com.lateinlabs.pocketdrive.data.local.ResolvedPermission
import com.lateinlabs.pocketdrive.ui.components.AccessRolesDialog
import com.lateinlabs.pocketdrive.ui.components.ActivityTimelineDialog
import com.lateinlabs.pocketdrive.ui.components.CommentsDialog
import com.lateinlabs.pocketdrive.ui.components.ConflictResolverDialog
import com.lateinlabs.pocketdrive.ui.components.CreateSharedDriveDialog
import com.lateinlabs.pocketdrive.ui.components.CreateShortcutDialog
import com.lateinlabs.pocketdrive.ui.components.IncomingSharePayload
import com.lateinlabs.pocketdrive.ui.components.RustBlueprintSpecDialog
import com.lateinlabs.pocketdrive.ui.components.SaveToDriveDialog
import com.lateinlabs.pocketdrive.ui.components.ShareLinkDialog
import com.lateinlabs.pocketdrive.ui.components.TabletDetailPane
import com.lateinlabs.pocketdrive.ui.components.VersionHistoryDialog
import com.lateinlabs.pocketdrive.ui.components.formatBytes
import com.lateinlabs.pocketdrive.widget.PocketDriveWidgetProvider
import com.lateinlabs.pocketdrive.ui.screens.DocumentScannerScreen
import com.lateinlabs.pocketdrive.ui.screens.FilePreviewScreen
import com.lateinlabs.pocketdrive.ui.screens.GuestShareScreen
import com.lateinlabs.pocketdrive.ui.screens.QrScannerScreen
import com.lateinlabs.pocketdrive.ui.screens.ServerHubScreen
import com.lateinlabs.pocketdrive.ui.screens.SettingsScreen
import com.lateinlabs.pocketdrive.ui.screens.SharedDrivesScreen
import com.lateinlabs.pocketdrive.ui.screens.StorageQuotaScreen
import com.lateinlabs.pocketdrive.ui.screens.SyncQueueScreen
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.LocalAppStrings
import com.lateinlabs.pocketdrive.ui.theme.PocketDriveTheme
import com.lateinlabs.pocketdrive.ui.theme.rememberDriveHapticFeedback
import kotlinx.coroutines.launch
import java.io.File

private enum class AppOverlayMode {
    DRIVE,
    DOCUMENT_SCANNER,
    QR_SCANNER,
    FILE_PREVIEW
}

private fun DrawerDestination?.isSubScreenDestination(): Boolean = when (this) {
    DrawerDestination.SERVER_HUB,
    DrawerDestination.SYNC_QUEUE,
    DrawerDestination.STORAGE,
    DrawerDestination.SHARED_DRIVES,
    DrawerDestination.SETTINGS,
    DrawerDestination.GUEST_SHARE -> true
    else -> false
}

private fun DrawerDestination?.routeBucket(): Any =
    if (this.isSubScreenDestination()) this!! else "drive_browser"

@Composable
fun PocketDriveApp(
    viewModel: DriveViewModel = viewModel(),
    initialShortcutAction: String? = null,
    incomingShare: IncomingSharePayload? = null,
    onConsumeIncomingShare: () -> Unit = {},
    authCallbackUri: Uri? = null,
    onConsumeAuthCallback: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allActive by viewModel.repository.allActiveFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    var showNewSheet by remember { mutableStateOf(false) }
    var showAccountOverlay by remember { mutableStateOf(false) }
    var showManageAccount by remember { mutableStateOf(false) }
    var showGuestLinkPrompt by remember { mutableStateOf(false) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var showCreateNote by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showDocumentScanner by remember { mutableStateOf(false) }
    var showCreateSharedDrive by remember { mutableStateOf(false) }
    var showBatchMoveDialog by remember { mutableStateOf(false) }
    var showBatchDeleteForeverConfirm by remember { mutableStateOf(false) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var isFabExpanded by remember { mutableStateOf(true) }

    var actionTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var detailTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var renameTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var moveTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var shareTargetItemId by remember { mutableStateOf<String?>(null) }
    var accessTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var commentsTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var activityTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var shortcutTargetItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var resolvedPermissions by remember { mutableStateOf<List<ResolvedPermission>>(emptyList()) }
    var pendingExportItem by remember { mutableStateOf<FileItemEntity?>(null) }
    var pendingExportDirectFile by remember { mutableStateOf<File?>(null) }
    var hasNotificationPermission by remember {
        mutableStateOf(DriveNotificationHelper.hasNotificationPermission(context))
    }

    LaunchedEffect(accessTargetItem?.id) {
        val target = accessTargetItem
        resolvedPermissions = if (target != null) {
            viewModel.repository.resolvePermissionsForNode(target.id)
        } else emptyList()
    }
    LaunchedEffect(uiState.drawerDestination) {
        if (uiState.drawerDestination == DrawerDestination.SETTINGS) {
            viewModel.refreshEvictableCacheBytes()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    LaunchedEffect(authCallbackUri) {
        if (authCallbackUri != null) {
            viewModel.handleAuthDeepLink(authCallbackUri)
            onConsumeAuthCallback()
        }
    }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            viewModel.setErrorBanner("No browser available to open PocketDrive Web")
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        viewModel.importUris(uris)
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.importUris(uris)
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val directFile = pendingExportDirectFile
        val item = pendingExportItem
        pendingExportDirectFile = null
        pendingExportItem = null
        if (destUri != null) {
            if (directFile != null && directFile.exists()) {
                scope.launch {
                    runCatching {
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            directFile.inputStream().use { input -> input.copyTo(out) }
                        } ?: error("Unable to open export destination")
                    }.onSuccess {
                        viewModel.postMessage("Saved ${item?.name ?: directFile.name}")
                    }.onFailure { err ->
                        viewModel.setErrorBanner(err.message ?: "Couldn't export file")
                    }
                }
            } else if (item != null) {
                viewModel.exportItem(item, destUri)
            }
        }
    }


    val backupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
            val label = docId.substringAfterLast(':').substringAfterLast('/').ifBlank {
                treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Selected folder" } ?: "Selected folder"
            }
            viewModel.setBackupFolder(treeUri.toString(), label)
        }
    }

    LaunchedEffect(initialShortcutAction) {
        when (initialShortcutAction) {
            "new_note" -> showCreateNote = true
            "upload" -> documentPickerLauncher.launch(arrayOf("*/*"))
            "search" -> viewModel.setSearchActive(true)
            "offline" -> viewModel.openDrawerDestination(DrawerDestination.OFFLINE)
        }
    }

    LaunchedEffect(allActive.size, uiState.localUsedBytes, uiState.config.quotaUsedBytes) {
        PocketDriveWidgetProvider.refreshAll(context)
    }

    LaunchedEffect(uiState.snackbarEvent) {
        val event = uiState.snackbarEvent ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = event.message,
            actionLabel = event.actionLabel,
            duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            event.onAction?.invoke()
        }
        viewModel.clearMessage()
    }

    BackHandler(
        enabled = uiState.isSelectionMode ||
            drawerState.isOpen ||
            uiState.isSearchActive ||
            uiState.drawerDestination != null ||
            (uiState.selectedTab == DriveTab.FILES && uiState.folderStack.size > 1)
    ) {
        when {
            uiState.isSelectionMode -> viewModel.clearSelection()
            drawerState.isOpen -> scope.launch { drawerState.close() }
            uiState.isSearchActive -> viewModel.setSearchActive(false)
            uiState.drawerDestination != null -> viewModel.clearDrawerDestination()
            uiState.selectedTab == DriveTab.FILES -> viewModel.navigateUpFolder()
        }
    }

    fun launchMediaPicker() {
        mediaPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        )
    }

    fun launchDocumentPicker() {
        documentPickerLauncher.launch(arrayOf("*/*"))
    }

    fun shareViaAndroidSheet(item: FileItemEntity) {
        scope.launch {
            viewModel.repository.prepareFileForSharing(item)
                .onSuccess { localFile ->
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                        localFile
                    )
                    val shareMime = if (localFile.extension.equals("jpg", true)) "image/jpeg"
                    else if (localFile.extension.equals("png", true)) "image/png"
                    else item.mimeType
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = shareMime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(intent, "Share ${item.name}"))
                    }.onFailure {
                        viewModel.setErrorBanner("No app available to share ${item.name}")
                    }
                }
                .onFailure {
                    viewModel.setErrorBanner(it.message ?: "Unable to share file")
                }
        }
    }

    fun openWithExternalApp(item: FileItemEntity, directLocalFile: File? = null) {
        scope.launch {
            val fileResult = if (directLocalFile != null && directLocalFile.exists()) {
                Result.success(directLocalFile)
            } else {
                viewModel.repository.ensureCachedFile(item)
            }
            fileResult
                .onSuccess { localFile ->
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                        localFile
                    )
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, item.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(intent, "Open ${item.name} with"))
                    }.onFailure {
                        viewModel.postMessage("No external app found for ${item.mimeType}")
                    }
                }
                .onFailure {
                    viewModel.setErrorBanner(it.message ?: "Unable to open file")
                }
        }
    }


    PocketDriveTheme(
        themeMode = uiState.config.themeMode,
        colorPreset = uiState.config.colorPreset,
        hapticsEnabled = uiState.config.hapticsEnabled,
        appLanguage = uiState.config.appLanguage
    ) {
        val strings = LocalAppStrings.current
        val performHaptic = rememberDriveHapticFeedback()

        // Retain last preview snapshot so exit animation renders smoothly without flashing blank.
        var lastPreviewFile by remember { mutableStateOf(uiState.previewFile) }
        var lastPreviewLocalFile by remember { mutableStateOf(uiState.previewLocalFile) }
        var lastPreviewStreamInfo by remember { mutableStateOf(uiState.previewStreamInfo) }
        var lastIsGuestPreview by remember { mutableStateOf(uiState.isGuestPreview) }
        if (uiState.previewFile != null) {
            lastPreviewFile = uiState.previewFile
            lastPreviewLocalFile = uiState.previewLocalFile
            lastPreviewStreamInfo = uiState.previewStreamInfo
            lastIsGuestPreview = uiState.isGuestPreview
        }

        val overlayMode = when {
            showDocumentScanner -> AppOverlayMode.DOCUMENT_SCANNER
            showQrScanner -> AppOverlayMode.QR_SCANNER
            uiState.previewFile != null -> AppOverlayMode.FILE_PREVIEW
            else -> AppOverlayMode.DRIVE
        }

        AnimatedContent(
            targetState = overlayMode,
            transitionSpec = {
                when {
                    targetState != AppOverlayMode.DRIVE && initialState == AppOverlayMode.DRIVE ->
                        DriveMotion.containerReveal()
                    targetState == AppOverlayMode.DRIVE && initialState != AppOverlayMode.DRIVE ->
                        DriveMotion.containerDismiss()
                    else -> DriveMotion.fadeThrough()
                }
            },
            label = "app_overlay_mode_transition"
        ) { mode ->
            when (mode) {
                AppOverlayMode.DOCUMENT_SCANNER -> {
                    DocumentScannerScreen(
                        folders = uiState.allFolders,
                        initialParentId = if (uiState.selectedTab == DriveTab.FILES) {
                            uiState.folderStack.lastOrNull()?.id
                        } else null,
                        onClose = { showDocumentScanner = false },
                        onSavePdf = { pdfFile, suggestedName, targetParentId ->
                            showDocumentScanner = false
                            viewModel.importScannedPdf(
                                pdfFile = pdfFile,
                                suggestedName = suggestedName,
                                targetParentId = targetParentId,
                                useExplicitParent = true
                            )
                        }
                    )
                }

                AppOverlayMode.QR_SCANNER -> {
                    QrScannerScreen(
                        isConnecting = uiState.isConnecting,
                        onQrDetected = { rawQr ->
                            viewModel.connectWithQr(rawQr) {
                                showQrScanner = false
                                viewModel.clearDrawerDestination()
                            }
                        },
                        onClose = { showQrScanner = false }
                    )
                }

                AppOverlayMode.FILE_PREVIEW -> {
                    val item = uiState.previewFile ?: lastPreviewFile
                    if (item != null) {
                        val activeLocalFile = if (uiState.previewFile != null) uiState.previewLocalFile else lastPreviewLocalFile
                        val activeStreamInfo = if (uiState.previewFile != null) uiState.previewStreamInfo else lastPreviewStreamInfo
                        val activeGuestMode = if (uiState.previewFile != null) uiState.isGuestPreview else lastIsGuestPreview
                        val activeQuality = NetworkQualityManager.resolveDownloadQuality(uiState.config, uiState.networkStatus)
                        val adaptiveLabel = if (activeQuality != DownloadQuality.ORIGINAL && uiState.config.activeMode == StorageMode.SELF_HOSTED) {
                            activeQuality.label
                        } else null
                        FilePreviewScreen(
                            fileItem = item,
                            localFile = activeLocalFile,
                            streamInfo = activeStreamInfo,
                            isLoading = uiState.isLoadingPreview,
                            isGuestMode = activeGuestMode,
                            isReadOnly = uiState.config.readOnlyMode,
                            adaptiveQualityLabel = adaptiveLabel,
                            onClose = { viewModel.closeFilePreview() },
                            onToggleStar = { viewModel.toggleStar(item.id) },
                            onShare = { shareTargetItemId = item.id },
                            onOpenWith = {
                                openWithExternalApp(
                                    item = item,
                                    directLocalFile = if (activeGuestMode) activeLocalFile else null
                                )
                            },
                            onExport = {
                                pendingExportItem = item
                                pendingExportDirectFile = if (activeGuestMode) activeLocalFile else null
                                exportFileLauncher.launch(item.name)
                            },
                            onSaveText = { newText -> viewModel.updateTextNote(item.id, newText) },
                            onOpenVersions = { viewModel.openVersionHistory(item) },
                            onOpenComments = { commentsTargetItem = item },
                            onOpenAccess = { accessTargetItem = item },
                            siblingItems = uiState.displayedItems,
                            onActiveSiblingChange = { sibling -> viewModel.openFilePreview(sibling) }
                        )
                    }
                }

                AppOverlayMode.DRIVE -> {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        DriveNavigationDrawerContent(
                            uiState = uiState,
                            onSelectMyDrive = {
                                scope.launch { drawerState.close() }
                                viewModel.selectTab(DriveTab.FILES)
                            },
                            onSelectDestination = { dest ->
                                scope.launch { drawerState.close() }
                                viewModel.openDrawerDestination(dest)
                            }
                        )
                    }
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val isExpandedScreen = maxWidth >= 600.dp
                        val isTabletTwoPane = maxWidth >= 840.dp

                        Row(modifier = Modifier.fillMaxSize()) {
                            if (isExpandedScreen) {
                                DriveSideNavigationRail(
                                    selectedTab = uiState.selectedTab,
                                    hasDrawerOverride = uiState.drawerDestination != null,
                                    isReadOnly = uiState.config.readOnlyMode,
                                    onSelectTab = viewModel::selectTab,
                                    onNewClick = {
                                        performHaptic(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        showNewSheet = true
                                    }
                                )
                            }

                            Scaffold(
                                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                snackbarHost = {
                                    SnackbarHost(snackbarHostState) { data ->
                                        androidx.compose.material3.Snackbar(
                                            snackbarData = data,
                                            shape = RoundedCornerShape(16.dp),
                                            containerColor = MaterialTheme.colorScheme.inverseSurface,
                                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                                            actionColor = MaterialTheme.colorScheme.inversePrimary
                                        )
                                    }
                                },
                                topBar = {
                                    val selectedItemsForBar = uiState.displayedItems.filter { it.id in uiState.selectedIds }
                                    val allSelectedStarred = selectedItemsForBar.isNotEmpty() && selectedItemsForBar.all { it.isStarred }
                                    DriveTopSearchBar(
                                        uiState = uiState,
                                        showInlineBatchActions = isExpandedScreen,
                                        onMenuClick = { scope.launch { drawerState.open() } },
                                        onBackClick = {
                                            if (uiState.isSearchActive) {
                                                viewModel.setSearchActive(false)
                                            } else {
                                                viewModel.clearDrawerDestination()
                                            }
                                        },
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onSearchFocusChange = viewModel::setSearchActive,
                                        onFilterSelect = viewModel::selectMimeFilter,
                                        onToggleLayout = viewModel::toggleViewLayout,
                                        onAccountClick = { showAccountOverlay = true },
                                        onClearSelection = viewModel::clearSelection,
                                        onSelectAll = viewModel::toggleSelectAllDisplayed,
                                        onBatchDownload = viewModel::batchDownload,
                                        onBatchStar = { viewModel.batchStar(!allSelectedStarred) },
                                        onBatchMove = { showBatchMoveDialog = true },
                                        onBatchTrash = viewModel::batchTrash,
                                        onBatchRestore = {
                                            viewModel.batchRestore(isSpamView = uiState.drawerDestination == DrawerDestination.SPAM)
                                        },
                                        onBatchDeleteForever = { showBatchDeleteForeverConfirm = true }
                                    )
                                },
                                bottomBar = {
                                    if (!isExpandedScreen) {
                                        val selectedItemsForBar = uiState.displayedItems.filter { it.id in uiState.selectedIds }
                                        val allSelectedStarred = selectedItemsForBar.isNotEmpty() && selectedItemsForBar.all { it.isStarred }
                                        AnimatedContent(
                                            targetState = uiState.isSelectionMode,
                                            transitionSpec = {
                                                (androidx.compose.animation.slideInVertically(
                                                    animationSpec = com.lateinlabs.pocketdrive.ui.theme.DriveMotion.bouncyIntOffset()
                                                ) { it / 2 } + fadeIn(com.lateinlabs.pocketdrive.ui.theme.DriveMotion.effectsDefault())) togetherWith
                                                    (androidx.compose.animation.slideOutVertically(
                                                        animationSpec = com.lateinlabs.pocketdrive.ui.theme.DriveMotion.spatialFast()
                                                    ) { it / 2 } + fadeOut(com.lateinlabs.pocketdrive.ui.theme.DriveMotion.effectsDefault()))
                                            },
                                            label = "bottom_bar_selection_morph"
                                        ) { selecting ->
                                            if (selecting) {
                                                DriveSelectionActionBar(
                                                    uiState = uiState,
                                                    onBatchDownload = viewModel::batchDownload,
                                                    onBatchMove = { showBatchMoveDialog = true },
                                                    onBatchStar = { viewModel.batchStar(!allSelectedStarred) },
                                                    onBatchTrash = viewModel::batchTrash,
                                                    onBatchRestore = {
                                                        viewModel.batchRestore(isSpamView = uiState.drawerDestination == DrawerDestination.SPAM)
                                                    },
                                                    onBatchDeleteForever = { showBatchDeleteForeverConfirm = true }
                                                )
                                            } else {
                                                DriveBottomNavigationBar(
                                                    selectedTab = uiState.selectedTab,
                                                    hasDrawerOverride = uiState.drawerDestination != null,
                                                    pendingSyncCount = uiState.pendingSyncCount,
                                                    onSelectTab = viewModel::selectTab
                                                )
                                            }
                                        }
                                    }
                                },
                                floatingActionButton = {
                                    val hideFab = uiState.config.readOnlyMode ||
                                        uiState.isSelectionMode ||
                                        uiState.drawerDestination in setOf(
                                            DrawerDestination.SERVER_HUB,
                                            DrawerDestination.STORAGE,
                                            DrawerDestination.SYNC_QUEUE,
                                            DrawerDestination.SPAM,
                                            DrawerDestination.TRASH,
                                            DrawerDestination.SETTINGS,
                                            DrawerDestination.GUEST_SHARE
                                        )
                                    AnimatedVisibility(
                                        visible = !isExpandedScreen && !hideFab,
                                        enter = scaleIn(
                                            initialScale = 0.65f,
                                            animationSpec = DriveMotion.bouncySpring()
                                        ) + fadeIn(DriveMotion.expressiveEffectsFast()),
                                        exit = scaleOut(
                                            targetScale = 0.65f,
                                            animationSpec = DriveMotion.expressiveSpatialFast()
                                        ) + fadeOut(DriveMotion.expressiveEffectsFast())
                                    ) {
                                        val fabElevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(
                                            defaultElevation = 3.dp,
                                            pressedElevation = 6.dp
                                        )
                                        val showExtended = isFabExpanded &&
                                            (uiState.selectedTab == DriveTab.FILES || uiState.selectedTab == DriveTab.HOME)
                                        ExtendedFloatingActionButton(
                                            expanded = showExtended,
                                            onClick = {
                                                performHaptic(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                                showNewSheet = true
                                            },
                                            shape = RoundedCornerShape(18.dp),
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            elevation = fabElevation,
                                            icon = { Icon(Icons.Filled.Add, contentDescription = strings.actionNew) },
                                            text = {
                                                Text(
                                                    text = strings.actionNew,
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            },
                                            modifier = Modifier.testTag("drive_new_fab")
                                        )
                                    }
                                }
                            ) { innerPadding ->
                                val isBrowserView = uiState.drawerDestination == null ||
                                    uiState.drawerDestination == DrawerDestination.RECENT ||
                                    uiState.drawerDestination == DrawerDestination.OFFLINE ||
                                    uiState.drawerDestination == DrawerDestination.SPAM ||
                                    uiState.drawerDestination == DrawerDestination.TRASH
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding),
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    Box(
                                        modifier = if (isTabletTwoPane && isBrowserView) {
                                            Modifier.fillMaxSize()
                                        } else {
                                            Modifier
                                                .widthIn(max = 900.dp)
                                                .fillMaxSize()
                                        }
                                    ) {
                                        AnimatedContent(
                                            targetState = uiState.drawerDestination,
                                            contentKey = { it.routeBucket() },
                                            transitionSpec = {
                                                val fromSub = initialState.isSubScreenDestination()
                                                val toSub = targetState.isSubScreenDestination()
                                                when {
                                                    !fromSub && toSub -> DriveMotion.sharedAxisX(forward = true)
                                                    fromSub && !toSub -> DriveMotion.sharedAxisX(forward = false)
                                                    else -> DriveMotion.fadeThrough()
                                                }
                                            },
                                            label = "drawer_destination_transition"
                                        ) { currentDest ->
                                        when (currentDest) {
                                            DrawerDestination.SERVER_HUB -> {
                                                ServerHubScreen(
                                                    uiState = uiState,
                                                    onBack = { viewModel.clearDrawerDestination() },
                                                    onSignIn = viewModel::signIn,
                                                    onOpenBrowserAuth = {
                                                        openExternalUrl(viewModel.startBrowserAuth())
                                                    },
                                                    onSignInWithCode = viewModel::signInWithCode,
                                                    onScanQrClick = { showQrScanner = true },
                                                    onOpenWebDrive = {
                                                        openExternalUrl(com.lateinlabs.pocketdrive.data.remote.BackendConfig.webDashboardUrl)
                                                    },
                                                    onDisconnect = viewModel::disconnectServer,
                                                    onSwitchLocalVault = viewModel::switchToLocalVault,
                                                    onSyncNow = viewModel::triggerSyncNow
                                                )
                                            }

                                            DrawerDestination.SYNC_QUEUE -> {
                                                SyncQueueScreen(
                                                    uiState = uiState,
                                                    onBack = { viewModel.clearDrawerDestination() },
                                                    onSyncNow = viewModel::triggerSyncNow,
                                                    onRetryFailed = viewModel::retryFailedSyncOps
                                                )
                                            }

                                            DrawerDestination.STORAGE -> {
                                                StorageQuotaScreen(
                                                    uiState = uiState,
                                                    allFiles = allActive,
                                                    onBack = { viewModel.clearDrawerDestination() }
                                                )
                                            }

                                            DrawerDestination.SHARED_DRIVES -> {
                                                SharedDrivesScreen(
                                                    drives = uiState.sharedDrives,
                                                    isReadOnly = uiState.config.readOnlyMode,
                                                    onBack = { viewModel.clearDrawerDestination() },
                                                    onCreateDriveClick = { showCreateSharedDrive = true },
                                                    onOpenDrive = { drive ->
                                                        viewModel.postMessage("Opened \"${drive.name}\"")
                                                        viewModel.selectTab(DriveTab.FILES)
                                                    },
                                                    onDeleteDrive = { drive ->
                                                        viewModel.deleteSharedDrive(drive.id)
                                                    }
                                                )
                                            }

                                            DrawerDestination.SETTINGS -> {
                                                SettingsScreen(
                                                    uiState = uiState,
                                                    onBack = { viewModel.clearDrawerDestination() },
                                                    onSwitchAccount = viewModel::switchSavedAccount,
                                                    onRemoveAccount = viewModel::removeSavedAccount,
                                                    onUpdateDisplayName = viewModel::updateDisplayName,
                                                    onSwitchLocalVault = viewModel::switchToLocalVault,
                                                    onSignOut = viewModel::disconnectServer,
                                                    onOpenServerHub = {
                                                        viewModel.openDrawerDestination(DrawerDestination.SERVER_HUB)
                                                    },
                                                    onOpenQrScanner = { showQrScanner = true },
                                                    onOpenGuestShareLink = viewModel::openPublicShareLink,
                                                    onOpenStorage = {
                                                        viewModel.openDrawerDestination(DrawerDestination.STORAGE)
                                                    },
                                                    onOpenSyncQueue = {
                                                        viewModel.openDrawerDestination(DrawerDestination.SYNC_QUEUE)
                                                    },
                                                    onSyncNow = viewModel::triggerSyncNow,
                                                    onOpenWebDrive = {
                                                        openExternalUrl(com.lateinlabs.pocketdrive.data.remote.BackendConfig.webDashboardUrl)
                                                    },
                                                    onThemeChange = viewModel::setThemeMode,
                                                    onColorPresetChange = viewModel::setColorPreset,
                                                    onHapticsChange = viewModel::setHapticsEnabled,
                                                    onLanguageChange = viewModel::setAppLanguage,
                                                    onAutoBackupChange = viewModel::setAutoBackupEnabled,
                                                    onPickBackupFolder = { backupFolderLauncher.launch(null) },
                                                    onRunBackupNow = viewModel::runAutoBackupNow,
                                                    onAutoPurgeChange = viewModel::setAutoPurgeEnabled,
                                                    onTrashRetentionDaysChange = viewModel::setTrashRetentionDays,
                                                    onNetworkPolicyChange = viewModel::setSyncNetworkPolicy,
                                                    onDownloadQualityWifiChange = viewModel::setDownloadQualityWifi,
                                                    onDownloadQualityMeteredChange = viewModel::setDownloadQualityMetered,
                                                    onRespectDataSaverChange = viewModel::setRespectSystemDataSaver,
                                                    onShareQualityChange = viewModel::setShareQuality,
                                                    onReadOnlyModeChange = viewModel::setReadOnlyMode,
                                                    onNotificationCategoriesChange = viewModel::setNotificationCategories,
                                                    onReleaseStorage = viewModel::releaseDeviceStorage,
                                                    hasNotificationPermission = hasNotificationPermission,
                                                    onRequestNotificationPermission = {
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                        }
                                                    },
                                                    evictableCacheBytes = uiState.evictableCacheBytes,
                                                    onLruCacheLimitChange = viewModel::setLruCacheLimitBytes,
                                                    onTrimCacheNow = viewModel::trimLruCacheNow
                                                )
                                            }

                                            DrawerDestination.GUEST_SHARE -> {
                                                GuestShareScreen(
                                                    guestState = uiState.guestShare,
                                                    onBack = { viewModel.clearGuestShare() },
                                                    onRetry = {
                                                        viewModel.openPublicShareLink(uiState.guestShare.inputUrl)
                                                    },
                                                    onUnlockWithPassword = viewModel::unlockPublicShareWithPassword,
                                                    onOpenFolder = viewModel::browsePublicShareFolder,
                                                    onPreviewItem = viewModel::openPublicShareItemPreview,
                                                    onSaveToVault = viewModel::savePublicShareItemToVault
                                                )
                                            }

                                            else -> {
                                                val browserContent: @Composable () -> Unit = {
                                                    DriveBrowserContent(
                                                        uiState = uiState,
                                                        onItemClick = { item ->
                                                            if (uiState.isSelectionMode) {
                                                                viewModel.toggleSelection(item.id)
                                                            } else if (item.syncStatus == SyncStatus.CONFLICT.name && !isTabletTwoPane) {
                                                                viewModel.openConflictResolver(item)
                                                            } else if (isTabletTwoPane && !item.isFolder && uiState.tabletSelectedItem?.id != item.id) {
                                                                viewModel.selectTabletDetailItem(item)
                                                            } else {
                                                                viewModel.openFilePreview(item)
                                                            }
                                                        },
                                                        onItemLongClick = { item ->
                                                            viewModel.toggleSelection(item.id)
                                                        },
                                                        onItemMoreClick = { item -> actionTargetItem = item },
                                                        onCrumbClick = viewModel::navigateToCrumb,
                                                        onHomeSubTabChange = viewModel::selectHomeSubTab,
                                                        onFilesSubTabChange = viewModel::selectFilesSubTab,
                                                        onSortChange = viewModel::setSortOption,
                                                        onUploadMediaClick = ::launchMediaPicker,
                                                        onUploadFileClick = ::launchDocumentPicker,
                                                        onNewFolderClick = { showCreateFolder = true },
                                                        onNewNoteClick = { showCreateNote = true },
                                                        onOpenServerHub = {
                                                            viewModel.openDrawerDestination(DrawerDestination.SERVER_HUB)
                                                        },
                                                        onEmptyTrash = { showEmptyTrashConfirm = true },
                                                        onRestoreAllTrash = viewModel::restoreAllFromTrash,
                                                        onEmptySpam = viewModel::emptySpam,
                                                        onRestoreItem = { item -> viewModel.restoreFromTrash(item.id) },
                                                        onRemoveFromSpam = { item -> viewModel.removeFromSpam(item.id) },
                                                        onDeleteForever = { item -> viewModel.deleteForever(item.id) },
                                                        onRefresh = viewModel::pullToRefresh,
                                                        onSyncNow = viewModel::triggerSyncNow,
                                                        onDismissError = { viewModel.setErrorBanner(null) },
                                                        onFabExpandedChange = { expanded -> isFabExpanded = expanded },
                                                        onEnterSelectMode = viewModel::enterSelectionMode,
                                                        onRefreshOfflineCache = viewModel::refreshOfflineCache,
                                                        onDismissDownloadProgress = {
                                                            viewModel.dismissTransferProgress(com.lateinlabs.pocketdrive.ui.TransferKind.DOWNLOAD)
                                                        },
                                                        onDismissUploadProgress = {
                                                            viewModel.dismissTransferProgress(com.lateinlabs.pocketdrive.ui.TransferKind.UPLOAD)
                                                        }
                                                    )
                                                }
                                                if (isTabletTwoPane) {
                                                    Row(modifier = Modifier.fillMaxSize()) {
                                                        Box(modifier = Modifier.weight(0.58f)) {
                                                            browserContent()
                                                        }
                                                        AnimatedContent(
                                                            targetState = uiState.tabletSelectedItem,
                                                            contentKey = { it?.id },
                                                            transitionSpec = { DriveMotion.fadeThrough() },
                                                            modifier = Modifier.weight(0.42f),
                                                            label = "tablet_detail_pane_transition"
                                                        ) { detailItem ->
                                                            TabletDetailPane(
                                                                item = detailItem,
                                                                isReadOnly = uiState.config.readOnlyMode,
                                                                onClose = { viewModel.selectTabletDetailItem(null) },
                                                                onOpenFullPreview = { viewModel.openFilePreview(it) },
                                                                onToggleStar = { viewModel.toggleStar(it.id) },
                                                                onToggleOffline = { viewModel.toggleOfflinePin(it.id) },
                                                                onShare = { shareTargetItemId = it.id },
                                                                onExport = {
                                                                    pendingExportItem = it
                                                                    exportFileLauncher.launch(it.name)
                                                                },
                                                                onOpenVersions = { viewModel.openVersionHistory(it) },
                                                                onResolveConflict = { viewModel.openConflictResolver(it) },
                                                                onToggleSpam = {
                                                                    if (it.isSpam || uiState.drawerDestination == DrawerDestination.SPAM) {
                                                                        viewModel.removeFromSpam(it.id)
                                                                    } else {
                                                                        viewModel.markAsSpam(it.id)
                                                                    }
                                                                },
                                                                modifier = Modifier.fillMaxSize()
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    browserContent()
                                                }
                                            }
                                        }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        if (showAccountOverlay) {
            AccountSwitcherOverlayDialog(
                uiState = uiState,
                onDismiss = { showAccountOverlay = false },
                onManageAccount = { showManageAccount = true },
                onAddAccount = { viewModel.openDrawerDestination(DrawerDestination.SERVER_HUB) },
                onSwitchAccount = viewModel::switchSavedAccount,
                onSwitchLocalVault = viewModel::switchToLocalVault,
                onOpenSettings = { viewModel.openDrawerDestination(DrawerDestination.SETTINGS) },
                onOpenStorage = { viewModel.openDrawerDestination(DrawerDestination.STORAGE) },
                onReleaseStorage = viewModel::releaseDeviceStorage,
                onOpenGuestShareDialog = { showGuestLinkPrompt = true }
            )
        }

        if (showManageAccount) {
            ManageAccountDialog(
                uiState = uiState,
                onDismiss = { showManageAccount = false },
                onUpdateDisplayName = viewModel::updateDisplayName,
                onOpenServerHub = { viewModel.openDrawerDestination(DrawerDestination.SERVER_HUB) },
                onSignOut = viewModel::disconnectServer
            )
        }

        if (showGuestLinkPrompt) {
            GuestShareLinkPromptDialog(
                initialInput = uiState.guestShare.inputUrl,
                onDismiss = { showGuestLinkPrompt = false },
                onOpenGuestLink = viewModel::openPublicShareLink
            )
        }

        if (showNewSheet) {
            NewCreationBottomSheet(
                onDismiss = { showNewSheet = false },
                onCreateFolder = { showCreateFolder = true },
                onUploadMedia = ::launchMediaPicker,
                onUploadFiles = ::launchDocumentPicker,
                onCreateNote = { showCreateNote = true },
                onScanDocument = { showDocumentScanner = true }
            )
        }

        if (showCreateFolder) {
            CreateFolderDialog(
                onDismiss = { showCreateFolder = false },
                onConfirm = { name ->
                    showCreateFolder = false
                    viewModel.createFolder(name)
                }
            )
        }

        if (showCreateNote) {
            CreateNoteDialog(
                onDismiss = { showCreateNote = false },
                onConfirm = { title, content ->
                    showCreateNote = false
                    viewModel.createTextNote(title, content)
                }
            )
        }

        actionTargetItem?.let { item ->
            FileActionsBottomSheet(
                item = item,
                isReadOnly = uiState.config.readOnlyMode,
                isSpamView = uiState.drawerDestination == DrawerDestination.SPAM,
                onDismiss = { actionTargetItem = null },
                onShare = { shareTargetItemId = item.id },
                onToggleStar = { viewModel.toggleStar(item.id) },
                onToggleOffline = { viewModel.toggleOfflinePin(item.id) },
                onMakeCopy = { viewModel.makeCopy(item.id) },
                onRename = { renameTargetItem = item },
                onMove = { moveTargetItem = item },
                onOpenWith = { openWithExternalApp(item) },
                onExport = {
                    pendingExportItem = item
                    exportFileLauncher.launch(item.name)
                },
                onDetails = { detailTargetItem = item },
                onOpenVersions = { viewModel.openVersionHistory(item) },
                onOpenAccess = { accessTargetItem = item },
                onOpenComments = { commentsTargetItem = item },
                onOpenActivity = { activityTargetItem = item },
                onCreateShortcut = { shortcutTargetItem = item },
                onToggleSpam = {
                    if (item.isSpam || uiState.drawerDestination == DrawerDestination.SPAM) {
                        viewModel.removeFromSpam(item.id)
                    } else {
                        viewModel.markAsSpam(item.id)
                    }
                },
                onTrash = { viewModel.moveToTrash(item.id) }
            )
        }

        detailTargetItem?.let { item ->
            FileDetailsDialog(
                item = item,
                onDismiss = { detailTargetItem = null }
            )
        }

        renameTargetItem?.let { item ->
            RenameItemDialog(
                item = item,
                onDismiss = { renameTargetItem = null },
                onConfirm = { newName ->
                    renameTargetItem = null
                    viewModel.renameItem(item.id, newName)
                }
            )
        }

        moveTargetItem?.let { item ->
            MoveItemDialog(
                title = "Move \"${item.name}\"",
                excludedIds = setOf(item.id),
                currentParentId = item.parentId,
                allFolders = uiState.allFolders,
                onDismiss = { moveTargetItem = null },
                onConfirmMove = { targetParentId ->
                    moveTargetItem = null
                    viewModel.moveItem(item.id, targetParentId)
                }
            )
        }

        if (showBatchMoveDialog && uiState.selectedIds.isNotEmpty()) {
            val selectedItems = uiState.displayedItems.filter { it.id in uiState.selectedIds }
            val commonParentId = selectedItems.map { it.parentId }.distinct().singleOrNull()
            val label = if (uiState.selectedIds.size == 1) "1 item" else "${uiState.selectedIds.size} items"
            MoveItemDialog(
                title = "Move $label",
                excludedIds = uiState.selectedIds,
                currentParentId = commonParentId,
                allFolders = uiState.allFolders,
                onDismiss = { showBatchMoveDialog = false },
                onConfirmMove = { targetParentId ->
                    showBatchMoveDialog = false
                    viewModel.batchMove(targetParentId)
                }
            )
        }

        if (showBatchDeleteForeverConfirm && uiState.selectedIds.isNotEmpty()) {
            val selectedItems = uiState.displayedItems.filter { it.id in uiState.selectedIds }
            val count = uiState.selectedIds.size
            val totalBytes = selectedItems.filter { !it.isFolder }.sumOf { it.sizeBytes }
            val label = if (count == 1) "1 item" else "$count items"
            val sizeSuffix = if (totalBytes > 0L) " (${formatBytes(totalBytes)})" else ""
            AlertDialog(
                onDismissRequest = { showBatchDeleteForeverConfirm = false },
                shape = RoundedCornerShape(28.dp),
                title = { Text("Delete $label forever?") },
                text = {
                    Text(
                        "These $label$sizeSuffix will be permanently deleted and cannot be recovered.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showBatchDeleteForeverConfirm = false
                            viewModel.batchDeleteForever()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("confirm_batch_delete_forever_btn")
                    ) {
                        Text("Delete forever")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showBatchDeleteForeverConfirm = false }) {
                        Text("Cancel")
                    }
                },
                modifier = Modifier.testTag("confirm_batch_delete_forever_dialog")
            )
        }

        if (showEmptyTrashConfirm) {
            val trashItems = uiState.displayedItems
            val trashCount = trashItems.size
            val trashBytes = trashItems.filter { !it.isFolder }.sumOf { it.sizeBytes }
            val countLabel = if (trashCount == 1) "1 item" else "$trashCount items"
            val sizeSuffix = if (trashBytes > 0L) " (${formatBytes(trashBytes)})" else ""
            AlertDialog(
                onDismissRequest = { showEmptyTrashConfirm = false },
                shape = RoundedCornerShape(28.dp),
                title = { Text("Empty Trash?") },
                text = {
                    Text(
                        "$countLabel$sizeSuffix will be permanently deleted and cannot be recovered.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showEmptyTrashConfirm = false
                            viewModel.emptyTrash()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("confirm_empty_trash_button")
                    ) {
                        Text("Empty Trash")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEmptyTrashConfirm = false }) {
                        Text("Cancel")
                    }
                },
                modifier = Modifier.testTag("confirm_empty_trash_dialog")
            )
        }

        shareTargetItemId?.let { targetId ->
            val currentItem = allActive.firstOrNull { it.id == targetId } ?: uiState.previewFile
            if (currentItem != null) {
                ShareLinkDialog(
                    item = currentItem,
                    isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED,
                    isReadOnly = uiState.config.readOnlyMode,
                    onDismiss = { shareTargetItemId = null },
                    onCreateLink = { hours, password -> viewModel.createShareLink(currentItem.id, hours, password) },
                    onRevokeLink = { viewModel.revokeShareLink(currentItem.id) },
                    onShareLocalFile = { shareViaAndroidSheet(currentItem) },
                    onConnectServer = { viewModel.openDrawerDestination(DrawerDestination.SERVER_HUB) },
                    onCopiedToast = { viewModel.postMessage("Link copied to clipboard") }
                )
            }
        }

        uiState.versionHistoryItem?.let { item ->
            VersionHistoryDialog(
                fileName = item.name,
                currentVersion = item.remoteVersion,
                versions = uiState.versionHistoryItems,
                isLoading = uiState.isLoadingVersions,
                isReadOnly = uiState.config.readOnlyMode,
                onRestore = { version -> viewModel.restoreFileVersion(version) },
                onDismiss = { viewModel.closeVersionHistory() }
            )
        }

        uiState.conflictItem?.let { item ->
            ConflictResolverDialog(
                item = item,
                onResolve = { choice -> viewModel.resolveConflict(choice) },
                onDismiss = { viewModel.closeConflictResolver() }
            )
        }

        accessTargetItem?.let { item ->
            AccessRolesDialog(
                item = item,
                permissions = resolvedPermissions,
                isReadOnly = uiState.config.readOnlyMode,
                onDismiss = { accessTargetItem = null },
                onAddPermission = { kind, name, role ->
                    scope.launch {
                        viewModel.repository.upsertPermission(item.id, kind, name, name, role)
                        resolvedPermissions = viewModel.repository.resolvePermissionsForNode(item.id)
                    }
                },
                onRemovePermission = { perm ->
                    scope.launch {
                        viewModel.repository.removePermission(item.id, perm.principalKind, perm.principalId)
                        resolvedPermissions = viewModel.repository.resolvePermissionsForNode(item.id)
                    }
                },
                onOpenLinkShare = { shareTargetItemId = item.id }
            )
        }

        commentsTargetItem?.let { item ->
            val comments by viewModel.repository.observeComments(item.id)
                .collectAsStateWithLifecycle(initialValue = emptyList<CommentEntity>())
            CommentsDialog(
                item = item,
                comments = comments,
                isReadOnly = uiState.config.readOnlyMode,
                onDismiss = { commentsTargetItem = null },
                onAddComment = { body ->
                    scope.launch { viewModel.repository.addComment(item.id, body) }
                },
                onDeleteComment = { id ->
                    scope.launch { viewModel.repository.deleteComment(id) }
                }
            )
        }

        activityTargetItem?.let { item ->
            val events by viewModel.repository.observeActivityForNode(item.id)
                .collectAsStateWithLifecycle(initialValue = emptyList<ActivityEventEntity>())
            ActivityTimelineDialog(
                item = item,
                events = events,
                onDismiss = { activityTargetItem = null }
            )
        }

        shortcutTargetItem?.let { target ->
            CreateShortcutDialog(
                target = target,
                folders = uiState.allFolders,
                onDismiss = { shortcutTargetItem = null },
                onCreate = { parentId, name ->
                    shortcutTargetItem = null
                    viewModel.createShortcut(target.id, parentId, name)
                }
            )
        }

        if (showCreateSharedDrive) {
            CreateSharedDriveDialog(
                onDismiss = { showCreateSharedDrive = false },
                onCreate = { name ->
                    showCreateSharedDrive = false
                    viewModel.createSharedDrive(name)
                }
            )
        }


        if (incomingShare != null && !incomingShare.isEmpty) {
            SaveToDriveDialog(
                payload = incomingShare,
                folders = uiState.allFolders,
                sharedDrives = uiState.sharedDrives,
                defaultParentId = uiState.folderStack.lastOrNull()?.id,
                defaultDriveId = null,
                onDismiss = onConsumeIncomingShare,
                onConfirmSave = { title, parentId, driveId ->
                    viewModel.importIncomingShare(
                        uris = incomingShare.uris,
                        sharedText = incomingShare.sharedText,
                        title = title,
                        parentId = parentId,
                        driveId = driveId
                    )
                    onConsumeIncomingShare()
                }
            )
        }
    }
}
