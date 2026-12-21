package com.lateinlabs.pocketdrive.ui.components

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.SharedDriveEntity

data class IncomingSharePayload(
    val uris: List<Uri> = emptyList(),
    val sharedText: String? = null,
    val suggestedTitle: String = ""
) {
    val isEmpty: Boolean get() = uris.isEmpty() && sharedText.isNullOrBlank()
    val isTextOnly: Boolean get() = uris.isEmpty() && !sharedText.isNullOrBlank()
}

@Composable
fun SaveToDriveDialog(
    payload: IncomingSharePayload,
    folders: List<FileItemEntity>,
    sharedDrives: List<SharedDriveEntity>,
    defaultParentId: String?,
    defaultDriveId: String?,
    onDismiss: () -> Unit,
    onConfirmSave: (title: String, parentId: String?, driveId: String?) -> Unit
) {
    var title by remember(payload) {
        mutableStateOf(
            payload.suggestedTitle.ifBlank {
                if (payload.isTextOnly) "Shared note.md" else ""
            }
        )
    }
    var selectedParentId by remember(defaultParentId) { mutableStateOf(defaultParentId) }
    var selectedDriveId by remember(defaultDriveId) { mutableStateOf(defaultDriveId) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("save_to_drive_dialog"),
        icon = { Icon(Icons.Filled.CloudUpload, contentDescription = null) },
        title = { Text("Save to PocketDrive") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val summary = when {
                                payload.uris.size == 1 -> "1 shared file ready to save"
                                payload.uris.size > 1 -> "${payload.uris.size} shared files ready to save"
                                else -> "Shared text note"
                            }
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!payload.sharedText.isNullOrBlank()) {
                                Text(
                                    text = payload.sharedText.take(120),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (payload.isTextOnly) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Note filename") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_to_drive_title_input")
                    )
                }

                Text(
                    text = "Destination",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                FilterChip(
                    selected = selectedParentId == null && selectedDriveId == null,
                    onClick = {
                        selectedParentId = null
                        selectedDriveId = null
                    },
                    label = { Text("My Drive (root)") },
                    leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )

                if (sharedDrives.isNotEmpty()) {
                    Text(
                        text = "Shared Drives",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    sharedDrives.forEach { drive ->
                        FilterChip(
                            selected = selectedDriveId == drive.id && selectedParentId == null,
                            onClick = {
                                selectedDriveId = drive.id
                                selectedParentId = null
                            },
                            label = { Text(drive.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.FolderShared,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                }

                val rootFolders = folders.filter { !it.isTrashed && !it.isSpam && it.driveId == null }.take(8)
                if (rootFolders.isNotEmpty()) {
                    Text(
                        text = "Folders",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    rootFolders.forEach { folder ->
                        FilterChip(
                            selected = selectedParentId == folder.id,
                            onClick = {
                                selectedParentId = folder.id
                                selectedDriveId = folder.driveId
                            },
                            label = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmSave(title.trim(), selectedParentId, selectedDriveId) },
                modifier = Modifier.testTag("save_to_drive_confirm_btn")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
