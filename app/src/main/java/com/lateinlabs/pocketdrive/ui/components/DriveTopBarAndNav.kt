package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncState
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.ui.DrawerDestination
import com.lateinlabs.pocketdrive.ui.DriveTab
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.MimeFilter
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.LocalAppStrings

@Composable
fun DriveTopSearchBar(
    uiState: DriveUiState,
    showInlineBatchActions: Boolean = false,
    onMenuClick: () -> Unit,
    onBackClick: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    onFilterSelect: (MimeFilter) -> Unit,
    onToggleLayout: () -> Unit,
    onAccountClick: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onBatchDownload: () -> Unit = {},
    onBatchStar: () -> Unit,
    onBatchMove: () -> Unit,
    onBatchTrash: () -> Unit,
    onBatchRestore: () -> Unit = {},
    onBatchDeleteForever: () -> Unit = {},
    onGrpcBadgeClick: () -> Unit = onAccountClick
) {
    val strings = LocalAppStrings.current
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    val isReadOnly = uiState.config.readOnlyMode
    val showBack = uiState.isSearchActive || uiState.drawerDestination != null
    val isSelectionMode = uiState.isSelectionMode
    val isTrashOrSpam = uiState.drawerDestination == DrawerDestination.TRASH ||
        uiState.drawerDestination == DrawerDestination.SPAM
    val isSpamView = uiState.drawerDestination == DrawerDestination.SPAM
    val selectedItems = uiState.displayedItems.filter { it.id in uiState.selectedIds }
    val hasSelection = uiState.selectedIds.isNotEmpty()
    val hasDownloadableFiles = selectedItems.any { !it.isFolder }
    val allSelectedStarred = selectedItems.isNotEmpty() && selectedItems.all { it.isStarred }
    val allDisplayedSelected = uiState.displayedItems.isNotEmpty() &&
        uiState.selectedIds.containsAll(uiState.displayedItems.map { it.id })

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        AnimatedContent(
            targetState = isSelectionMode,
            transitionSpec = {
                (fadeIn(DriveMotion.effectsDefault()) + scaleIn(
                    initialScale = 0.96f,
                    animationSpec = DriveMotion.spatialFast()
                )) togetherWith (fadeOut(DriveMotion.effectsDefault()) + scaleOut(
                    targetScale = 0.96f,
                    animationSpec = DriveMotion.spatialFast()
                ))
            },
            label = "top_bar_selection_morph"
        ) { selecting ->
            if (selecting) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("selection_top_bar"),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onClearSelection,
                            modifier = Modifier.testTag("selection_bar_close")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear selection",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        AnimatedContent(
                            targetState = uiState.selectedIds.size,
                            transitionSpec = {
                                (slideInVertically(DriveMotion.bouncyIntOffset()) { if (targetState > initialState) it / 2 else -it / 2 } +
                                    fadeIn(DriveMotion.effectsDefault())) togetherWith
                                    (slideOutVertically(DriveMotion.spatialFast()) { if (targetState > initialState) -it / 2 else it / 2 } +
                                        fadeOut(DriveMotion.effectsDefault()))
                            },
                            label = "selection_count_roll",
                            modifier = Modifier.weight(1f)
                        ) { count ->
                            Text(
                                text = if (count > 0) "$count selected" else "Select items",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onSelectAll,
                            enabled = uiState.displayedItems.isNotEmpty(),
                            modifier = Modifier.testTag("selection_bar_select_all")
                        ) {
                            Icon(
                                imageVector = if (allDisplayedSelected) Icons.Filled.Deselect else Icons.Filled.SelectAll,
                                contentDescription = if (allDisplayedSelected) "Deselect all" else "Select all",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        if (showInlineBatchActions) {
                            if (isTrashOrSpam) {
                                if (!isReadOnly) {
                                    IconButton(
                                        onClick = onBatchRestore,
                                        enabled = hasSelection,
                                        modifier = Modifier.testTag("batch_restore_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.RestoreFromTrash,
                                            contentDescription = if (isSpamView) "Not spam" else "Restore selected",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    IconButton(
                                        onClick = onBatchDeleteForever,
                                        enabled = hasSelection,
                                        modifier = Modifier.testTag("batch_delete_forever_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteForever,
                                            contentDescription = "Delete selected forever",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            } else {
                                IconButton(
                                    onClick = onBatchDownload,
                                    enabled = hasDownloadableFiles && !uiState.isBatchDownloading,
                                    modifier = Modifier.testTag("batch_download_button")
                                ) {
                                    if (uiState.isBatchDownloading) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Download,
                                            contentDescription = "Download selected",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                if (!isReadOnly) {
                                    IconButton(
                                        onClick = onBatchStar,
                                        enabled = hasSelection,
                                        modifier = Modifier.testTag("batch_star_button")
                                    ) {
                                        Icon(
                                            imageVector = if (allSelectedStarred) Icons.Outlined.StarBorder else Icons.Filled.Star,
                                            contentDescription = if (allSelectedStarred) "Unstar selected" else "Star selected",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    IconButton(
                                        onClick = onBatchMove,
                                        enabled = hasSelection,
                                        modifier = Modifier.testTag("batch_move_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                            contentDescription = "Move selected",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    IconButton(
                                        onClick = onBatchTrash,
                                        enabled = hasSelection,
                                        modifier = Modifier.testTag("batch_delete_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Move selected to trash",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 2.dp,
                    shadowElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { if (showBack) onBackClick() else onMenuClick() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("top_menu_or_back_button")
                        ) {
                            AnimatedContent(
                                targetState = showBack,
                                transitionSpec = {
                                    fadeIn(DriveMotion.effectsDefault()) togetherWith fadeOut(DriveMotion.effectsDefault())
                                },
                                label = "menu_back_morph"
                            ) { back ->
                                Icon(
                                    imageVector = if (back) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Menu,
                                    contentDescription = if (back) "Navigate back" else "Open navigation drawer",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSearchFocusChange(true) }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (uiState.searchQuery.isEmpty()) {
                                Text(
                                    text = if (uiState.drawerDestination != null) {
                                        when (uiState.drawerDestination) {
                                            DrawerDestination.RECENT -> strings.drawerRecent
                                            DrawerDestination.OFFLINE -> strings.drawerOffline
                                            DrawerDestination.SPAM -> strings.drawerSpam
                                            DrawerDestination.TRASH -> strings.drawerTrash
                                            DrawerDestination.STORAGE -> strings.drawerStorage
                                            DrawerDestination.SETTINGS -> strings.drawerSettings
                                            else -> uiState.drawerDestination.label
                                        }
                                    } else {
                                        strings.searchInDrive
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (uiState.drawerDestination != null) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (uiState.drawerDestination != null) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = uiState.searchQuery,
                                onValueChange = {
                                    onSearchFocusChange(true)
                                    onSearchQueryChange(it)
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_input")
                            )
                        }

                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.testTag("clear_search_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else if (uiState.drawerDestination == null) {
                            IconButton(
                                onClick = onToggleLayout,
                                modifier = Modifier.testTag("toggle_layout_button")
                            ) {
                                Icon(
                                    imageVector = if (uiState.config.viewLayout == ViewLayout.LIST) {
                                        Icons.Filled.GridView
                                    } else {
                                        Icons.AutoMirrored.Filled.ViewList
                                    },
                                    contentDescription = "Toggle grid or list view",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (isSelfHosted && uiState.searchQuery.isEmpty()) {
                            val grpcState = uiState.grpcStatus.state
                            val isLive = grpcState == GrpcSyncState.STREAMING || grpcState == GrpcSyncState.CONNECTED
                            val dotColor = when (grpcState) {
                                GrpcSyncState.STREAMING -> MaterialTheme.colorScheme.primary
                                GrpcSyncState.CONNECTED -> MaterialTheme.colorScheme.tertiary
                                GrpcSyncState.ERROR -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.secondary
                            }
                            val pulse by rememberInfiniteTransition(label = "top_grpc_pulse").animateFloat(
                                initialValue = 1f,
                                targetValue = if (isLive) 1.35f else 1f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(durationMillis = if (grpcState == GrpcSyncState.STREAMING) 850 else 1600),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "top_grpc_dot_scale"
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isLive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onGrpcBadgeClick)
                                    .testTag("app_grpc_status_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .graphicsLayer {
                                                scaleX = pulse
                                                scaleY = pulse
                                            }
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = if (uiState.grpcStatus.latencyMs > 0L && isLive) {
                                            "Live ${uiState.grpcStatus.latencyMs}ms"
                                        } else {
                                            "Live"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isLive) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(2.dp))

                        DriveGoogleRingAvatar(
                            initial = uiState.config.username.firstOrNull()?.uppercase() ?: "L",
                            isSelfHosted = isSelfHosted,
                            hasPendingSync = uiState.pendingSyncCount > 0,
                            size = 38.dp,
                            onClick = onAccountClick,
                            testTag = "account_hub_button"
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !isSelectionMode && (uiState.isSearchActive || uiState.searchQuery.isNotEmpty()),
            enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialFast()),
            exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialFast())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MimeFilter.entries.forEach { filter ->
                    val filterIcon = when (filter) {
                        MimeFilter.ALL -> Icons.Filled.Apps
                        MimeFilter.FOLDERS -> Icons.Filled.Folder
                        MimeFilter.PDFS -> Icons.Filled.PictureAsPdf
                        MimeFilter.IMAGES -> Icons.Filled.Image
                        MimeFilter.VIDEOS -> Icons.Filled.VideoFile
                        MimeFilter.AUDIO -> Icons.Filled.AudioFile
                        MimeFilter.DOCS -> Icons.Filled.Description
                        MimeFilter.STARRED -> Icons.Filled.Star
                        MimeFilter.SHARED -> Icons.Filled.People
                        MimeFilter.OFFLINE -> Icons.Filled.OfflinePin
                    }
                    FilterChip(
                        selected = uiState.selectedMimeFilter == filter,
                        onClick = { onFilterSelect(filter) },
                        label = { Text(filter.label) },
                        leadingIcon = {
                            val iconScale by animateFloatAsState(
                                targetValue = if (uiState.selectedMimeFilter == filter) 1.15f else 1f,
                                animationSpec = DriveMotion.bouncySpring(),
                                label = "filter_chip_icon_scale"
                            )
                            Icon(
                                imageVector = filterIcon,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
fun DriveBottomNavigationBar(
    selectedTab: DriveTab,
    hasDrawerOverride: Boolean,
    pendingSyncCount: Int,
    onSelectTab: (DriveTab) -> Unit
) {
    val strings = LocalAppStrings.current
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        DriveTab.entries.forEach { tab ->
            val selected = !hasDrawerOverride && selectedTab == tab
            val tabLabel = when (tab) {
                DriveTab.HOME -> strings.navHome
                DriveTab.STARRED -> strings.navStarred
                DriveTab.SHARED -> strings.navShared
                DriveTab.FILES -> strings.navFiles
            }
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                icon = {
                    val tabIconScale by animateFloatAsState(
                        targetValue = if (selected) 1.14f else 1f,
                        animationSpec = DriveMotion.bouncySpring(),
                        label = "bottom_nav_icon_pop"
                    )
                    val icon = when (tab) {
                        DriveTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                        DriveTab.STARRED -> if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder
                        DriveTab.SHARED -> if (selected) Icons.Filled.People else Icons.Outlined.People
                        DriveTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
                    }
                    Box(
                        modifier = Modifier.graphicsLayer {
                            scaleX = tabIconScale
                            scaleY = tabIconScale
                        }
                    ) {
                        if (tab == DriveTab.FILES && pendingSyncCount > 0) {
                            BadgedBox(badge = { Badge { Text("$pendingSyncCount") } }) {
                                Icon(icon, contentDescription = tabLabel)
                            }
                        } else {
                            Icon(icon, contentDescription = tabLabel)
                        }
                    }
                },
                label = {
                    Text(
                        text = tabLabel,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                },
                modifier = Modifier.testTag("bottom_nav_${tab.name.lowercase()}")
            )
        }
    }
}

@Composable
fun DriveSelectionActionBar(
    uiState: DriveUiState,
    onBatchDownload: () -> Unit,
    onBatchMove: () -> Unit,
    onBatchStar: () -> Unit,
    onBatchTrash: () -> Unit,
    onBatchRestore: () -> Unit,
    onBatchDeleteForever: () -> Unit
) {
    val isReadOnly = uiState.config.readOnlyMode
    val isTrashOrSpam = uiState.drawerDestination == DrawerDestination.TRASH ||
        uiState.drawerDestination == DrawerDestination.SPAM
    val isSpamView = uiState.drawerDestination == DrawerDestination.SPAM
    val selectedItems = uiState.displayedItems.filter { it.id in uiState.selectedIds }
    val hasSelection = uiState.selectedIds.isNotEmpty()
    val hasDownloadableFiles = selectedItems.any { !it.isFolder }
    val allSelectedStarred = selectedItems.isNotEmpty() && selectedItems.all { it.isStarred }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("selection_action_bar")
    ) {
        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isTrashOrSpam) {
                    if (!isReadOnly) {
                        SelectionBarActionButton(
                            label = if (isSpamView) "Not spam" else "Restore",
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.RestoreFromTrash,
                                    contentDescription = if (isSpamView) "Not spam" else "Restore selected",
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            enabled = hasSelection,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onBatchRestore,
                            testTag = "batch_restore_button",
                            modifier = Modifier.weight(1f)
                        )
                        SelectionBarActionButton(
                            label = "Delete forever",
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.DeleteForever,
                                    contentDescription = "Delete selected forever",
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            enabled = hasSelection,
                            tint = MaterialTheme.colorScheme.error,
                            onClick = onBatchDeleteForever,
                            testTag = "batch_delete_forever_button",
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    SelectionBarActionButton(
                        label = if (uiState.isBatchDownloading) "Saving…" else "Download",
                        icon = {
                            if (uiState.isBatchDownloading) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = "Download selected",
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        enabled = hasDownloadableFiles && !uiState.isBatchDownloading,
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onBatchDownload,
                        testTag = "batch_download_button",
                        modifier = Modifier.weight(1f)
                    )
                    if (!isReadOnly) {
                        SelectionBarActionButton(
                            label = "Move",
                            icon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                    contentDescription = "Move selected",
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            enabled = hasSelection,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onBatchMove,
                            testTag = "batch_move_button",
                            modifier = Modifier.weight(1f)
                        )
                        SelectionBarActionButton(
                            label = if (allSelectedStarred) "Unstar" else "Star",
                            icon = {
                                Icon(
                                    imageVector = if (allSelectedStarred) Icons.Outlined.StarBorder else Icons.Filled.Star,
                                    contentDescription = if (allSelectedStarred) "Unstar selected" else "Star selected",
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            enabled = hasSelection,
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = onBatchStar,
                            testTag = "batch_star_button",
                            modifier = Modifier.weight(1f)
                        )
                        SelectionBarActionButton(
                            label = "Delete",
                            icon = {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Move selected to trash",
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            enabled = hasSelection,
                            tint = MaterialTheme.colorScheme.error,
                            onClick = onBatchTrash,
                            testTag = "batch_delete_button",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionBarActionButton(
    label: String,
    icon: @Composable () -> Unit,
    enabled: Boolean,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val contentColor = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    val interactionSource = androidx.compose.runtime.remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = DriveMotion.bouncySpring(),
        label = "selection_action_press_scale"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .minimumInteractiveComponentSize()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor
        ) {
            icon()
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

