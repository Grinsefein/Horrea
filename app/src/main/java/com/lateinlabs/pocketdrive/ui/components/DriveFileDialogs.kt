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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionsBottomSheet(
    item: FileItemEntity,
    isReadOnly: Boolean = false,
    isSpamView: Boolean = false,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleOffline: () -> Unit,
    onMakeCopy: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onOpenWith: () -> Unit,
    onExport: () -> Unit,
    onDetails: () -> Unit,
    onOpenVersions: () -> Unit = {},
    onOpenAccess: () -> Unit = {},
    onOpenComments: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onCreateShortcut: () -> Unit = {},
    onToggleSpam: () -> Unit = {},
    onTrash: () -> Unit
) {
    val visual = rememberFileVisualStyle(item)
    val sheetItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(visual.containerTint),
                    contentAlignment = Alignment.Center
                ) {
                    DriveFileTypeBadge(item = item, size = 24.dp)
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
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
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(vertical = 4.dp)
            )

            ListItem(
                headlineContent = { Text("Share") },
                supportingContent = { Text(if (item.shareToken != null) "Anyone with link can view" else "Manage access & link") },
                leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) },
                colors = sheetItemColors,
                modifier = Modifier.clickable { onDismiss(); onShare() }
            )

            if (!isReadOnly) {
                ListItem(
                    headlineContent = { Text(if (item.isStarred) "Remove from Starred" else "Add to Starred") },
                    leadingContent = {
                        Icon(
                            imageVector = if (item.isStarred) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = null
                        )
                    },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onToggleStar() }
                )
            }

            if (!item.isFolder) {
                ListItem(
                    headlineContent = { Text("Make available offline") },
                    leadingContent = { Icon(Icons.Filled.OfflinePin, contentDescription = null) },
                    trailingContent = {
                        Switch(
                            checked = item.isOfflinePinned,
                            onCheckedChange = { onDismiss(); onToggleOffline() }
                        )
                    },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onToggleOffline() }
                )
                if (!isReadOnly) {
                    ListItem(
                        headlineContent = { Text("Make a copy") },
                        leadingContent = { Icon(Icons.Filled.FileCopy, contentDescription = null) },
                        colors = sheetItemColors,
                        modifier = Modifier.clickable { onDismiss(); onMakeCopy() }
                    )
                }
                ListItem(
                    headlineContent = { Text("Open with...") },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onOpenWith() }
                )
                ListItem(
                    headlineContent = { Text("Download") },
                    leadingContent = { Icon(Icons.Filled.Download, contentDescription = null) },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onExport() }
                )
            }

            if (!isReadOnly) {
                ListItem(
                    headlineContent = { Text("Rename") },
                    leadingContent = { Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null) },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onRename() }
                )
                ListItem(
                    headlineContent = { Text("Move") },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null) },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onMove() }
                )
            }
            ListItem(
                headlineContent = { Text("Details & activity") },
                leadingContent = { Icon(Icons.Filled.Info, contentDescription = null) },
                colors = sheetItemColors,
                modifier = Modifier.clickable { onDismiss(); onDetails() }
            )
            ListItem(
                headlineContent = { Text("Access & roles") },
                supportingContent = { Text("People, groups & inherited permissions") },
                leadingContent = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                colors = sheetItemColors,
                modifier = Modifier
                    .clickable { onDismiss(); onOpenAccess() }
                    .testTag("action_access_roles")
            )
            ListItem(
                headlineContent = { Text("Comments") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = null) },
                colors = sheetItemColors,
                modifier = Modifier
                    .clickable { onDismiss(); onOpenComments() }
                    .testTag("action_comments")
            )
            ListItem(
                headlineContent = { Text("Activity log") },
                leadingContent = { Icon(Icons.Filled.History, contentDescription = null) },
                colors = sheetItemColors,
                modifier = Modifier
                    .clickable { onDismiss(); onOpenActivity() }
                    .testTag("action_activity")
            )
            if (!isReadOnly) {
                ListItem(
                    headlineContent = { Text("Create shortcut") },
                    leadingContent = { Icon(Icons.Filled.Shortcut, contentDescription = null) },
                    colors = sheetItemColors,
                    modifier = Modifier
                        .clickable { onDismiss(); onCreateShortcut() }
                        .testTag("action_create_shortcut")
                )
            }
            if (!item.isFolder) {
                ListItem(
                    headlineContent = { Text("Version history") },
                    leadingContent = { Icon(Icons.Filled.History, contentDescription = null) },
                    colors = sheetItemColors,
                    modifier = Modifier
                        .clickable { onDismiss(); onOpenVersions() }
                        .testTag("action_version_history")
                )
            }
            if (!isReadOnly) {
                ListItem(
                    headlineContent = {
                        Text(if (isSpamView || item.isSpam) "Not spam" else "Report spam")
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Filled.Report,
                            contentDescription = null
                        )
                    },
                    colors = sheetItemColors,
                    modifier = Modifier
                        .clickable { onDismiss(); onToggleSpam() }
                        .testTag("action_toggle_spam")
                )
                ListItem(
                    headlineContent = {
                        Text("Remove", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                    },
                    leadingContent = {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    colors = sheetItemColors,
                    modifier = Modifier.clickable { onDismiss(); onTrash() }
                )
            }
        }
    }
}

@Composable
fun FileDetailsDialog(
    item: FileItemEntity,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DriveFileTypeBadge(item = item, size = 24.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = item.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailRow("Type", if (item.isFolder) "Google-style Folder" else item.mimeType)
                if (!item.isFolder) {
                    DetailRow("Size", formatBytes(item.sizeBytes))
                    DetailRow("Offline", if (item.isOfflinePinned) "Available offline" else "Online / cached on demand")
                }
                DetailRow("Sync status", item.syncStatus.lowercase().replace('_', ' '))
                DetailRow("Sharing", if (item.shareToken != null) "Anyone with the link" else "Restricted")
                DetailRow("Modified", formatFullTimestamp(item.updatedAt))
                DetailRow("Created", formatFullTimestamp(item.createdAt))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
fun CreateFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf("Untitled folder") }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
        title = { Text("New folder", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text("Folder name") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("folder_name_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("confirm_create_folder")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CreateNoteDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, content: String) -> Unit
) {
    var title by remember { mutableStateOf("Quick Note.md") }
    var content by remember { mutableStateOf("# Notes\n\n") }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
        title = { Text("New note", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("Filename") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    minLines = 5,
                    maxLines = 8,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("Content") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, content) },
                enabled = title.isNotBlank(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun RenameItemDialog(
    item: FileItemEntity,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(item.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
        title = { Text("Rename", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text("New name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun MoveItemDialog(
    title: String,
    excludedIds: Set<String>,
    currentParentId: String?,
    allFolders: List<FileItemEntity>,
    onDismiss: () -> Unit,
    onConfirmMove: (String?) -> Unit
) {
    val validTargets = remember(allFolders, excludedIds, currentParentId) {
        val childrenByParent = allFolders.groupBy { it.parentId }
        val forbidden = excludedIds.toMutableSet()
        val queue = ArrayDeque(excludedIds)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            childrenByParent[current].orEmpty().forEach { child ->
                if (forbidden.add(child.id)) {
                    queue.add(child.id)
                }
            }
        }
        allFolders.filter { it.id !in forbidden && it.id != currentParentId }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            LazyColumn(modifier = Modifier.height(260.dp)) {
                if (currentParentId != null || excludedIds.size > 1) {
                    item {
                        ListItem(
                            headlineContent = { Text("My Drive (Root)") },
                            leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                            modifier = Modifier
                                .clickable { onConfirmMove(null) }
                                .testTag("move_target_root")
                        )
                    }
                }
                items(validTargets, key = { it.id }) { folder ->
                    ListItem(
                        headlineContent = { Text(folder.name) },
                        leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                        modifier = Modifier
                            .clickable { onConfirmMove(folder.id) }
                            .testTag("move_target_${folder.id}")
                    )
                }
                if (validTargets.isEmpty() && currentParentId == null) {
                    item {
                        Text(
                            text = "Create another folder first to move items into it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
