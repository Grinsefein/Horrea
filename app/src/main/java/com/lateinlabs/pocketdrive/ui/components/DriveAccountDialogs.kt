package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Shortcut
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.SavedAccount
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily
import com.lateinlabs.pocketdrive.ui.theme.LocalAppStrings
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors

@Composable
fun AccountSwitcherOverlayDialog(
    uiState: DriveUiState,
    onDismiss: () -> Unit,
    onManageAccount: () -> Unit,
    onAddAccount: () -> Unit,
    onSwitchAccount: (SavedAccount) -> Unit,
    onSwitchLocalVault: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStorage: () -> Unit,
    onReleaseStorage: () -> Unit = {},
    onOpenGuestShareDialog: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    val usedBytes = if (isSelfHosted) uiState.config.quotaUsedBytes else uiState.localUsedBytes
    val totalBytes = uiState.config.quotaTotalBytes.coerceAtLeast(1L)
    val ratio = (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    val otherAccounts = uiState.config.savedAccounts.filterNot { account ->
        isSelfHosted &&
            uiState.config.serverUrl == account.serverUrl &&
            uiState.config.username.equals(account.username, ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(30.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .widthIn(max = 500.dp)
            .padding(horizontal = 18.dp)
            .testTag("account_switcher_overlay"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("account_overlay_close")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close account switcher")
                }
                Spacer(Modifier.weight(1f))
                DrivePrismMark(modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "PocketDrive",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Google-style main Account Card
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DriveGoogleRingAvatar(
                                    initial = uiState.config.username.firstOrNull()?.uppercase() ?: "L",
                                    isSelfHosted = isSelfHosted,
                                    hasPendingSync = uiState.pendingSyncCount > 0,
                                    size = 46.dp
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = uiState.config.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isSelfHosted) {
                                            "@${uiState.config.username} · ${uiState.config.serverUrl}"
                                        } else {
                                            "On-device Local Vault"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    onDismiss()
                                    onManageAccount()
                                },
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("account_overlay_manage_btn")
                            ) {
                                Text(if (isSelfHosted) "Manage your Account" else "Manage Account & Setup")
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        // Switchable saved accounts + Local Vault
                        otherAccounts.forEach { account ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = account.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = "@${account.username} · ${account.serverUrl}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingContent = {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = account.username.firstOrNull()?.uppercase() ?: "U",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .clickable {
                                        onDismiss()
                                        onSwitchAccount(account)
                                    }
                                    .testTag("overlay_switch_account_${account.username}")
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        if (isSelfHosted) {
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = "Use Local Vault (On-Device)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                leadingContent = {
                                    Icon(
                                        imageVector = Icons.Filled.PhoneAndroid,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .clickable {
                                        onDismiss()
                                        onSwitchLocalVault()
                                    }
                                    .testTag("overlay_local_vault_btn")
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        ListItem(
                            headlineContent = {
                                Text(
                                    text = "Add another account",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .clickable {
                                    onDismiss()
                                    onAddAccount()
                                }
                                .testTag("account_overlay_add_btn")
                        )
                    }
                }

                // Bottom action card: Settings, Guest link, & compact Storage summary
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Column {
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = if (isSelfHosted) {
                                        "${formatBytes(usedBytes)} of ${formatBytes(totalBytes)} used"
                                    } else {
                                        "${formatBytes(usedBytes)} stored locally"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            supportingContent = {
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    strokeCap = StrokeCap.Round,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.CloudQueue,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable {
                                onDismiss()
                                onOpenStorage()
                            }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ListItem(
                            headlineContent = { Text(strings.releaseStorage, fontWeight = FontWeight.Medium) },
                            supportingContent = { Text("Clear synced offline & temp caches safely") },
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.CleaningServices,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .clickable {
                                    onDismiss()
                                    onReleaseStorage()
                                }
                                .testTag("account_overlay_release_storage_btn")
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ListItem(
                            headlineContent = { Text("Open shared link as Guest", fontWeight = FontWeight.Medium) },
                            leadingContent = { Icon(Icons.Filled.Public, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .clickable {
                                    onDismiss()
                                    onOpenGuestShareDialog()
                                }
                                .testTag("account_overlay_guest_btn")
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ListItem(
                            headlineContent = { Text("Drive settings", fontWeight = FontWeight.Medium) },
                            leadingContent = { Icon(Icons.Filled.Settings, contentDescription = null) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .clickable {
                                    onDismiss()
                                    onOpenSettings()
                                }
                                .testTag("account_overlay_settings_btn")
                        )
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
fun ManageAccountDialog(
    uiState: DriveUiState,
    onDismiss: () -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onOpenServerHub: () -> Unit,
    onSignOut: () -> Unit
) {
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    var nameBuffer by remember(uiState.config.displayName) { mutableStateOf(uiState.config.displayName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .widthIn(max = 500.dp)
            .padding(horizontal = 24.dp)
            .testTag("manage_account_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DriveGoogleRingAvatar(
                    initial = uiState.config.username.firstOrNull()?.uppercase() ?: "L",
                    isSelfHosted = isSelfHosted,
                    hasPendingSync = uiState.pendingSyncCount > 0,
                    size = 38.dp
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Manage Account", fontWeight = FontWeight.Bold)
                    Text(
                        text = if (isSelfHosted) "@${uiState.config.username}" else "Local Vault",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isSelfHosted) {
                    OutlinedTextField(
                        value = nameBuffer,
                        onValueChange = { nameBuffer = it },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("Display name") },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (nameBuffer.trim().length >= 2) {
                                        onUpdateDisplayName(nameBuffer)
                                        onDismiss()
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = "Save name")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onUpdateDisplayName(nameBuffer)
                            onDismiss()
                        },
                        enabled = nameBuffer.trim().length >= 2 && nameBuffer.trim() != uiState.config.displayName,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save Profile Name")
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenServerHub()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Server Connection & Bundle")
                    }
                    TextButton(
                        onClick = {
                            onDismiss()
                            onSignOut()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Sign Out Active Account", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(
                        text = "You are currently using the on-device Local Vault. Connect a self-hosted server to sync files and collaborate across accounts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenServerHub()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Set Up Self-Hosted Server")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
