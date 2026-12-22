package com.lateinlabs.pocketdrive.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncState
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.components.AnimatedSyncWaveBar
import com.lateinlabs.pocketdrive.ui.components.formatRelativeDate
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import java.net.URI

@Composable
fun ServerHubScreen(
    uiState: DriveUiState,
    composeYamlPreview: String,
    onBack: () -> Unit,
    onConnectManual: (url: String, user: String, pass: String, isRegister: Boolean, passcode: String?) -> Unit,
    onScanQrClick: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchLocalVault: () -> Unit,
    onSyncNow: () -> Unit,
    onSaveToDownloadsClick: () -> Unit,
    onShareZipClick: () -> Unit,
    onSaveAsZipClick: () -> Unit,
    onCopyComposeSnippet: () -> Unit,
    onPingGrpc: () -> Unit = {},
    onSyncGrpc: () -> Unit = {}
) {
    BackHandler { onBack() }

    val clipboard = LocalClipboardManager.current
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    var serverUrl by remember(uiState.config.serverUrl) {
        mutableStateOf(uiState.config.serverUrl.ifBlank { "http://192.168.1.100:8443" })
    }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var adminPasscode by remember { mutableStateOf("") }
    var isRegisterMode by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AnimatedVisibility(visible = uiState.isConnecting || uiState.isExportingBundle) {
            AnimatedSyncWaveBar(modifier = Modifier.fillMaxWidth())
        }
        Image(
            painter = painterResource(id = R.drawable.img_server_hub_1797331969754),
            contentDescription = "Self-hosted server illustration",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(155.dp)
                .clip(RoundedCornerShape(24.dp))
        )

        // Downloadable Self-Host Server Bundle right at the top
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Download Self-Hosted Server",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "High-performance Node.js 24 + SQLite WAL + Docker server with chunked uploads, gzip compression, ETag caching, and QR pairing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSaveToDownloadsClick,
                        enabled = !uiState.isExportingBundle,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_downloads_zip_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save to Downloads")
                    }
                    FilledTonalButton(
                        onClick = onShareZipClick,
                        enabled = !uiState.isExportingBundle,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("share_server_zip_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onSaveAsZipClick) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save As...")
                    }
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(composeYamlPreview))
                            onCopyComposeSnippet()
                        }
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy docker-compose.yml")
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Text(
                        text = composeYamlPreview.ifBlank { "services:\n  pocketdrive:\n    ports:\n      - \"8443:8443\"" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }
        }

        // Current connection status
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = LocalDriveColors.current.surfaceNav)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isSelfHosted) Icons.Filled.CloudDone else Icons.Filled.CloudQueue,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isSelfHosted) "Connected to Self-Hosted Server" else "Local Vault Mode",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isSelfHosted) {
                                "${uiState.config.username} @ ${uiState.config.serverUrl}"
                            } else {
                                "Files stay on this device until you pair your server."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    GrpcStatusPillBadge(
                        state = uiState.grpcStatus.state,
                        activeStreams = uiState.grpcStatus.activeStreams,
                        latencyMs = uiState.grpcStatus.latencyMs,
                        testTag = "grpc_header_badge"
                    )
                }

                if (isSelfHosted) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onSyncNow,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sync Now")
                        }
                        OutlinedButton(
                            onClick = onSwitchLocalVault,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Local Vault")
                        }
                    }
                    TextButton(
                        onClick = onDisconnect,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Sign Out & Disconnect", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // High-performance gRPC Bidirectional Sync telemetry card
        val grpcHost = remember(serverUrl) {
            runCatching {
                val raw = serverUrl.trim()
                URI(if ("://" in raw) raw else "http://$raw").host
            }.getOrNull().takeUnless { it.isNullOrBlank() } ?: "192.168.1.100"
        }
        val grpcEndpoint = uiState.grpcStatus.endpoint.ifBlank { "grpc://$grpcHost:${uiState.config.grpcPort}" }
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("server_grpc_card")
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "gRPC Bidirectional Sync",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = uiState.grpcStatus.transport,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = "Full-duplex HTTP/2 Protobuf streaming delivers instant cross-device delta sync with automatic gRPC-Web fallback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = grpcEndpoint,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            modifier = Modifier.weight(1f)
                        )
                        androidx.compose.material3.IconButton(
                            onClick = { clipboard.setText(AnnotatedString(grpcEndpoint)) },
                            modifier = Modifier.testTag("copy_grpc_endpoint_button")
                        ) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                contentDescription = "Copy gRPC endpoint",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GrpcStatTile(
                        label = "Streams",
                        value = uiState.grpcStatus.activeStreams.toString(),
                        modifier = Modifier.weight(1f)
                    )
                    GrpcStatTile(
                        label = "RTT",
                        value = if (uiState.grpcStatus.latencyMs > 0L) "${uiState.grpcStatus.latencyMs} ms" else "—",
                        modifier = Modifier.weight(1f)
                    )
                    GrpcStatTile(
                        label = "Frames",
                        value = "${uiState.grpcStatus.framesIn}/${uiState.grpcStatus.framesOut}",
                        modifier = Modifier.weight(1f)
                    )
                }
                uiState.grpcStatus.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onPingGrpc,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ping_grpc_button")
                    ) {
                        Text("Test Ping")
                    }
                    FilledTonalButton(
                        onClick = onSyncGrpc,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sync_grpc_button")
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync Stream")
                    }
                }
            }
        }

        // Connect / Pair Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pair Your Server",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FilledTonalButton(
                        onClick = onScanQrClick,
                        modifier = Modifier.testTag("hub_scan_qr_button")
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !isRegisterMode,
                        onClick = { isRegisterMode = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) {
                        Text("Sign In")
                    }
                    SegmentedButton(
                        selected = isRegisterMode,
                        onClick = { isRegisterMode = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) {
                        Text("Create Account")
                    }
                }

                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Server URL") },
                    placeholder = { Text("http://192.168.1.50:8443") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_url_input")
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username or email") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_username_input")
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_password_input")
                )
                if (isRegisterMode) {
                    OutlinedTextField(
                        value = adminPasscode,
                        onValueChange = { adminPasscode = it },
                        label = { Text("Admin Passcode (only if configured in env)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Button(
                    onClick = {
                        onConnectManual(serverUrl, username, password, isRegisterMode, adminPasscode)
                    },
                    enabled = !uiState.isConnecting && serverUrl.isNotBlank() && username.isNotBlank() && password.length >= (if (isRegisterMode) 8 else 1),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_connect_button")
                ) {
                    if (uiState.isConnecting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (isRegisterMode) "Create Account & Connect" else "Sign In & Sync")
                }
            }
        }

        Spacer(Modifier.height(80.dp))
    }
}

@Composable
fun SyncQueueScreen(
    uiState: DriveUiState,
    onBack: () -> Unit,
    onSyncNow: () -> Unit,
    onRetryFailed: () -> Unit
) {
    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Background Sync Queue (${uiState.syncOps.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (uiState.syncOps.any { it.status == SyncOpStatus.FAILED.name }) {
                    OutlinedButton(onClick = onRetryFailed) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                }
                FilledTonalButton(onClick = onSyncNow) {
                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync")
                }
            }
        }

        if (uiState.syncOps.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (uiState.config.activeMode == StorageMode.SELF_HOSTED) {
                            Icons.Filled.CloudDone
                        } else {
                            Icons.Filled.CloudOff
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("All changes are up to date", style = MaterialTheme.typography.titleMedium)
                    if (uiState.config.lastSyncAt > 0L) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Last synced ${formatRelativeDate(uiState.config.lastSyncAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.syncOps, key = { it.opId }) { op ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = op.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${op.operationType} · ${op.status}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (op.status == SyncOpStatus.FAILED.name) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                            op.lastError?.let { err ->
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GrpcStatusPillBadge(
    state: GrpcSyncState,
    activeStreams: Int,
    latencyMs: Long,
    testTag: String
) {
    val isLive = state == GrpcSyncState.STREAMING || state == GrpcSyncState.CONNECTED
    val isBusy = state == GrpcSyncState.CONNECTING || state == GrpcSyncState.RECONNECTING
    val dotColor = when (state) {
        GrpcSyncState.STREAMING -> MaterialTheme.colorScheme.primary
        GrpcSyncState.CONNECTED -> MaterialTheme.colorScheme.tertiary
        GrpcSyncState.CONNECTING, GrpcSyncState.RECONNECTING -> MaterialTheme.colorScheme.secondary
        GrpcSyncState.ERROR -> MaterialTheme.colorScheme.error
        GrpcSyncState.IDLE -> MaterialTheme.colorScheme.outline
    }
    val containerColor = when (state) {
        GrpcSyncState.STREAMING -> MaterialTheme.colorScheme.primaryContainer
        GrpcSyncState.CONNECTED -> MaterialTheme.colorScheme.tertiaryContainer
        GrpcSyncState.ERROR -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (state) {
        GrpcSyncState.STREAMING -> MaterialTheme.colorScheme.onPrimaryContainer
        GrpcSyncState.CONNECTED -> MaterialTheme.colorScheme.onTertiaryContainer
        GrpcSyncState.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val pulseTransition = rememberInfiniteTransition(label = "grpc_badge_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isLive || isBusy) 1.38f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (state == GrpcSyncState.STREAMING) 850 else 1500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "grpc_dot_scale"
    )
    val label = when {
        state == GrpcSyncState.STREAMING && activeStreams > 0 -> "H2 · $activeStreams"
        latencyMs > 0L && isLive -> "${latencyMs}ms"
        else -> state.label
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        modifier = Modifier.testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = pulseScale
                        scaleY = pulseScale
                    }
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
        }
    }
}

@Composable
private fun GrpcStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

