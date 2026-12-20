package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.StorageMode
import com.example.data.local.ViewLayout
import com.example.ui.DrawerDestination
import com.example.ui.DriveTab
import com.example.ui.DriveUiState
import com.example.ui.MimeFilter
import com.example.ui.theme.DriveMotion
import com.example.ui.theme.LocalAppStrings

@Composable
fun DriveTopSearchBar(
    uiState: DriveUiState,
    onMenuClick: () -> Unit,
    onBackClick: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    onFilterSelect: (MimeFilter) -> Unit,
    onToggleLayout: () -> Unit,
    onAccountClick: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onBatchStar: () -> Unit,
    onBatchMove: () -> Unit,
    onBatchTrash: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    val isReadOnly = uiState.config.readOnlyMode
    val showBack = uiState.isSearchActive || uiState.drawerDestination != null
    val isSelectionMode = uiState.selectedIds.isNotEmpty()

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
                        .height(54.dp),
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
                        IconButton(onClick = onClearSelection) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear selection",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "${uiState.selectedIds.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onSelectAll) {
                            Icon(
                                imageVector = Icons.Filled.SelectAll,
                                contentDescription = "Select all",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        if (!isReadOnly) {
                            IconButton(onClick = onBatchStar) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = "Star selected",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(onClick = onBatchMove) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                    contentDescription = "Move selected",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(onClick = onBatchTrash) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Move selected to trash",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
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
                            Icon(
                                imageVector = filterIcon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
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
                    val icon = when (tab) {
                        DriveTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                        DriveTab.STARRED -> if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder
                        DriveTab.SHARED -> if (selected) Icons.Filled.People else Icons.Outlined.People
                        DriveTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
                    }
                    if (tab == DriveTab.FILES && pendingSyncCount > 0) {
                        BadgedBox(badge = { Badge { Text("$pendingSyncCount") } }) {
                            Icon(icon, contentDescription = tabLabel)
                        }
                    } else {
                        Icon(icon, contentDescription = tabLabel)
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
fun DriveSideNavigationRail(
    selectedTab: DriveTab,
    hasDrawerOverride: Boolean,
    isReadOnly: Boolean = false,
    onSelectTab: (DriveTab) -> Unit,
    onNewClick: () -> Unit
) {
    val strings = LocalAppStrings.current
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        header = {
            if (!isReadOnly) {
                Spacer(Modifier.height(14.dp))
                FloatingActionButton(
                    onClick = onNewClick,
                    shape = RoundedCornerShape(18.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp),
                    modifier = Modifier.testTag("rail_new_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Create or upload")
                }
            }
        }
    ) {
        Spacer(Modifier.height(14.dp))
        DriveTab.entries.forEach { tab ->
            val selected = !hasDrawerOverride && selectedTab == tab
            val tabLabel = when (tab) {
                DriveTab.HOME -> strings.navHome
                DriveTab.STARRED -> strings.navStarred
                DriveTab.SHARED -> strings.navShared
                DriveTab.FILES -> strings.navFiles
            }
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                icon = {
                    val icon = when (tab) {
                        DriveTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                        DriveTab.STARRED -> if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder
                        DriveTab.SHARED -> if (selected) Icons.Filled.People else Icons.Outlined.People
                        DriveTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
                    }
                    Icon(icon, contentDescription = tabLabel)
                },
                label = {
                    Text(
                        text = tabLabel,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            )
        }
    }
}

@Composable
fun DriveNavigationDrawerContent(
    uiState: DriveUiState,
    onSelectMyDrive: () -> Unit,
    onSelectDestination: (DrawerDestination) -> Unit
) {
    val strings = LocalAppStrings.current
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    val usedBytes = if (isSelfHosted) uiState.config.quotaUsedBytes else uiState.localUsedBytes
    val totalBytes = uiState.config.quotaTotalBytes.coerceAtLeast(1L)
    val ratio = (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    val itemColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer
    )

    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
        modifier = Modifier.width(308.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DrivePrismMark(modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PocketDrive",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isSelfHosted) "Self-Hosted · ${uiState.config.serverUrl}" else "Local Vault Mode",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(10.dp))

        NavigationDrawerItem(
            label = { Text(strings.drawerMyDrive, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == null && uiState.selectedTab == DriveTab.FILES,
            onClick = onSelectMyDrive,
            colors = itemColors,
            icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_my_drive")
        )
        NavigationDrawerItem(
            label = { Text("Shared Drives", fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.SHARED_DRIVES,
            onClick = { onSelectDestination(DrawerDestination.SHARED_DRIVES) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.FolderShared, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_shared_drives")
        )
        NavigationDrawerItem(
            label = { Text(strings.drawerRecent, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.RECENT,
            onClick = { onSelectDestination(DrawerDestination.RECENT) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.Schedule, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_recent")
        )
        NavigationDrawerItem(
            label = { Text(strings.drawerOffline, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.OFFLINE,
            onClick = { onSelectDestination(DrawerDestination.OFFLINE) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.OfflinePin, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_offline")
        )
        NavigationDrawerItem(
            label = { Text(strings.drawerSpam, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.SPAM,
            onClick = { onSelectDestination(DrawerDestination.SPAM) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.Report, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_spam")
        )
        NavigationDrawerItem(
            label = { Text(strings.drawerTrash, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.TRASH,
            onClick = { onSelectDestination(DrawerDestination.TRASH) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_trash")
        )

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        NavigationDrawerItem(
            label = { Text(strings.drawerStorage, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.STORAGE,
            onClick = { onSelectDestination(DrawerDestination.STORAGE) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.Storage, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_storage")
        )

        NavigationDrawerItem(
            label = { Text(strings.drawerSettings, fontWeight = FontWeight.Medium) },
            selected = uiState.drawerDestination == DrawerDestination.SETTINGS,
            onClick = { onSelectDestination(DrawerDestination.SETTINGS) },
            colors = itemColors,
            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .testTag("drawer_settings")
        )

        Spacer(Modifier.weight(1f))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .clickable { onSelectDestination(DrawerDestination.STORAGE) }
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isSelfHosted) Icons.Filled.CloudDone else Icons.Filled.CloudQueue,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.drawerStorage,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { ratio },
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (isSelfHosted) {
                        "${formatBytes(usedBytes)} of ${formatBytes(totalBytes)} used"
                    } else {
                        "${formatBytes(usedBytes)} stored in Local Vault"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
