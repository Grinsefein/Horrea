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
