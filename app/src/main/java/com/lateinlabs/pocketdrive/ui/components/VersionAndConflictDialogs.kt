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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.repository.ConflictChoice
import com.lateinlabs.pocketdrive.data.repository.FileVersionSummary
import java.text.DateFormat
import java.util.Date

@Composable
fun VersionHistoryDialog(
    fileName: String,
    currentVersion: Int,
    versions: List<FileVersionSummary>,
    isLoading: Boolean,
    isReadOnly: Boolean,
    onRestore: (FileVersionSummary) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.History, contentDescription = null) },
        title = { Text("Version history") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("version_history_dialog"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "$fileName · Current v$currentVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                if (isLoading) {
                    ExpressiveOrbitLoadingState(
                        title = "Loading versions…",
                        subtitle = "Fetching snapshots from vault & server",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    )
                } else if (versions.isEmpty()) {
                    Text(
                        text = "No previous versions saved yet. Edit and save this file to automatically keep snapshots (up to 10).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    versions.forEach { ver ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "Version ${ver.version}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (ver.isRemote) "Server" else "Device",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ver.createdAt))} · ${formatBytesCompact(ver.sizeBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!isReadOnly) {
                                    FilledTonalButton(
                                        onClick = { onRestore(ver) },
                                        modifier = Modifier.testTag("restore_version_${ver.version}")
                                    ) {
                                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Restore")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun ConflictResolverDialog(
    item: FileItemEntity,
    onResolve: (ConflictChoice) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = { Text("Sync conflict detected") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("conflict_resolver_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "\"${item.name}\" was changed on both this device and the server. Choose which version to keep — nothing will be lost if you keep both.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = { onResolve(ConflictChoice.KEEP_BOTH) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conflict_keep_both_btn")
                ) {
                    Text("Keep both (save local copy)")
                }
                FilledTonalButton(
                    onClick = { onResolve(ConflictChoice.KEEP_MINE) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conflict_keep_mine_btn")
                ) {
                    Text("Keep mine (overwrite server)")
                }
                OutlinedButton(
                    onClick = { onResolve(ConflictChoice.KEEP_SERVER) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("conflict_keep_server_btn")
                ) {
                    Icon(Icons.Filled.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Keep server version")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Later") }
        }
    )
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.1f MB", mb)
}
