package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.SortOption
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.ui.DrawerDestination
import com.lateinlabs.pocketdrive.ui.DriveTab
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.FilesSubTab
import com.lateinlabs.pocketdrive.ui.HomeSubTab
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import java.io.File

private data class BrowserTransitionKey(
    val folderId: String?,
    val folderDepth: Int,
    val selectedTab: DriveTab,
    val homeSubTab: HomeSubTab,
    val filesSubTab: FilesSubTab,
    val drawerDestination: DrawerDestination?,
    val viewLayout: ViewLayout
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveBrowserContent(
    uiState: DriveUiState,
    onItemClick: (FileItemEntity) -> Unit,
    onItemLongClick: (FileItemEntity) -> Unit,
    onItemMoreClick: (FileItemEntity) -> Unit,
    onCrumbClick: (Int) -> Unit,
    onHomeSubTabChange: (HomeSubTab) -> Unit,
    onFilesSubTabChange: (FilesSubTab) -> Unit,
    onSortChange: (SortOption) -> Unit,
    onUploadMediaClick: () -> Unit,
    onUploadFileClick: () -> Unit,
    onNewFolderClick: () -> Unit,
    onNewNoteClick: () -> Unit,
    onOpenServerHub: () -> Unit,
    onEmptyTrash: () -> Unit,
    onRestoreAllTrash: () -> Unit = {},
    onEmptySpam: () -> Unit = {},
    onRestoreItem: (FileItemEntity) -> Unit,
    onRemoveFromSpam: (FileItemEntity) -> Unit = {},
    onDeleteForever: (FileItemEntity) -> Unit,
    onRefresh: () -> Unit,
    onSyncNow: () -> Unit,
    onDismissError: () -> Unit,
    onFabExpandedChange: (Boolean) -> Unit,
    onEnterSelectMode: () -> Unit = {},
    onRefreshOfflineCache: () -> Unit = {},
    onDismissDownloadProgress: () -> Unit = {},
    onDismissUploadProgress: () -> Unit = {}
) {
    val items = uiState.displayedItems
    val showHomeTabs = uiState.drawerDestination == null &&
        uiState.selectedTab == DriveTab.HOME &&
        !uiState.isSearchActive &&
        uiState.searchQuery.isBlank()
    val showFilesTabs = uiState.drawerDestination == null &&
        uiState.selectedTab == DriveTab.FILES &&
        !uiState.isSearchActive &&
        uiState.searchQuery.isBlank()
    val showBreadcrumbs = showFilesTabs && uiState.filesSubTab == FilesSubTab.MY_DRIVE
    val isActivityFeed = showHomeTabs && uiState.homeSubTab == HomeSubTab.ACTIVITY

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val isAtTop by remember(uiState.config.viewLayout) {
        derivedStateOf {
            if (uiState.config.viewLayout == ViewLayout.GRID) {
                gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset < 40
            } else {
                listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 40
            }
        }
    }
    LaunchedEffect(isAtTop) {
        onFabExpandedChange(isAtTop)
    }

    PullToRefreshBox(
        isRefreshing = uiState.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = uiState.errorBanner != null,
                enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialFast()),
                exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialFast())
            ) {
                uiState.errorBanner?.let { err ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onDismissError(); onSyncNow() }) {
                                Text("Retry")
                            }
                            IconButton(onClick = onDismissError) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss error",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (showHomeTabs) {
                SecondaryTabRow(
                    selectedTabIndex = uiState.homeSubTab.ordinal,
                    containerColor = MaterialTheme.colorScheme.background,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
                ) {
                    HomeSubTab.entries.forEach { subTab ->
                        val selected = uiState.homeSubTab == subTab
                        Tab(
                            selected = selected,
                            onClick = { onHomeSubTabChange(subTab) },
                            text = {
                                Text(
                                    text = subTab.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier.testTag("home_subtab_${subTab.name.lowercase()}")
                        )
                    }
                }
            } else if (showFilesTabs) {
                SecondaryTabRow(
                    selectedTabIndex = uiState.filesSubTab.ordinal,
                    containerColor = MaterialTheme.colorScheme.background,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
                ) {
                    FilesSubTab.entries.forEach { subTab ->
                        val selected = uiState.filesSubTab == subTab
                        Tab(
                            selected = selected,
                            onClick = { onFilesSubTabChange(subTab) },
                            text = {
                                Text(
                                    text = subTab.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            modifier = Modifier.testTag("files_subtab_${subTab.name.lowercase()}")
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = uiState.isRefreshing ||
                    (uiState.pendingSyncCount > 0 && uiState.config.activeMode == StorageMode.SELF_HOSTED)
            ) {
                AnimatedSyncWaveBar(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            BatchTransferProgressBanner(
                progress = uiState.activeUploadProgress,
                onDismiss = onDismissUploadProgress
            )
            BatchTransferProgressBanner(
                progress = uiState.activeDownloadProgress,
                onDismiss = onDismissDownloadProgress
            )

            AnimatedVisibility(
                visible = uiState.drawerDestination == DrawerDestination.TRASH && items.isNotEmpty() && !uiState.config.readOnlyMode,
                enter = expandVertically(DriveMotion.expressiveIntSize()) + fadeIn(DriveMotion.expressiveEffectsFast()),
                exit = shrinkVertically(DriveMotion.intSizeSpring()) + fadeOut(DriveMotion.expressiveEffectsFast())
            ) {
                val retentionDays = uiState.config.trashRetentionDays.coerceIn(1, 365)
                val nowMs = System.currentTimeMillis()
                val totalTrashBytes = remember(items) {
                    items.filter { !it.isFolder }.sumOf { it.sizeBytes }
                }
                val expiringSoonCount = remember(items, retentionDays) {
                    items.count { item ->
                        val elapsedDays = ((nowMs - (item.trashedAt ?: item.updatedAt)).coerceAtLeast(0L)) / 86_400_000L
                        (retentionDays.toLong() - elapsedDays).coerceAtLeast(0L) <= 3L
                    }
                }
                val selectedInTrash = remember(items, uiState.selectedIds) {
                    items.filter { it.id in uiState.selectedIds }
                }
                val selectedTrashBytes = remember(selectedInTrash) {
                    selectedInTrash.filter { !it.isFolder }.sumOf { it.sizeBytes }
                }
                TrashHeaderBanner(
                    itemCount = items.size,
                    totalBytes = totalTrashBytes,
                    expiringSoonCount = expiringSoonCount,
                    retentionDays = retentionDays,
                    isSelectionMode = uiState.isSelectionMode,
                    selectedCount = selectedInTrash.size,
                    selectedBytes = selectedTrashBytes,
                    onRestoreAll = onRestoreAllTrash,
                    onEmptyTrash = onEmptyTrash
                )
            }
            AnimatedVisibility(
                visible = uiState.drawerDestination == DrawerDestination.SPAM && items.isNotEmpty() && !uiState.config.readOnlyMode,
                enter = expandVertically(DriveMotion.expressiveIntSize()) + fadeIn(DriveMotion.expressiveEffectsFast()),
                exit = shrinkVertically(DriveMotion.intSizeSpring()) + fadeOut(DriveMotion.expressiveEffectsFast())
            ) {
                SpamHeaderBanner(onEmptySpam = onEmptySpam)
            }
            val isOfflineView = uiState.drawerDestination == DrawerDestination.OFFLINE ||
                (uiState.drawerDestination == null && uiState.selectedTab == DriveTab.FILES && uiState.filesSubTab == FilesSubTab.OFFLINE)
            AnimatedVisibility(
                visible = isOfflineView,
                enter = expandVertically(DriveMotion.expressiveIntSize()) + fadeIn(DriveMotion.expressiveEffectsFast()),
                exit = shrinkVertically(DriveMotion.intSizeSpring()) + fadeOut(DriveMotion.expressiveEffectsFast())
            ) {
                OfflineCacheStatusBanner(
                    summary = uiState.offlineCacheSummary,
                    isOnline = uiState.networkStatus.isConnected,
                    showRefreshButton = uiState.config.activeMode == StorageMode.SELF_HOSTED,
                    onRefreshClick = onRefreshOfflineCache
                )
            }

            AnimatedVisibility(
                visible = showBreadcrumbs,
                enter = expandVertically(DriveMotion.expressiveIntSize()) + fadeIn(DriveMotion.expressiveEffectsFast()),
                exit = shrinkVertically(DriveMotion.intSizeSpring()) + fadeOut(DriveMotion.expressiveEffectsFast())
            ) {
                FolderBreadcrumbBar(
                    crumbs = uiState.folderStack.map { it.name },
                    onCrumbClick = onCrumbClick
                )
            }

            SortHeaderRow(
                title = when {
                    uiState.isSearchActive || uiState.searchQuery.isNotBlank() ->
                        "Search results (${items.size})"
                    uiState.drawerDestination != null -> uiState.drawerDestination.label
                    uiState.selectedTab == DriveTab.HOME ->
                        if (uiState.homeSubTab == HomeSubTab.ACTIVITY) "Recent activity" else "Files"
                    uiState.selectedTab == DriveTab.STARRED -> "Starred"
                    uiState.selectedTab == DriveTab.SHARED -> "Shared links"
                    uiState.filesSubTab == FilesSubTab.OFFLINE -> "Available offline"
                    else -> uiState.folderStack.lastOrNull()?.name ?: "My Drive"
                },
                sortOption = uiState.config.sortOption,
                onSortChange = onSortChange,
                showSelectButton = items.isNotEmpty() && !uiState.isSelectionMode,
                onSelectModeClick = onEnterSelectMode
            )

            val browserTransitionState = BrowserTransitionKey(
                folderId = uiState.folderStack.lastOrNull()?.id,
                folderDepth = uiState.folderStack.size,
                selectedTab = uiState.selectedTab,
                homeSubTab = uiState.homeSubTab,
                filesSubTab = uiState.filesSubTab,
                drawerDestination = uiState.drawerDestination,
                viewLayout = uiState.config.viewLayout
            )

            AnimatedContent(
                targetState = browserTransitionState,
                transitionSpec = {
                    when {
                        initialState.selectedTab != targetState.selectedTab ->
                            DriveMotion.sharedAxisX(forward = targetState.selectedTab.ordinal > initialState.selectedTab.ordinal)
                        initialState.drawerDestination != targetState.drawerDestination ->
                            DriveMotion.fadeThrough()
                        initialState.folderDepth != targetState.folderDepth ->
                            DriveMotion.sharedAxisX(forward = targetState.folderDepth > initialState.folderDepth)
                        initialState.homeSubTab != targetState.homeSubTab ->
                            DriveMotion.sharedAxisX(forward = targetState.homeSubTab.ordinal > initialState.homeSubTab.ordinal)
                        initialState.filesSubTab != targetState.filesSubTab ->
                            DriveMotion.sharedAxisX(forward = targetState.filesSubTab.ordinal > initialState.filesSubTab.ordinal)
                        initialState.viewLayout != targetState.viewLayout ->
                            DriveMotion.fadeThrough()
                        else ->
                            fadeIn(DriveMotion.expressiveEffectsFast()) togetherWith fadeOut(DriveMotion.expressiveEffectsFast())
                    }
                },
                label = "drive_content_transition"
            ) { animState ->
                if (items.isEmpty() && uiState.isRefreshing) {
                    if (animState.viewLayout == ViewLayout.GRID) {
                        DriveGridSkeleton(count = 6)
                    } else {
                        DriveListSkeleton(count = 6)
                    }
                } else if (items.isEmpty()) {
                    DriveEmptyState(
                        uiState = uiState,
                        onUploadMediaClick = onUploadMediaClick,
                        onUploadFileClick = onUploadFileClick,
                        onNewFolderClick = onNewFolderClick,
                        onNewNoteClick = onNewNoteClick
                    )
                } else if (isActivityFeed) {
                    // Authentic Google Drive Activity feed cards
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(items, key = { "act_${it.id}" }) { item ->
                            DriveActivityFeedCard(
                                item = item,
                                isSelected = item.id in uiState.selectedIds,
                                isSelectionMode = uiState.isSelectionMode,
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongClick(item) },
                                onMoreClick = { onItemMoreClick(item) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DriveMotion.expressiveEffectsFast(),
                                    placementSpec = DriveMotion.expressiveIntOffset(),
                                    fadeOutSpec = DriveMotion.expressiveEffectsFast()
                                )
                            )
                        }
                    }
                } else if (animState.viewLayout == ViewLayout.GRID) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (showHomeTabs &&
                            uiState.homeSubTab == HomeSubTab.SUGGESTED &&
                            uiState.suggestedItems.isNotEmpty()
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                SuggestedCarouselSection(
                                    suggested = uiState.suggestedItems,
                                    selectedIds = uiState.selectedIds,
                                    isSelectionMode = uiState.isSelectionMode,
                                    onItemClick = onItemClick,
                                    onItemLongClick = onItemLongClick,
                                    onItemMoreClick = onItemMoreClick
                                )
                            }
                        }

                        items(items, key = { it.id }) { item ->
                            val isSelected = item.id in uiState.selectedIds
                            val activeItemProgress = uiState.activeDownloadProgress?.itemProgress?.get(item.id)
                                ?.takeIf { uiState.activeDownloadProgress.phase == com.lateinlabs.pocketdrive.ui.TransferPhase.ACTIVE }
                            DriveGridCard(
                                item = item,
                                isSelected = isSelected,
                                isSelectionMode = uiState.isSelectionMode,
                                isTrashView = uiState.drawerDestination == DrawerDestination.TRASH,
                                retentionDays = uiState.config.trashRetentionDays,
                                transferProgress = activeItemProgress,
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongClick(item) },
                                onMoreClick = { onItemMoreClick(item) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DriveMotion.expressiveEffectsFast(),
                                    placementSpec = DriveMotion.expressiveIntOffset(),
                                    fadeOutSpec = DriveMotion.expressiveEffectsFast()
                                )
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 104.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (showHomeTabs &&
                            uiState.homeSubTab == HomeSubTab.SUGGESTED &&
                            uiState.suggestedItems.isNotEmpty()
                        ) {
                            item {
                                SuggestedCarouselSection(
                                    suggested = uiState.suggestedItems,
                                    selectedIds = uiState.selectedIds,
                                    isSelectionMode = uiState.isSelectionMode,
                                    onItemClick = onItemClick,
                                    onItemLongClick = onItemLongClick,
                                    onItemMoreClick = onItemMoreClick
                                )
                            }
                        }

                        items(items, key = { it.id }) { item ->
                            val isSelected = item.id in uiState.selectedIds
                            val downloadFraction = uiState.activeDownloadProgress?.itemProgress?.get(item.id)
                                ?.takeIf { uiState.activeDownloadProgress.phase == com.lateinlabs.pocketdrive.ui.TransferPhase.ACTIVE }
                            val transferLabel = when {
                                downloadFraction != null -> "Downloading"
                                !item.isFolder && item.syncStatus == SyncStatus.PENDING_UPLOAD.name -> "Queued to upload"
                                else -> null
                            }
                            DriveListItemRow(
                                item = item,
                                isSelected = isSelected,
                                isSelectionMode = uiState.isSelectionMode,
                                isTrashView = uiState.drawerDestination == DrawerDestination.TRASH,
                                isSpamView = uiState.drawerDestination == DrawerDestination.SPAM,
                                isReadOnly = uiState.config.readOnlyMode,
                                showActivitySubtitle = isActivityFeed,
                                retentionDays = uiState.config.trashRetentionDays,
                                cacheEntry = uiState.offlineCacheMap[item.id],
                                transferProgress = downloadFraction,
                                transferLabel = transferLabel,
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongClick(item) },
                                onMoreClick = { onItemMoreClick(item) },
                                onRestore = {
                                    if (uiState.drawerDestination == DrawerDestination.SPAM) {
                                        onRemoveFromSpam(item)
                                    } else {
                                        onRestoreItem(item)
                                    }
                                },
                                onDeleteForever = { onDeleteForever(item) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = DriveMotion.expressiveEffectsFast(),
                                    placementSpec = DriveMotion.expressiveIntOffset(),
                                    fadeOutSpec = DriveMotion.expressiveEffectsFast()
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
