package com.example.ui.components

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
import com.example.data.local.ActivityEventEntity
import com.example.data.local.CommentEntity
import com.example.data.local.DriveRole
import com.example.data.local.FileItemEntity
import com.example.data.local.ResolvedPermission
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun AccessRolesDialog(
    item: FileItemEntity,
    permissions: List<ResolvedPermission>,
    isReadOnly: Boolean,
    onDismiss: () -> Unit,
    onAddPermission: (principalKind: String, name: String, role: DriveRole) -> Unit,
    onRemovePermission: (ResolvedPermission) -> Unit,
    onOpenLinkShare: () -> Unit
) {
    var principalName by remember { mutableStateOf("") }
    var principalKind by remember { mutableStateOf("user") }
    var selectedRole by remember { mutableStateOf(DriveRole.VIEWER) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("access_roles_dialog"),
        icon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
        title = {
            Column {
                Text("Access & roles")
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ListItem(
                        headlineContent = { Text(item.ownerName.ifBlank { "You" }, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("Owner · Full control") },
                        leadingContent = { Icon(Icons.Filled.Person, contentDescription = null) }
                    )
                }

                if (permissions.isEmpty()) {
                    Text(
                        text = "No extra people or groups have access yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    permissions.forEach { perm ->
                        ListItem(
                            headlineContent = { Text(perm.principalName) },
                            supportingContent = {
                                val inheritedLabel = perm.inheritedFromName?.let { " · Inherited from $it" }.orEmpty()
                                Text("${perm.role.label}$inheritedLabel")
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = if (perm.principalKind == "group") Icons.Filled.Group else Icons.Filled.Person,
                                    contentDescription = null
                                )
                            },
                            trailingContent = {
                                if (!isReadOnly && perm.inheritedFromNodeId == null) {
                                    IconButton(onClick = { onRemovePermission(perm) }) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove access")
                                    }
                                }
                            }
                        )
                    }
                }

                if (!isReadOnly) {
                    HorizontalDivider()
                    Text(
                        text = "Grant access",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = principalKind == "user",
                            onClick = { principalKind = "user" },
                            label = { Text("Person") }
                        )
                        FilterChip(
                            selected = principalKind == "group",
                            onClick = { principalKind = "group" },
                            label = { Text("Group") }
                        )
                    }
                    OutlinedTextField(
                        value = principalName,
                        onValueChange = { principalName = it },
                        label = { Text(if (principalKind == "group") "Group name" else "Username or email") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_principal_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(DriveRole.VIEWER, DriveRole.COMMENTER, DriveRole.EDITOR).forEach { role ->
                            FilterChip(
                                selected = selectedRole == role,
                                onClick = { selectedRole = role },
                                label = { Text(role.label) }
                            )
                        }
                    }
                    Button(
                        enabled = principalName.isNotBlank(),
                        onClick = {
                            onAddPermission(principalKind, principalName.trim(), selectedRole)
                            principalName = ""
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("access_add_btn")
                    ) {
                        Text("Add ${selectedRole.label}")
                    }
                }

                OutlinedButton(
                    onClick = { onDismiss(); onOpenLinkShare() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Password link sharing")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
fun CommentsDialog(
    item: FileItemEntity,
    comments: List<CommentEntity>,
    isReadOnly: Boolean,
    onDismiss: () -> Unit,
    onAddComment: (String) -> Unit,
    onDeleteComment: (String) -> Unit
) {
    var draft by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("comments_dialog"),
        icon = { Icon(Icons.Filled.AddComment, contentDescription = null) },
        title = {
            Column {
                Text("Comments")
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (comments.isEmpty()) {
                    Text(
                        text = "No comments yet. Start a note or review thread below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    comments.forEach { comment ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${comment.authorName} · ${formatRelativeDate(comment.createdAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = comment.body,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                if (!isReadOnly) {
                                    IconButton(onClick = { onDeleteComment(comment.id) }) {
                                        Icon(
                                            Icons.Filled.DeleteOutline,
                                            contentDescription = "Delete comment",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isReadOnly) {
                    HorizontalDivider()
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Add a comment") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("comments_input")
                    )
                }
            }
        },
        confirmButton = {
            if (!isReadOnly) {
                Button(
                    enabled = draft.isNotBlank(),
                    onClick = {
                        onAddComment(draft.trim())
                        draft = ""
                    },
                    modifier = Modifier.testTag("comments_post_btn")
                ) {
                    Text("Post")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (!isReadOnly) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
fun ActivityTimelineDialog(
    item: FileItemEntity,
    events: List<ActivityEventEntity>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("activity_timeline_dialog"),
        icon = { Icon(Icons.Filled.History, contentDescription = null) },
        title = {
            Column {
                Text("Activity log")
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (events.isEmpty()) {
                    Text(
                        text = "No activity recorded for this item yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    events.forEach { ev ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = ev.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${ev.actorName} · ${formatRelativeDate(ev.createdAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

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
