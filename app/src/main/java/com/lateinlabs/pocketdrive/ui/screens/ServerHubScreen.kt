package com.lateinlabs.pocketdrive.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.grpc.GrpcSyncState
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncOpStatus
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.components.AnimatedSyncWaveBar
import com.lateinlabs.pocketdrive.ui.components.formatRelativeDate
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import com.lateinlabs.pocketdrive.ui.theme.m3PopEntrance
import com.lateinlabs.pocketdrive.ui.theme.m3StaggeredEntrance

@Composable
fun ServerHubScreen(
    uiState: DriveUiState,
    onBack: () -> Unit,
    onSignIn: (emailOrUsername: String, password: String) -> Unit,
    onOpenBrowserAuth: () -> Unit,
    onSignInWithCode: (code: String) -> Unit,
    onScanQrClick: () -> Unit,
    onOpenWebDrive: () -> Unit,
    onDisconnect: () -> Unit,
    onSwitchLocalVault: () -> Unit,
    onSyncNow: () -> Unit
) {
    BackHandler { onBack() }

    val isSignedIn = uiState.config.activeMode == StorageMode.SELF_HOSTED
    var showAddAccount by remember(isSignedIn) { mutableStateOf(!isSignedIn) }
    var showCodeEntry by remember { mutableStateOf(false) }
    var identifier by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var oneTimeCode by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AnimatedVisibility(visible = uiState.isConnecting) {
            AnimatedSyncWaveBar(modifier = Modifier.fillMaxWidth())
        }

        if (isSignedIn) {
            val initial = uiState.config.displayName
                .ifBlank { uiState.config.username }
                .firstOrNull()?.uppercaseChar()?.toString() ?: "P"

            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = LocalDriveColors.current.surfaceNav),
                modifier = Modifier
                    .m3StaggeredEntrance(0)
                    .testTag("account_status_card")
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = initial,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.config.displayName.ifBlank { uiState.config.username },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = uiState.config.username,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LiveSyncPillBadge(
                            state = uiState.grpcStatus.state,
                            testTag = "grpc_header_badge"
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onSyncNow,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("account_sync_now_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sync Now")
                        }
                        OutlinedButton(
                            onClick = onOpenWebDrive,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_web_drive_button")
                        ) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Web Drive")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onSwitchLocalVault) {
                            Icon(Icons.Filled.CloudQueue, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Local Vault")
                        }
                        TextButton(
                            onClick = onDisconnect,
                            modifier = Modifier.testTag("account_sign_out_button")
                        ) {
                            Icon(
                                Icons.Filled.Logout,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Sign Out", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = { showAddAccount = !showAddAccount },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("toggle_add_account_button")
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (showAddAccount) "Hide sign-in form" else "Sign in to another account")
            }
        } else {
            Image(
                painter = painterResource(id = R.drawable.img_server_hub_1797331969754),
                contentDescription = "PocketDrive cloud sync illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .m3PopEntrance(scaleFrom = 0.94f)
            )

            Column(
                modifier = Modifier.m3StaggeredEntrance(1),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Sign in to PocketDrive",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Use your existing account to sync files and share links across devices. New accounts are created in your browser.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(
            visible = showAddAccount,
            enter = fadeIn(DriveMotion.expressiveEffectsFast()) + expandVertically(DriveMotion.expressiveIntSize()),
            exit = fadeOut(DriveMotion.expressiveEffectsFast()) + shrinkVertically(DriveMotion.intSizeSpring())
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.m3StaggeredEntrance(2)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Existing account",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        OutlinedTextField(
                            value = identifier,
                            onValueChange = { identifier = it },
                            label = { Text("Email or username") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("server_username_input")
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Filled.VisibilityOff
                                        } else {
                                            Icons.Filled.Visibility
                                        },
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("server_password_input")
                        )

                        Button(
                            onClick = { onSignIn(identifier, password) },
                            enabled = !uiState.isConnecting && identifier.isNotBlank() && password.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("server_connect_button")
                        ) {
                            if (uiState.isConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Sign In")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(modifier = Modifier.weight(1f))
                    Text(
                        text = "OR",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(modifier = Modifier.weight(1f))
                }

                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.m3StaggeredEntrance(3)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "New to PocketDrive?",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Create your account securely in the browser. After signing in there, you'll be sent straight back here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onOpenBrowserAuth,
                            enabled = !uiState.isConnecting,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_browser_auth_button")
                        ) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Create Account in Browser")
                        }
                    }
                }

                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.m3StaggeredEntrance(4)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        TextButton(
                            onClick = { showCodeEntry = !showCodeEntry },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toggle_code_signin_button")
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Have a sign-in code?", modifier = Modifier.weight(1f))
                            Icon(
                                imageVector = if (showCodeEntry) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (showCodeEntry) "Collapse" else "Expand"
                            )
                        }

                        AnimatedVisibility(
                            visible = showCodeEntry,
                            enter = fadeIn(DriveMotion.expressiveEffectsFast()) + expandVertically(DriveMotion.expressiveIntSize()),
                            exit = fadeOut(DriveMotion.expressiveEffectsFast()) + shrinkVertically(DriveMotion.intSizeSpring())
                        ) {
                            Column(
                                modifier = Modifier.padding(bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Enter the one-time code shown on PocketDrive Web, or scan its QR code.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = oneTimeCode,
                                    onValueChange = { oneTimeCode = it.uppercase() },
                                    label = { Text("One-time code") },
                                    placeholder = { Text("ABCD-1234") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signin_code_input")
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onSignInWithCode(oneTimeCode) },
                                        enabled = !uiState.isConnecting && oneTimeCode.trim().length >= 6,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("submit_signin_code_button")
                                    ) {
                                        Text("Continue")
                                    }
                                    OutlinedButton(
                                        onClick = onScanQrClick,
                                        enabled = !uiState.isConnecting,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("hub_scan_qr_button")
                                    ) {
                                        Icon(
                                            Icons.Filled.QrCodeScanner,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Scan QR")
                                    }
                                }
                            }
                        }
                    }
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
private fun LiveSyncPillBadge(
    state: GrpcSyncState,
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
    val pulseTransition = rememberInfiniteTransition(label = "live_sync_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isLive || isBusy) 1.35f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (state == GrpcSyncState.STREAMING) 850 else 1500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "live_sync_dot_scale"
    )
    val label = when (state) {
        GrpcSyncState.STREAMING -> "Syncing…"
        GrpcSyncState.CONNECTED -> "Live"
        GrpcSyncState.CONNECTING, GrpcSyncState.RECONNECTING -> "Connecting…"
        GrpcSyncState.ERROR -> "Offline"
        GrpcSyncState.IDLE -> "Ready"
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
