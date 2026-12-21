package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Shortcut
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.lateinlabs.pocketdrive.data.local.ActivityEventEntity
import com.lateinlabs.pocketdrive.data.local.CommentEntity
import com.lateinlabs.pocketdrive.data.local.DriveRole
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.ResolvedPermission
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily

@Composable
fun CreateSharedDriveDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("create_shared_drive_dialog"),
        icon = { Icon(Icons.Filled.FolderShared, contentDescription = null) },
        title = { Text("New Shared Drive") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Team or project name") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("shared_drive_name_input")
            )
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name.trim()) },
                modifier = Modifier.testTag("shared_drive_create_btn")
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
fun CreateShortcutDialog(
    target: FileItemEntity,
    folders: List<FileItemEntity>,
    onDismiss: () -> Unit,
    onCreate: (parentId: String?, name: String) -> Unit
) {
    var shortcutName by remember(target) { mutableStateOf("${target.name} (Shortcut)") }
    var selectedParentId by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("create_shortcut_dialog"),
        icon = { Icon(Icons.Filled.Shortcut, contentDescription = null) },
        title = { Text("Create shortcut") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = shortcutName,
                    onValueChange = { shortcutName = it },
                    label = { Text("Shortcut name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Place in", style = MaterialTheme.typography.labelLarge)
                FilterChip(
                    selected = selectedParentId == null,
                    onClick = { selectedParentId = null },
                    label = { Text("My Drive (root)") }
                )
                folders.filter { !it.isTrashed && !it.isSpam }.take(8).forEach { folder ->
                    FilterChip(
                        selected = selectedParentId == folder.id,
                        onClick = { selectedParentId = folder.id },
                        label = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = shortcutName.isNotBlank(),
                onClick = { onCreate(selectedParentId, shortcutName.trim()) }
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
fun RustBlueprintSpecDialog(
    specContent: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("rust_spec_dialog"),
        icon = { Icon(Icons.Filled.Terminal, contentDescription = null) },
        title = { Text("Rust Blueprint Spec") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Included as RUST_BLUEPRINT_SPEC.md inside pocketdrive-server.zip.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = specContent.ifBlank { "Rust rewrite specification bundled in server assets." }.take(6000),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
