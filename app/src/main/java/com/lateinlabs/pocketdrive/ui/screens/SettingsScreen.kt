package com.lateinlabs.pocketdrive.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.lateinlabs.pocketdrive.data.local.AppLanguage
import com.lateinlabs.pocketdrive.data.local.DownloadQuality
import com.lateinlabs.pocketdrive.data.local.SavedAccount
import com.lateinlabs.pocketdrive.data.local.ShareQuality
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncNetworkPolicy
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.data.network.NetworkQualityManager
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.components.DriveGoogleRingAvatar
import com.lateinlabs.pocketdrive.ui.components.GuestShareLinkPromptDialog
import com.lateinlabs.pocketdrive.ui.components.formatBytes
import com.lateinlabs.pocketdrive.ui.components.formatRelativeDate
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.LocalAppStrings
import com.lateinlabs.pocketdrive.ui.theme.ThemeColorPreset
import com.lateinlabs.pocketdrive.ui.theme.ThemeMode
import com.lateinlabs.pocketdrive.ui.theme.rememberDriveHapticFeedback

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: DriveUiState,
    onBack: () -> Unit,
    onSwitchAccount: (SavedAccount) -> Unit,
    onRemoveAccount: (SavedAccount) -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onSwitchLocalVault: () -> Unit,
    onSignOut: () -> Unit,
    onOpenServerHub: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenGuestShareLink: (String) -> Unit,
    onOpenStorage: () -> Unit,
    onOpenSyncQueue: () -> Unit,
    onSyncNow: () -> Unit = {},
    onDownloadServerToDownloads: () -> Unit,
    onShareServerZip: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onColorPresetChange: (ThemeColorPreset) -> Unit = {},
    onHapticsChange: (Boolean) -> Unit = {},
    onLanguageChange: (AppLanguage) -> Unit = {},
    onAutoBackupChange: (Boolean) -> Unit = {},
    onPickBackupFolder: () -> Unit = {},
    onRunBackupNow: () -> Unit = {},
    onAutoPurgeChange: (Boolean) -> Unit = {},
    onTrashRetentionDaysChange: (Int) -> Unit = {},
    onNetworkPolicyChange: (SyncNetworkPolicy) -> Unit = {},
    onDownloadQualityWifiChange: (DownloadQuality) -> Unit = {},
    onDownloadQualityMeteredChange: (DownloadQuality) -> Unit = {},
    onRespectDataSaverChange: (Boolean) -> Unit = {},
    onShareQualityChange: (ShareQuality) -> Unit = {},
    onReadOnlyModeChange: (Boolean) -> Unit = {},
    onNotificationCategoriesChange: (Boolean, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onReleaseStorage: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    evictableCacheBytes: Long = 0L,
    onLruCacheLimitChange: (Long) -> Unit = {},
    onTrimCacheNow: () -> Unit = {},
    onFilesOriginUrlChange: (String) -> Unit = {},
    onSignedUrlsChange: (Boolean) -> Unit = {},
    onMimeSniffingStrictChange: (Boolean) -> Unit = {},
    onOpenRustSpec: () -> Unit = {}
) {
    BackHandler { onBack() }

    val strings = LocalAppStrings.current
    val haptic = rememberDriveHapticFeedback()
    val cfg = uiState.config
    val isSelfHosted = cfg.activeMode == StorageMode.SELF_HOSTED
    val usedBytes = if (isSelfHosted) cfg.quotaUsedBytes else uiState.localUsedBytes
    val totalBytes = cfg.quotaTotalBytes.coerceAtLeast(1L)
    val ratio = (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)

    val failedSyncCount = remember(uiState.syncOps) {
        uiState.syncOps.count { it.status == SyncOpStatus.FAILED.name }
    }
    val syncSummary = remember(isSelfHosted, cfg.readOnlyMode, cfg.lastSyncAt, uiState.pendingSyncCount, failedSyncCount) {
        when {
            !isSelfHosted -> "Local Vault · On-device only"
            cfg.readOnlyMode -> "Read-only · Server pull only"
            failedSyncCount > 0 -> "$failedSyncCount failed · Tap Sync Queue to retry"
            uiState.pendingSyncCount > 0 -> "${uiState.pendingSyncCount} pending upload or edit"
            cfg.lastSyncAt > 0L -> "Up to date · ${formatRelativeDate(cfg.lastSyncAt)}"
            else -> "Connected · Ready to sync"
        }
    }
    val enabledNotificationsCount = listOf(
        cfg.notifySyncAndBackup,
        cfg.notifySharingActivity,
        cfg.notifyStorageAlerts
    ).count { it }

    val activeDownloadQuality = remember(
        cfg.downloadQualityWifi,
        cfg.downloadQualityMetered,
        cfg.respectSystemDataSaver,
        uiState.networkStatus
    ) {
        NetworkQualityManager.resolveDownloadQuality(cfg, uiState.networkStatus)
    }

    var showEditNameDialog by remember { mutableStateOf(false) }
    var showAccountsDialog by remember { mutableStateOf(false) }
    var showGuestPromptDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showNetworkDialog by remember { mutableStateOf(false) }
    var showWifiQualityDialog by remember { mutableStateOf(false) }
    var showMeteredQualityDialog by remember { mutableStateOf(false) }
    var showColorPresetDialog by remember { mutableStateOf(false) }
    var showShareQualityDialog by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }

    val itemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Section 1: Account
        SettingsSectionGroup(title = strings.settingsAccountSection) {
            ListItem(
                headlineContent = {
                    Text(
                        text = cfg.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                supportingContent = {
                    Text(
                        text = if (isSelfHosted) {
                            "@${cfg.username} · ${cfg.serverUrl}"
                        } else {
                            "On-device Local Vault"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingContent = {
                    DriveGoogleRingAvatar(
                        initial = cfg.username.firstOrNull()?.uppercase() ?: "L",
                        isSelfHosted = isSelfHosted,
                        hasPendingSync = uiState.pendingSyncCount > 0,
                        size = 42.dp
                    )
                },
                trailingContent = if (isSelfHosted) {
                    {
                        IconButton(
                            onClick = { showEditNameDialog = true },
                            modifier = Modifier.testTag("settings_edit_profile_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit display name"
                            )
                        }
                    }
                } else null,
                colors = itemColors
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Saved accounts & vault") },
                supportingContent = {
                    val count = cfg.savedAccounts.size
                    Text(
                        if (count > 0) "$count server account${if (count == 1) "" else "s"} · Switch or remove"
                        else "Add a server account or switch modes"
                    )
                },
                leadingContent = { Icon(Icons.Filled.ManageAccounts, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showAccountsDialog = true }
                    .testTag("settings_manage_accounts_row")
            )

            if (isSelfHosted) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ListItem(
                    headlineContent = {
                        Text(
                            text = "Sign out",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    },
                    supportingContent = { Text("Disconnect @${cfg.username} from this device") },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    colors = itemColors,
                    modifier = Modifier
                        .clickable { onSignOut() }
                        .testTag("settings_sign_out_row")
                )
            }
        }

        // Section 2: Sync, Backup & Access
        SettingsSectionGroup(title = strings.settingsSyncBackupSection) {
            ListItem(
                headlineContent = { Text(strings.syncStatus) },
                supportingContent = { Text(syncSummary) },
                leadingContent = {
                    Icon(
                        imageVector = if (isSelfHosted) Icons.Filled.CloudDone else Icons.Filled.Sync,
                        contentDescription = null,
                        tint = if (failedSyncCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingContent = {
                    if (isSelfHosted) {
                        TextButton(
                            onClick = {
                                haptic(HapticFeedbackType.TextHandleMove)
                                onSyncNow()
                            },
                            modifier = Modifier.testTag("settings_sync_now_btn")
                        ) {
                            Text("Sync")
                        }
                    } else {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                },
                colors = itemColors,
                modifier = Modifier
                    .clickable { onOpenSyncQueue() }
                    .testTag("settings_sync_status_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.automaticBackup) },
                supportingContent = {
                    Text(
                        if (cfg.autoBackupEnabled) "Scheduled in background (${cfg.syncNetworkPolicy.label})"
                        else "Manual sync only"
                    )
                },
                leadingContent = { Icon(Icons.Filled.Backup, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = cfg.autoBackupEnabled,
                        onCheckedChange = { checked ->
                            haptic(HapticFeedbackType.TextHandleMove)
                            onAutoBackupChange(checked)
                        },
                        modifier = Modifier.testTag("settings_auto_backup_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable {
                    haptic(HapticFeedbackType.TextHandleMove)
                    onAutoBackupChange(!cfg.autoBackupEnabled)
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Backup folder") },
                supportingContent = {
                    val folderText = cfg.backupFolderLabel.ifBlank { "Tap to choose folder" }
                    val lastText = if (cfg.lastAutoBackupAt > 0L) {
                        " · Last: ${formatRelativeDate(cfg.lastAutoBackupAt)}"
                    } else ""
                    Text(
                        text = "$folderText$lastText",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingContent = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
                trailingContent = {
                    if (cfg.backupFolderUri.isNotBlank()) {
                        TextButton(
                            onClick = {
                                haptic(HapticFeedbackType.TextHandleMove)
                                onRunBackupNow()
                            },
                            modifier = Modifier.testTag("settings_backup_now_btn")
                        ) {
                            Text("Back up now")
                        }
                    } else {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                },
                colors = itemColors,
                modifier = Modifier
                    .clickable {
                        haptic(HapticFeedbackType.TextHandleMove)
                        onPickBackupFolder()
                    }
                    .testTag("settings_backup_folder_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Auto-purge Trash & Spam") },
                supportingContent = {
                    AnimatedContent(
                        targetState = cfg.autoPurgeEnabled to cfg.trashRetentionDays,
                        transitionSpec = { fadeIn(DriveMotion.effectsDefault()) togetherWith fadeOut(DriveMotion.effectsDefault()) },
                        label = "auto_purge_summary"
                    ) { (enabled, days) ->
                        Text(
                            if (enabled) "Delete items older than $days days automatically"
                            else "Keep Trash & Spam items until deleted manually"
                        )
                    }
                },
                leadingContent = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = cfg.autoPurgeEnabled,
                        onCheckedChange = { checked ->
                            haptic(HapticFeedbackType.TextHandleMove)
                            onAutoPurgeChange(checked)
                        },
                        modifier = Modifier.testTag("settings_auto_purge_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable {
                    haptic(HapticFeedbackType.TextHandleMove)
                    onAutoPurgeChange(!cfg.autoPurgeEnabled)
                }
            )

            AnimatedVisibility(
                visible = cfg.autoPurgeEnabled,
                enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialDefault()),
                exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialDefault())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 56.dp, end = 16.dp, bottom = 12.dp)
                        .testTag("settings_trash_retention_section")
                ) {
                    Text(
                        text = "Retention period",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(15, 30, 60).forEach { days ->
                            val selected = cfg.trashRetentionDays == days
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptic(HapticFeedbackType.TextHandleMove)
                                    onTrashRetentionDaysChange(days)
                                },
                                label = {
                                    Text(
                                        text = "$days days",
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("settings_retention_${days}_chip")
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.networkUsage) },
                supportingContent = { Text(cfg.syncNetworkPolicy.label) },
                leadingContent = { Icon(Icons.Filled.Wifi, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showNetworkDialog = true }
                    .testTag("settings_network_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Live detected network & effective adaptive download quality indicator
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("settings_network_status_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (uiState.networkStatus.isMetered) {
                            Icons.Filled.SignalCellularAlt
                        } else {
                            Icons.Filled.Wifi
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Now: ${uiState.networkStatus.displayLabel}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "${uiState.networkStatus.detailLabel} · Using ${activeDownloadQuality.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            ListItem(
                headlineContent = { Text("Respect Android Data Saver") },
                supportingContent = {
                    Text(
                        if (cfg.respectSystemDataSaver) "Auto-switch to Ultra saver (800px) on Data Saver or roaming"
                        else "Always use your chosen mobile quality"
                    )
                },
                leadingContent = { Icon(Icons.Filled.DataSaverOn, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = cfg.respectSystemDataSaver,
                        onCheckedChange = { checked ->
                            haptic(HapticFeedbackType.TextHandleMove)
                            onRespectDataSaverChange(checked)
                        },
                        modifier = Modifier.testTag("settings_respect_data_saver_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable {
                    haptic(HapticFeedbackType.TextHandleMove)
                    onRespectDataSaverChange(!cfg.respectSystemDataSaver)
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Download quality on Wi-Fi") },
                supportingContent = { Text("${cfg.downloadQualityWifi.label} · ${cfg.downloadQualityWifi.description}") },
                leadingContent = { Icon(Icons.Filled.Wifi, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showWifiQualityDialog = true }
                    .testTag("settings_download_quality_wifi_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Download quality on mobile") },
                supportingContent = { Text("${cfg.downloadQualityMetered.label} · ${cfg.downloadQualityMetered.description}") },
                leadingContent = { Icon(Icons.Filled.SignalCellularAlt, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showMeteredQualityDialog = true }
                    .testTag("settings_download_quality_metered_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.readOnlyMode) },
                supportingContent = {
                    Text(
                        if (cfg.readOnlyMode) "Reads from server only · Uploads & edits blocked"
                        else "Allow uploads, renames, sharing, and deletes"
                    )
                },
                leadingContent = {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = if (cfg.readOnlyMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingContent = {
                    Switch(
                        checked = cfg.readOnlyMode,
                        onCheckedChange = { checked ->
                            haptic(HapticFeedbackType.LongPress)
                            onReadOnlyModeChange(checked)
                        },
                        modifier = Modifier.testTag("settings_readonly_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable {
                    haptic(HapticFeedbackType.LongPress)
                    onReadOnlyModeChange(!cfg.readOnlyMode)
                }
            )
        }

        // Section 3: Personalization & Quality
        SettingsSectionGroup(title = strings.settingsPersonalizationSection) {
            ListItem(
                headlineContent = { Text(strings.appLanguage) },
                supportingContent = { Text(cfg.appLanguage.nativeLabel) },
                leadingContent = { Icon(Icons.Filled.Language, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showLanguageDialog = true }
                    .testTag("settings_language_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.chooseTheme,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { idx, mode ->
                        val label = when (mode) {
                            ThemeMode.SYSTEM -> "Auto"
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                        }
                        SegmentedButton(
                            selected = cfg.themeMode == mode,
                            onClick = {
                                haptic(HapticFeedbackType.TextHandleMove)
                                onThemeChange(mode)
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size),
                            modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                        ) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.themeColors) },
                supportingContent = { Text(cfg.colorPreset.label) },
                leadingContent = { Icon(Icons.Filled.Palette, contentDescription = null) },
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(cfg.colorPreset.primaryPreviewColor)
                        )
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(cfg.colorPreset.secondaryPreviewColor)
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showColorPresetDialog = true }
                    .testTag("settings_color_preset_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.hapticFeedback) },
                supportingContent = { Text("Tactile confirmation on switches, gestures & actions") },
                leadingContent = { Icon(Icons.Filled.Vibration, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = cfg.hapticsEnabled,
                        onCheckedChange = { checked ->
                            onHapticsChange(checked)
                        },
                        modifier = Modifier.testTag("settings_haptics_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable { onHapticsChange(!cfg.hapticsEnabled) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.sharingQuality) },
                supportingContent = { Text("${cfg.shareQuality.label} · ${cfg.shareQuality.description}") },
                leadingContent = { Icon(Icons.Filled.HighQuality, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showShareQualityDialog = true }
                    .testTag("settings_share_quality_row")
            )
        }

        // Section 4: Notifications
        SettingsSectionGroup(title = strings.settingsNotificationsSection) {
            ListItem(
                headlineContent = { Text(strings.notificationCategories) },
                supportingContent = {
                    Text(
                        if (!hasNotificationPermission) {
                            "$enabledNotificationsCount of 3 selected · System permission required"
                        } else {
                            "$enabledNotificationsCount of 3 categories active"
                        }
                    )
                },
                leadingContent = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showNotificationsDialog = true }
                    .testTag("settings_notifications_row")
            )
        }

        // Section 5: Storage & Sharing
        SettingsSectionGroup(title = strings.settingsStorageSharingSection) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenStorage() }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("settings_storage_row"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Storage & Quota",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isSelfHosted) {
                                "${formatBytes(usedBytes)} of ${formatBytes(totalBytes)} used"
                            } else {
                                "${formatBytes(usedBytes)} used in Local Vault"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 40.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text(strings.releaseStorage) },
                supportingContent = { Text("Safely remove synced offline copies & temp exports") },
                leadingContent = { Icon(Icons.Filled.CleaningServices, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable {
                        haptic(HapticFeedbackType.TextHandleMove)
                        onReleaseStorage()
                    }
                    .testTag("settings_release_storage_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Open shared link as Guest") },
                supportingContent = { Text("Browse or save shared files and folders without signing in") },
                leadingContent = { Icon(Icons.Filled.Public, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showGuestPromptDialog = true }
                    .testTag("settings_guest_row")
            )
        }

        // Section 6: Server & Administration
        SettingsSectionGroup(title = strings.settingsServerAdminSection) {
            ListItem(
                headlineContent = { Text("Self-Host Server & Setup") },
                supportingContent = { Text("Connect URL, pair devices, or view Docker instructions") },
                leadingContent = { Icon(Icons.Filled.Dns, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { onOpenServerHub() }
                    .testTag("settings_server_hub_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Background Sync Queue (${uiState.pendingSyncCount})") },
                supportingContent = {
                    Text(
                        if (isSelfHosted) "Inspect pending uploads and retry failed items"
                        else "Connect a server to sync across devices"
                    )
                },
                leadingContent = {
                    Icon(
                        imageVector = if (isSelfHosted) Icons.Filled.CloudDone else Icons.Filled.Sync,
                        contentDescription = null
                    )
                },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { onOpenSyncQueue() }
                    .testTag("settings_sync_queue_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Download Server Bundle (ZIP)") },
                supportingContent = { Text("Save pocketdrive-server.zip for Linux ARM64 & x64") },
                leadingContent = { Icon(Icons.Filled.Download, contentDescription = null) },
                trailingContent = {
                    IconButton(
                        onClick = onShareServerZip,
                        modifier = Modifier.testTag("settings_share_zip_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share server ZIP bundle"
                        )
                    }
                },
                colors = itemColors,
                modifier = Modifier
                    .clickable { onDownloadServerToDownloads() }
                    .testTag("settings_download_zip_row")
            )
        }

        // Section 7: Cache, Security & Blueprint
        val lruLabel = when (cfg.lruCacheLimitBytes) {
            0L -> "Unlimited"
            128L * 1024L * 1024L -> "128 MB"
            256L * 1024L * 1024L -> "256 MB"
            512L * 1024L * 1024L -> "512 MB"
            1024L * 1024L * 1024L -> "1 GB"
            2048L * 1024L * 1024L -> "2 GB"
            else -> formatBytes(cfg.lruCacheLimitBytes)
        }
        var showLruDialog by remember { mutableStateOf(false) }
        var showFilesOriginDialog by remember { mutableStateOf(false) }

        SettingsSectionGroup(title = "Cache, Security & Blueprint") {
            ListItem(
                headlineContent = { Text("Offline cache cap (LRU)") },
                supportingContent = {
                    Text("$lruLabel · ${formatBytes(evictableCacheBytes)} evictable (pinned & unsynced files stay safe)")
                },
                leadingContent = { Icon(Icons.Filled.CleaningServices, contentDescription = null) },
                trailingContent = {
                    TextButton(
                        onClick = {
                            haptic(HapticFeedbackType.TextHandleMove)
                            onTrimCacheNow()
                        },
                        modifier = Modifier.testTag("settings_trim_cache_btn")
                    ) {
                        Text("Trim")
                    }
                },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showLruDialog = true }
                    .testTag("settings_lru_cache_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Separate files origin URL") },
                supportingContent = {
                    Text(
                        cfg.filesOriginUrl.ifBlank {
                            "Not set (uses primary server origin). Example: https://files.example.com"
                        }
                    )
                },
                leadingContent = { Icon(Icons.Filled.Security, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { showFilesOriginDialog = true }
                    .testTag("settings_files_origin_row")
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Signed download URLs") },
                supportingContent = { Text("Prefer short-lived presigned URLs when supported by server") },
                leadingContent = { Icon(Icons.Filled.VerifiedUser, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = cfg.signedUrlsEnabled,
                        onCheckedChange = { onSignedUrlsChange(it) },
                        modifier = Modifier.testTag("settings_signed_urls_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable { onSignedUrlsChange(!cfg.signedUrlsEnabled) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Strict MIME sniffing") },
                supportingContent = { Text("Downgrade active/spoofed HTML, SVG & JS uploads to octet-stream") },
                leadingContent = { Icon(Icons.Filled.Lock, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = cfg.mimeSniffingStrict,
                        onCheckedChange = { onMimeSniffingStrictChange(it) },
                        modifier = Modifier.testTag("settings_mime_sniffing_switch")
                    )
                },
                colors = itemColors,
                modifier = Modifier.clickable { onMimeSniffingStrictChange(!cfg.mimeSniffingStrict) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Change feed cursor") },
                supportingContent = { Text("Cursor #${cfg.changeFeedCursor} · Ready for Rust WebSocket sync") },
                leadingContent = { Icon(Icons.Filled.Sync, contentDescription = null) },
                colors = itemColors
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            ListItem(
                headlineContent = { Text("Rust Blueprint Specification") },
                supportingContent = { Text("View architecture spec for chunked Rust monolith & Web SPA") },
                leadingContent = { Icon(Icons.Filled.Terminal, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                colors = itemColors,
                modifier = Modifier
                    .clickable { onOpenRustSpec() }
                    .testTag("settings_rust_spec_row")
            )
        }

        if (showLruDialog) {
            val lruOptions = listOf(
                128L * 1024L * 1024L to "128 MB",
                256L * 1024L * 1024L to "256 MB",
                512L * 1024L * 1024L to "512 MB (Recommended)",
                1024L * 1024L * 1024L to "1 GB",
                2048L * 1024L * 1024L to "2 GB",
                0L to "Unlimited"
            )
            AlertDialog(
                onDismissRequest = { showLruDialog = false },
                title = { Text("Offline cache cap (LRU)") },
                text = {
                    Column {
                        lruOptions.forEach { (bytes, label) ->
                            ListItem(
                                headlineContent = { Text(label) },
                                leadingContent = {
                                    RadioButton(
                                        selected = cfg.lruCacheLimitBytes == bytes,
                                        onClick = {
                                            onLruCacheLimitChange(bytes)
                                            showLruDialog = false
                                        }
                                    )
                                },
                                colors = itemColors,
                                modifier = Modifier.clickable {
                                    onLruCacheLimitChange(bytes)
                                    showLruDialog = false
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLruDialog = false }) { Text("Cancel") }
                }
            )
        }

        if (showFilesOriginDialog) {
            var draftOrigin by remember(cfg.filesOriginUrl) { mutableStateOf(cfg.filesOriginUrl) }
            AlertDialog(
                onDismissRequest = { showFilesOriginDialog = false },
                title = { Text("Separate files origin") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Optional isolated domain for serving user files with sandbox CSP (leave blank to use primary server).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = draftOrigin,
                            onValueChange = { draftOrigin = it },
                            label = { Text("https://files.example.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        onFilesOriginUrlChange(draftOrigin.trim())
                        showFilesOriginDialog = false
                    }) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showFilesOriginDialog = false }) { Text("Cancel") }
                }
            )
        }

        Spacer(Modifier.height(40.dp))
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 460.dp)
                .padding(horizontal = 24.dp),
            title = { Text(strings.appLanguage, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    AppLanguage.entries.forEach { lang ->
                        ListItem(
                            headlineContent = { Text(lang.nativeLabel) },
                            leadingContent = {
                                RadioButton(
                                    selected = cfg.appLanguage == lang,
                                    onClick = {
                                        onLanguageChange(lang)
                                        showLanguageDialog = false
                                    }
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier
                                .clickable {
                                    onLanguageChange(lang)
                                    showLanguageDialog = false
                                }
                                .testTag("lang_option_${lang.name.lowercase()}")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showNetworkDialog) {
        AlertDialog(
            onDismissRequest = { showNetworkDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 460.dp)
                .padding(horizontal = 24.dp),
            title = { Text(strings.networkUsage, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    SyncNetworkPolicy.entries.forEach { policy ->
                        ListItem(
                            headlineContent = { Text(policy.label) },
                            supportingContent = { Text(policy.description) },
                            leadingContent = {
                                RadioButton(
                                    selected = cfg.syncNetworkPolicy == policy,
                                    onClick = {
                                        onNetworkPolicyChange(policy)
                                        showNetworkDialog = false
                                    }
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier
                                .clickable {
                                    onNetworkPolicyChange(policy)
                                    showNetworkDialog = false
                                }
                                .testTag("network_option_${policy.name.lowercase()}")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showNetworkDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showWifiQualityDialog) {
        AlertDialog(
            onDismissRequest = { showWifiQualityDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            title = { Text("Download quality on Wi-Fi", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    DownloadQuality.entries.forEach { quality ->
                        ListItem(
                            headlineContent = { Text(quality.label) },
                            supportingContent = { Text(quality.description) },
                            leadingContent = {
                                RadioButton(
                                    selected = cfg.downloadQualityWifi == quality,
                                    onClick = {
                                        onDownloadQualityWifiChange(quality)
                                        showWifiQualityDialog = false
                                    }
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier
                                .clickable {
                                    onDownloadQualityWifiChange(quality)
                                    showWifiQualityDialog = false
                                }
                                .testTag("wifi_dl_quality_${quality.name.lowercase()}")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWifiQualityDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showMeteredQualityDialog) {
        AlertDialog(
            onDismissRequest = { showMeteredQualityDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            title = { Text("Download quality on mobile", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    DownloadQuality.entries.forEach { quality ->
                        ListItem(
                            headlineContent = { Text(quality.label) },
                            supportingContent = { Text(quality.description) },
                            leadingContent = {
                                RadioButton(
                                    selected = cfg.downloadQualityMetered == quality,
                                    onClick = {
                                        onDownloadQualityMeteredChange(quality)
                                        showMeteredQualityDialog = false
                                    }
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier
                                .clickable {
                                    onDownloadQualityMeteredChange(quality)
                                    showMeteredQualityDialog = false
                                }
                                .testTag("metered_dl_quality_${quality.name.lowercase()}")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMeteredQualityDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showColorPresetDialog) {
        AlertDialog(
            onDismissRequest = { showColorPresetDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            title = { Text(strings.themeColors, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    ThemeColorPreset.entries.forEach { preset ->
                        val selected = cfg.colorPreset == preset
                        ListItem(
                            headlineContent = { Text(preset.label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                            leadingContent = {
                                Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(preset.primaryPreviewColor)
                                            .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(preset.secondaryPreviewColor)
                                            .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                    )
                                }
                            },
                            trailingContent = if (selected) {
                                {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else null,
                            colors = itemColors,
                            modifier = Modifier
                                .clickable {
                                    haptic(HapticFeedbackType.TextHandleMove)
                                    onColorPresetChange(preset)
                                    showColorPresetDialog = false
                                }
                                .testTag("color_preset_${preset.name.lowercase()}")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showColorPresetDialog = false }) { Text("Done") }
            }
        )
    }

    if (showShareQualityDialog) {
        AlertDialog(
            onDismissRequest = { showShareQualityDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            title = { Text(strings.sharingQuality, fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    ShareQuality.entries.forEach { quality ->
                        ListItem(
                            headlineContent = { Text(quality.label) },
                            supportingContent = { Text(quality.description) },
                            leadingContent = {
                                RadioButton(
                                    selected = cfg.shareQuality == quality,
                                    onClick = {
                                        onShareQualityChange(quality)
                                        showShareQualityDialog = false
                                    }
                                )
                            },
                            colors = itemColors,
                            modifier = Modifier
                                .clickable {
                                    onShareQualityChange(quality)
                                    showShareQualityDialog = false
                                }
                                .testTag("share_quality_${quality.name.lowercase()}")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareQualityDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showNotificationsDialog) {
        AlertDialog(
            onDismissRequest = { showNotificationsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            title = { Text(strings.notificationCategories, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .testTag("notifications_categories_dialog"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!hasNotificationPermission) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Allow notifications so background alerts can be displayed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onRequestNotificationPermission) {
                                    Text("Allow")
                                }
                            }
                        }
                    }

                    ListItem(
                        headlineContent = { Text("Sync & Backup") },
                        supportingContent = { Text("Background upload & automatic backup updates") },
                        trailingContent = {
                            Switch(
                                checked = cfg.notifySyncAndBackup,
                                onCheckedChange = { checked ->
                                    if (checked && !hasNotificationPermission) onRequestNotificationPermission()
                                    onNotificationCategoriesChange(checked, cfg.notifySharingActivity, cfg.notifyStorageAlerts)
                                },
                                modifier = Modifier.testTag("notify_cat_sync_switch")
                            )
                        },
                        colors = itemColors
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("Sharing & Guest Links") },
                        supportingContent = { Text("Confirmations when creating or updating share links") },
                        trailingContent = {
                            Switch(
                                checked = cfg.notifySharingActivity,
                                onCheckedChange = { checked ->
                                    if (checked && !hasNotificationPermission) onRequestNotificationPermission()
                                    onNotificationCategoriesChange(cfg.notifySyncAndBackup, checked, cfg.notifyStorageAlerts)
                                },
                                modifier = Modifier.testTag("notify_cat_sharing_switch")
                            )
                        },
                        colors = itemColors
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        headlineContent = { Text("Storage & Quota Alerts") },
                        supportingContent = { Text("Quota warnings & local cache release confirmations") },
                        trailingContent = {
                            Switch(
                                checked = cfg.notifyStorageAlerts,
                                onCheckedChange = { checked ->
                                    if (checked && !hasNotificationPermission) onRequestNotificationPermission()
                                    onNotificationCategoriesChange(cfg.notifySyncAndBackup, cfg.notifySharingActivity, checked)
                                },
                                modifier = Modifier.testTag("notify_cat_storage_switch")
                            )
                        },
                        colors = itemColors
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showNotificationsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showEditNameDialog) {
        var nameBuffer by remember(cfg.displayName) { mutableStateOf(cfg.displayName) }
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 480.dp)
                .padding(horizontal = 24.dp),
            title = { Text("Edit Profile Name", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = nameBuffer,
                    onValueChange = { nameBuffer = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("Display name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditNameDialog = false
                        onUpdateDisplayName(nameBuffer)
                    },
                    enabled = nameBuffer.trim().length >= 2
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAccountsDialog) {
        AlertDialog(
            onDismissRequest = { showAccountsDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .widthIn(max = 500.dp)
                .padding(horizontal = 20.dp)
                .testTag("settings_accounts_dialog"),
            title = { Text("Saved Accounts & Vault", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column {
                            cfg.savedAccounts.forEachIndexed { index, account ->
                                val isCurrent = isSelfHosted &&
                                    cfg.serverUrl == account.serverUrl &&
                                    cfg.username.equals(account.username, ignoreCase = true)
                                if (index > 0) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            text = account.displayName,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    supportingContent = {
                                        Text(
                                            text = "@${account.username} · ${account.serverUrl}",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingContent = {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = account.username.firstOrNull()?.uppercase() ?: "U",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (isCurrent) {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = "Active account",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { onRemoveAccount(account) },
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.DeleteOutline,
                                                    contentDescription = "Remove ${account.username}"
                                                )
                                            }
                                        }
                                    },
                                    colors = itemColors,
                                    modifier = Modifier
                                        .clickable {
                                            if (!isCurrent) {
                                                showAccountsDialog = false
                                                onSwitchAccount(account)
                                            }
                                        }
                                        .testTag("saved_account_${account.username}")
                                )
                            }

                            if (cfg.savedAccounts.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }

                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = "Local Vault (On-Device)",
                                        fontWeight = if (!isSelfHosted) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                supportingContent = { Text("Store files privately on this device") },
                                leadingContent = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                                trailingContent = if (!isSelfHosted) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = "Active Local Vault",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else null,
                                colors = itemColors,
                                modifier = Modifier
                                    .clickable {
                                        if (isSelfHosted) {
                                            showAccountsDialog = false
                                            onSwitchLocalVault()
                                        }
                                    }
                                    .testTag("settings_local_vault_row")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                showAccountsDialog = false
                                onOpenServerHub()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Account", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                showAccountsDialog = false
                                onOpenQrScanner()
                            },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("QR", maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccountsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showGuestPromptDialog) {
        GuestShareLinkPromptDialog(
            initialInput = uiState.guestShare.inputUrl,
            onDismiss = { showGuestPromptDialog = false },
            onOpenGuestLink = onOpenGuestShareLink
        )
    }
}
