package com.example.ui.components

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
import com.example.R
import com.example.data.local.FileItemEntity
import com.example.data.local.SortOption
import com.example.data.local.StorageMode
import com.example.data.local.SyncStatus
import com.example.data.local.ViewLayout
import com.example.ui.DrawerDestination
import com.example.ui.DriveTab
import com.example.ui.DriveUiState
import com.example.ui.FilesSubTab
import com.example.ui.HomeSubTab
import com.example.ui.theme.DriveMotion
import com.example.ui.theme.LocalDriveColors
import java.io.File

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
    onEmptySpam: () -> Unit = {},
    onRestoreItem: (FileItemEntity) -> Unit,
    onRemoveFromSpam: (FileItemEntity) -> Unit = {},
    onDeleteForever: (FileItemEntity) -> Unit,
    onRefresh: () -> Unit,
    onSyncNow: () -> Unit,
    onDismissError: () -> Unit,
    onFabExpandedChange: (Boolean) -> Unit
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

            if (uiState.drawerDestination == DrawerDestination.TRASH && items.isNotEmpty() && !uiState.config.readOnlyMode) {
                TrashHeaderBanner(onEmptyTrash = onEmptyTrash)
            }
            if (uiState.drawerDestination == DrawerDestination.SPAM && items.isNotEmpty() && !uiState.config.readOnlyMode) {
                SpamHeaderBanner(onEmptySpam = onEmptySpam)
            }

            if (showBreadcrumbs) {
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
                onSortChange = onSortChange
            )

            AnimatedContent(
                targetState = Triple(
                    uiState.folderStack.lastOrNull()?.id,
                    uiState.selectedTab to uiState.homeSubTab,
                    uiState.drawerDestination
                ),
                transitionSpec = {
                    fadeIn(DriveMotion.effectsDefault()) togetherWith fadeOut(DriveMotion.effectsDefault())
                },
                label = "drive_content_transition"
            ) { _ ->
                if (items.isEmpty() && uiState.isRefreshing) {
                    if (uiState.config.viewLayout == ViewLayout.GRID) {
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
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongClick(item) },
                                onMoreClick = { onItemMoreClick(item) },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                } else if (uiState.config.viewLayout == ViewLayout.GRID) {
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
                                    onItemClick = onItemClick,
                                    onItemMoreClick = onItemMoreClick
                                )
                            }
                        }

                        items(items, key = { it.id }) { item ->
                            val isSelected = item.id in uiState.selectedIds
                            DriveGridCard(
                                item = item,
                                isSelected = isSelected,
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongClick(item) },
                                onMoreClick = { onItemMoreClick(item) },
                                modifier = Modifier.animateItem()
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
                                    onItemClick = onItemClick,
                                    onItemMoreClick = onItemMoreClick
                                )
                            }
                        }

                        items(items, key = { it.id }) { item ->
                            val isSelected = item.id in uiState.selectedIds
                            DriveListItemRow(
                                item = item,
                                isSelected = isSelected,
                                isTrashView = uiState.drawerDestination == DrawerDestination.TRASH,
                                isSpamView = uiState.drawerDestination == DrawerDestination.SPAM,
                                isReadOnly = uiState.config.readOnlyMode,
                                showActivitySubtitle = isActivityFeed,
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
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashHeaderBanner(onEmptyTrash: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Files in Trash are automatically deleted after 30 days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onEmptyTrash,
                modifier = Modifier.testTag("empty_trash_button")
            ) {
                Text("Empty Trash", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SpamHeaderBanner(onEmptySpam: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Report,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Files in Spam are automatically deleted after 30 days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onEmptySpam,
                modifier = Modifier.testTag("empty_spam_button")
            ) {
                Text("Empty Spam", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FolderBreadcrumbBar(
    crumbs: List<String>,
    onCrumbClick: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        crumbs.forEachIndexed { index, name ->
            val isLast = index == crumbs.lastIndex
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isLast) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onCrumbClick(index) }
                    .testTag("crumb_$index")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    if (index == 0) {
                        Icon(
                            imageVector = Icons.Filled.Home,
                            contentDescription = null,
                            tint = if (isLast) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isLast) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!isLast) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SortHeaderRow(
    title: String,
    sortOption: SortOption,
    onSortChange: (SortOption) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Box {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { menuExpanded = true }
                    .testTag("sort_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sortOption.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.ArrowDownward,
                        contentDescription = "Sort options",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                SortOption.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            menuExpanded = false
                            onSortChange(option)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestedCarouselSection(
    suggested: List<FileItemEntity>,
    onItemClick: (FileItemEntity) -> Unit,
    onItemMoreClick: (FileItemEntity) -> Unit
) {
    Column(modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)) {
        Text(
            text = "Suggested",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(suggested, key = { "sug_${it.id}" }) { item ->
                val visual = rememberFileVisualStyle(item)
                val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
                    it.exists() && item.mimeType.startsWith("image/")
                }

                Card(
                    modifier = Modifier
                        .width(184.dp)
                        .clickable { onItemClick(item) }
                        .testTag("suggested_card_${item.id}"),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(106.dp)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (cachedImg != null) MaterialTheme.colorScheme.surfaceContainerLowest
                                    else visual.containerTint.copy(alpha = 0.55f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (cachedImg != null) {
                                AsyncImage(
                                    model = cachedImg,
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                FilePreviewPlaceholderGraphic(item = item)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 2.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DriveFileTypeBadge(item = item, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "You modified · ${formatRelativeDate(item.updatedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onItemMoreClick(item) }) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "More actions",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilePreviewPlaceholderGraphic(item: FileItemEntity) {
    val visual = rememberFileVisualStyle(item)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        DriveFileTypeBadge(item = item, size = 34.dp)
        if (!item.isFolder) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(visual.tint.copy(alpha = 0.28f))
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.48f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(visual.tint.copy(alpha = 0.18f))
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveActivityFeedCard(
    item: FileItemEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val driveColors = LocalDriveColors.current
    val visual = rememberFileVisualStyle(item)
    val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
        it.exists() && item.mimeType.startsWith("image/")
    }
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = DriveMotion.effectsDefault(),
        label = "activity_card_color"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(22.dp))
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("activity_card_${item.id}"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(visual.containerTint),
                    contentAlignment = Alignment.Center
                ) {
                    DriveFileTypeBadge(item = item, size = 20.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (item.isFolder) "Folder" else "${formatBytes(item.sizeBytes)} · ${item.mimeType}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More actions for ${item.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (cachedImg != null) {
                AsyncImage(
                    model = cachedImg,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Text(
                    text = "You modified · ${formatRelativeDate(item.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (item.isStarred) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Starred",
                        tint = driveColors.starAmber,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (item.isOfflinePinned) {
                    Icon(
                        imageVector = Icons.Filled.OfflinePin,
                        contentDescription = "Available offline",
                        tint = driveColors.sheetGreen,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (item.shareToken != null) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Shared link active",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveListItemRow(
    item: FileItemEntity,
    isSelected: Boolean,
    isTrashView: Boolean,
    isSpamView: Boolean = false,
    isReadOnly: Boolean,
    showActivitySubtitle: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    modifier: Modifier = Modifier
) {
    val driveColors = LocalDriveColors.current
    val visual = rememberFileVisualStyle(item)
    val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
        it.exists() && item.mimeType.startsWith("image/")
    }
    val rowBg by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.background,
        animationSpec = DriveMotion.effectsDefault(),
        label = "row_selection_bg"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(rowBg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("file_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (cachedImg != null) MaterialTheme.colorScheme.surfaceContainerLowest else visual.containerTint),
            contentAlignment = Alignment.Center
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else if (cachedImg != null) {
                AsyncImage(
                    model = cachedImg,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                DriveFileTypeBadge(item = item, size = 24.dp)
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isStarred) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Starred",
                        tint = driveColors.starAmber,
                        modifier = Modifier.size(14.dp)
                    )
                }
                if (item.shareToken != null) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = "Shared link active",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.isOfflinePinned && !item.isFolder) {
                    Icon(
                        imageVector = Icons.Filled.OfflinePin,
                        contentDescription = "Available offline",
                        tint = driveColors.sheetGreen,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                if (item.syncStatus == SyncStatus.CONFLICT.name) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = "Sync conflict",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                } else if (item.syncStatus != SyncStatus.SYNCED.name) {
                    Icon(
                        imageVector = Icons.Filled.Sync,
                        contentDescription = "Pending sync",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                val metaText = when {
                    showActivitySubtitle -> "You modified · ${formatRelativeDate(item.updatedAt)}"
                    item.isFolder -> "Folder · ${formatRelativeDate(item.updatedAt)}"
                    else -> "${formatBytes(item.sizeBytes)} · ${formatRelativeDate(item.updatedAt)}"
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if ((isTrashView || isSpamView) && !isReadOnly) {
            IconButton(onClick = onRestore, modifier = Modifier.minimumInteractiveComponentSize()) {
                Icon(
                    Icons.Filled.RestoreFromTrash,
                    contentDescription = if (isSpamView) "Not spam" else "Restore"
                )
            }
            IconButton(onClick = onDeleteForever, modifier = Modifier.minimumInteractiveComponentSize()) {
                Icon(
                    Icons.Filled.DeleteForever,
                    contentDescription = "Delete forever",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        } else if (!isTrashView && !isSpamView) {
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("more_button_${item.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "More actions for ${item.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DriveGridCard(
    item: FileItemEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val driveColors = LocalDriveColors.current
    val visual = rememberFileVisualStyle(item)
    val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
        it.exists() && item.mimeType.startsWith("image/")
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(22.dp))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("file_grid_${item.id}"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.32f)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (cachedImg != null) MaterialTheme.colorScheme.surfaceContainerLowest
                        else visual.containerTint.copy(alpha = 0.55f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (cachedImg != null) {
                    AsyncImage(
                        model = cachedImg,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    FilePreviewPlaceholderGraphic(item = item)
                }

                if (isSelected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(22.dp)
                    )
                } else if (item.isStarred) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = "Starred",
                            tint = driveColors.starAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DriveFileTypeBadge(item = item, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (item.isFolder) "Folder" else formatBytes(item.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                IconButton(onClick = onMoreClick) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More actions",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveEmptyState(
    uiState: DriveUiState,
    onUploadMediaClick: () -> Unit,
    onUploadFileClick: () -> Unit,
    onNewFolderClick: () -> Unit,
    onNewNoteClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_drive_1797331968162),
            contentDescription = "Empty Drive illustration",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(175.dp)
                .clip(RoundedCornerShape(24.dp))
        )

        Spacer(Modifier.height(18.dp))

        val (headline, subcopy) = when {
            uiState.searchQuery.isNotBlank() ->
                "No matching files" to "Try a different keyword or clear your file-type filter."
            uiState.drawerDestination == DrawerDestination.SPAM ->
                "No spam files" to "Files you mark as spam are isolated here so they stay out of your Drive."
            uiState.drawerDestination == DrawerDestination.TRASH ->
                "Trash is empty" to "Items you delete will show up here until removed permanently."
            uiState.drawerDestination == DrawerDestination.OFFLINE || uiState.filesSubTab == FilesSubTab.OFFLINE ->
                "No offline files yet" to "Pin any file from its menu to access it without a connection."
            uiState.selectedTab == DriveTab.STARRED ->
                "No starred files" to "Star important documents and folders to find them fast."
            uiState.selectedTab == DriveTab.SHARED ->
                "No active share links" to "Create a public link on any file or folder to share it with guests."
            else ->
                "Your Drive is empty" to "Upload photos or files, create folders, or write a quick note."
        }

        Text(
            text = headline,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subcopy,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (!uiState.config.readOnlyMode &&
            uiState.drawerDestination == null &&
            (uiState.selectedTab == DriveTab.HOME || uiState.selectedTab == DriveTab.FILES) &&
            uiState.searchQuery.isBlank()
        ) {
            Spacer(Modifier.height(20.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilledTonalButton(
                    onClick = onUploadMediaClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_upload_media_btn")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Photos")
                }
                FilledTonalButton(
                    onClick = onUploadFileClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_upload_file_btn")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Files")
                }
                OutlinedButton(
                    onClick = onNewFolderClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_new_folder_btn")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Folder")
                }
                OutlinedButton(
                    onClick = onNewNoteClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_new_note_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Note")
                }
            }
        }
    }
}
