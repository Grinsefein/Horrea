package com.example.ui.components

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
import com.example.data.local.FileItemEntity
import com.example.data.local.SavedAccount
import com.example.data.local.StorageMode
import com.example.ui.DriveUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAppStrings
import com.example.ui.theme.LocalDriveColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewCreationBottomSheet(
    onDismiss: () -> Unit,
    onCreateFolder: () -> Unit,
    onUploadMedia: () -> Unit,
    onUploadFiles: () -> Unit,
    onCreateNote: () -> Unit,
    onScanDocument: () -> Unit = {}
) {
    val driveColors = LocalDriveColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 6.dp)
        ) {
            Text(
                text = "Create new",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
                textAlign = TextAlign.Center
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CreationGridTile(
                    icon = Icons.Filled.CreateNewFolder,
                    label = "Folder",
                    containerColor = driveColors.docBlueContainer,
                    iconTint = driveColors.docBlue,
                    testTag = "sheet_new_folder",
                    onClick = { onDismiss(); onCreateFolder() }
                )
                CreationGridTile(
                    icon = Icons.Filled.PhotoLibrary,
                    label = "Photos & Video",
                    containerColor = driveColors.mediaPurpleContainer,
                    iconTint = driveColors.mediaPurple,
                    testTag = "sheet_upload_media",
                    onClick = { onDismiss(); onUploadMedia() }
                )
                CreationGridTile(
                    icon = Icons.Filled.CameraAlt,
                    label = "Scan",
                    containerColor = driveColors.pdfRedContainer,
                    iconTint = driveColors.pdfRed,
                    testTag = "sheet_scan_document",
                    onClick = { onDismiss(); onScanDocument() }
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CreationGridTile(
                    icon = Icons.Filled.UploadFile,
                    label = "Upload File",
                    containerColor = driveColors.sheetGreenContainer,
                    iconTint = driveColors.sheetGreen,
                    testTag = "sheet_upload_file",
                    onClick = { onDismiss(); onUploadFiles() }
                )
                CreationGridTile(
                    icon = Icons.Filled.EditNote,
                    label = "New Note",
                    containerColor = driveColors.starAmberContainer,
                    iconTint = driveColors.starAmber,
                    testTag = "sheet_new_note",
                    onClick = { onDismiss(); onCreateNote() }
                )
            }

            Spacer(Modifier.height(22.dp))
        }
    }
}

@Composable
private fun CreationGridTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    iconTint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(96.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
            .testTag(testTag)
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            modifier = Modifier.size(60.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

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
        allFolders.filter { it.id !in excludedIds && it.id != currentParentId }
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
                            modifier = Modifier.clickable { onConfirmMove(null) }
                        )
                    }
                }
                items(validTargets, key = { it.id }) { folder ->
                    ListItem(
                        headlineContent = { Text(folder.name) },
                        leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                        modifier = Modifier.clickable { onConfirmMove(folder.id) }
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

@Composable
fun ShareLinkDialog(
    item: FileItemEntity,
    isSelfHosted: Boolean,
    isReadOnly: Boolean = false,
    onDismiss: () -> Unit,
    onCreateLink: (expiresInHours: Int?, password: String?) -> Unit,
    onRevokeLink: () -> Unit,
    onShareLocalFile: () -> Unit,
    onConnectServer: () -> Unit,
    onCopiedToast: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var selectedExpiry by remember { mutableStateOf<Int?>(null) }
    var sharePassword by remember { mutableStateOf("") }
    val shareUrl = item.shareUrl
    val driveColors = LocalDriveColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp),
        title = { Text("Share \"${item.name}\"", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (shareUrl != null) driveColors.sheetGreenContainer
                            else MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (shareUrl != null) Icons.Filled.Public else Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = if (shareUrl != null) driveColors.sheetGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (shareUrl != null) "Anyone with the link" else "Restricted",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (shareUrl != null) "Viewer · Public web access" else "Only available inside your vault",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!isSelfHosted) {
                    Text(
                        text = if (item.isFolder) {
                            "Connect a Self-Hosted Server to generate a public guest folder link."
                        } else {
                            "Connect a Self-Hosted Server to generate web share links, or send a file copy directly."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!item.isFolder) {
                        Button(
                            onClick = { onDismiss(); onShareLocalFile() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Send File Copy")
                        }
                    }
                    OutlinedButton(
                        onClick = { onDismiss(); onConnectServer() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Dns, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Connect Self-Hosted Server")
                    }
                } else if (shareUrl == null) {
                    if (isReadOnly) {
                        Text(
                            text = "Read-only mode is active. Creating or editing server share links is disabled, though you can still send a file copy.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!item.isFolder) {
                            Button(
                                onClick = { onDismiss(); onShareLocalFile() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Send File Copy")
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = selectedExpiry == null,
                                onClick = { selectedExpiry = null },
                                label = { Text("No expiry") }
                            )
                            FilterChip(
                                selected = selectedExpiry == 24,
                                onClick = { selectedExpiry = 24 },
                                label = { Text("24h") }
                            )
                            FilterChip(
                                selected = selectedExpiry == 168,
                                onClick = { selectedExpiry = 168 },
                                label = { Text("7d") }
                            )
                        }
                        OutlinedTextField(
                            value = sharePassword,
                            onValueChange = { sharePassword = it },
                            label = { Text("Optional password") },
                            placeholder = { Text("Leave blank for public link") },
                            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("share_password_input")
                        )
                        Button(
                            onClick = { onCreateLink(selectedExpiry, sharePassword.trim().takeIf { it.isNotEmpty() }) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_share_link_button")
                        ) {
                            Icon(Icons.Filled.Link, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (sharePassword.isNotBlank()) "Create Protected Link" else "Allow Anyone With Link")
                        }
                    }
                } else {
                    val qrBmp = remember(shareUrl) { generateQrBitmap(shareUrl, 360) }
                    if (qrBmp != null) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBmp.asImageBitmap(),
                                contentDescription = "Share link QR code",
                                modifier = Modifier
                                    .size(152.dp)
                                    .clip(RoundedCornerShape(16.dp))
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = shareUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                clipboard.setText(AnnotatedString(shareUrl))
                                onCopiedToast()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy link")
                        }
                        if (!isReadOnly) {
                            OutlinedButton(
                                onClick = onRevokeLink,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Restrict")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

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

@Composable
fun GuestShareLinkPromptDialog(
    initialInput: String,
    onDismiss: () -> Unit,
    onOpenGuestLink: (String) -> Unit
) {
    var linkText by remember { mutableStateOf(initialInput) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .widthIn(max = 500.dp)
            .padding(horizontal = 24.dp),
        title = { Text("Open Shared Link as Guest", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = linkText,
                onValueChange = { linkText = it },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text("Share URL or Token") },
                placeholder = { Text("http://192.168.1.50:8443/s/token") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("guest_prompt_input")
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onOpenGuestLink(linkText)
                },
                enabled = linkText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("guest_prompt_open_btn")
            ) {
                Text("Open")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
