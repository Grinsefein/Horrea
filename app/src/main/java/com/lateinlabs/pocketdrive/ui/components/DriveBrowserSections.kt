package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.OfflineCacheSummary
import com.lateinlabs.pocketdrive.data.local.SortOption
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.ui.BatchTransferProgress
import com.lateinlabs.pocketdrive.ui.DrawerDestination
import com.lateinlabs.pocketdrive.ui.DriveTab
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.FilesSubTab
import com.lateinlabs.pocketdrive.ui.HomeSubTab
import com.lateinlabs.pocketdrive.ui.TransferKind
import com.lateinlabs.pocketdrive.ui.TransferPhase
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import java.io.File
import java.util.Locale

@Composable
internal fun TrashHeaderBanner(
    itemCount: Int = 0,
    totalBytes: Long = 0L,
    expiringSoonCount: Int = 0,
    retentionDays: Int = 30,
    isSelectionMode: Boolean = false,
    selectedCount: Int = 0,
    selectedBytes: Long = 0L,
    onRestoreAll: () -> Unit = {},
    onEmptyTrash: () -> Unit
) {
    val safeRetention = retentionDays.coerceIn(1, 365)
    val bannerColor by animateColorAsState(
        targetValue = if (isSelectionMode && selectedCount > 0) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
        },
        animationSpec = DriveMotion.effectsDefault(),
        label = "trash_banner_bg"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "trash_warn_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = DriveMotion.pulseSpec(durationMs = 900),
        label = "trash_warn_alpha"
    )
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = DriveMotion.pulseSpec(durationMs = 900),
        label = "trash_warn_scale"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("trash_header_banner"),
        shape = RoundedCornerShape(16.dp),
        color = bannerColor
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
            AnimatedContent(
                targetState = isSelectionMode && selectedCount > 0,
                transitionSpec = {
                    (fadeIn(DriveMotion.effectsDefault()) + slideInVertically(DriveMotion.spatialFast()) { -it / 3 }) togetherWith
                        (fadeOut(DriveMotion.effectsDefault()) + slideOutVertically(DriveMotion.spatialFast()) { it / 3 })
                },
                label = "trash_banner_summary_morph"
            ) { selecting ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (selecting) Icons.Filled.CheckCircle else Icons.Filled.DeleteForever,
                        contentDescription = null,
                        tint = if (selecting) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer {
                                if (!selecting && expiringSoonCount > 0) {
                                    scaleX = pulseScale
                                    scaleY = pulseScale
                                }
                            }
                    )
                    Spacer(Modifier.width(8.dp))
                    if (selecting) {
                        val selLabel = if (selectedCount == 1) "1 selected" else "$selectedCount selected"
                        val sizeText = if (selectedBytes > 0L) " · ${formatBytes(selectedBytes)}" else ""
                        Text(
                            text = "$selLabel$sizeText. Choose Restore or Delete forever below.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        val summaryPrefix = if (itemCount > 0) {
                            val itemLabel = if (itemCount == 1) "1 item" else "$itemCount items"
                            if (totalBytes > 0L) "$itemLabel · ${formatBytes(totalBytes)}. " else "$itemLabel. "
                        } else {
                            ""
                        }
                        Text(
                            text = "${summaryPrefix}Items in Trash are deleted after $safeRetention days.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = expiringSoonCount > 0 && !(isSelectionMode && selectedCount > 0),
                enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialFast()),
                exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialFast())
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 26.dp, top = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .graphicsLayer { alpha = pulseAlpha }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                    Spacer(Modifier.width(6.dp))
                    val expiringText = if (expiringSoonCount == 1) {
                        "1 item deletes within 3 days"
                    } else {
                        "$expiringSoonCount items delete within 3 days"
                    }
                    Text(
                        text = expiringText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("trash_expiring_soon_label")
                    )
                }
            }
            AnimatedVisibility(
                visible = !isSelectionMode,
                enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialFast()),
                exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialFast())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onRestoreAll,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("restore_all_trash_button")
                    ) {
                        Text("Restore all", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(4.dp))
                    TextButton(
                        onClick = onEmptyTrash,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("empty_trash_button")
                    ) {
                        Text(
                            "Empty Trash",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SpamHeaderBanner(onEmptySpam: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Report,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Files in Spam are automatically deleted after 30 days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onEmptySpam,
                modifier = Modifier.testTag("empty_spam_button")
            ) {
                Text("Empty Spam", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun OfflineCacheStatusBanner(
    summary: OfflineCacheSummary,
    isOnline: Boolean,
    showRefreshButton: Boolean,
    onRefreshClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("offline_cache_status_banner"),
        shape = RoundedCornerShape(16.dp),
        color = if (isOnline) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.78f)
        }
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isOnline) Icons.Filled.OfflinePin else Icons.Filled.CloudOff,
                contentDescription = if (isOnline) "Offline cache ready" else "Offline mode active",
                tint = if (isOnline) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                },
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                val title = if (isOnline) {
                    "${summary.totalCachedCount} cached · ${formatBytes(summary.totalCachedBytes)}"
                } else {
                    "Offline mode · ${summary.totalCachedCount} ready"
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isOnline) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                )
                val statusParts = buildList {
                    if (summary.pinnedCount > 0) add("${summary.pinnedCount} pinned")
                    if (summary.queuedCount > 0) add("${summary.queuedCount} queued")
                    if (summary.downloadingCount > 0) add("${summary.downloadingCount} downloading")
                    if (summary.staleCount > 0) add("${summary.staleCount} update pending")
                    if (summary.failedCount > 0) add("${summary.failedCount} retry pending")
                }
                val subtitle = if (statusParts.isNotEmpty()) {
                    statusParts.joinToString(" · ")
                } else if (isOnline) {
                    "Accessible anytime without a network connection"
                } else {
                    "Showing locally cached files from device storage"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOnline) {
                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showRefreshButton) {
                IconButton(
                    onClick = onRefreshClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("refresh_offline_cache_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh offline cache",
                        tint = if (isOnline) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun BatchTransferProgressBanner(
    progress: BatchTransferProgress?,
    onDismiss: () -> Unit
) {
    val isDownload = progress?.kind == TransferKind.DOWNLOAD
    val cardTag = if (isDownload) "batch_download_progress_card" else "batch_upload_progress_card"
    val dismissTag = if (isDownload) "dismiss_download_progress_btn" else "dismiss_upload_progress_btn"

    AnimatedVisibility(
        visible = progress != null,
        enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialDefault()),
        exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialDefault())
    ) {
        if (progress != null) {
            val animatedFraction by animateFloatAsState(
                targetValue = progress.fraction.coerceIn(0f, 1f),
                animationSpec = DriveMotion.spatialDefault(),
                label = "batch_transfer_fraction"
            )
            val containerColor by animateColorAsState(
                targetValue = when (progress.phase) {
                    TransferPhase.FAILED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    TransferPhase.COMPLETED -> LocalDriveColors.current.sheetGreen.copy(alpha = 0.14f)
                    TransferPhase.ACTIVE -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                },
                animationSpec = DriveMotion.effectsDefault(),
                label = "batch_transfer_bg"
            )
            val accentColor by animateColorAsState(
                targetValue = when (progress.phase) {
                    TransferPhase.FAILED -> MaterialTheme.colorScheme.error
                    TransferPhase.COMPLETED -> LocalDriveColors.current.sheetGreen
                    TransferPhase.ACTIVE -> MaterialTheme.colorScheme.primary
                },
                animationSpec = DriveMotion.effectsDefault(),
                label = "batch_transfer_accent"
            )
            val onContainerColor = when (progress.phase) {
                TransferPhase.FAILED -> MaterialTheme.colorScheme.onErrorContainer
                TransferPhase.COMPLETED -> MaterialTheme.colorScheme.onSurface
                TransferPhase.ACTIVE -> MaterialTheme.colorScheme.onPrimaryContainer
            }

            val total = progress.totalCount.coerceAtLeast(1)
            val doneIndex = (progress.completedCount + progress.failedCount + progress.skippedCount)
                .coerceAtMost(total)
            val headline = when (progress.phase) {
                TransferPhase.ACTIVE -> {
                    val verb = if (progress.kind == TransferKind.DOWNLOAD) "Downloading" else "Uploading"
                    if (total == 1) "$verb 1 file…" else "$verb ${doneIndex.coerceAtLeast(1)} of $total…"
                }
                TransferPhase.COMPLETED -> {
                    val verb = if (progress.kind == TransferKind.DOWNLOAD) "Downloaded" else "Uploaded"
                    val label = if (progress.completedCount == 1) "1 file" else "${progress.completedCount} files"
                    if (progress.failedCount > 0) "$verb $label · ${progress.failedCount} failed"
                    else "$verb $label"
                }
                TransferPhase.FAILED -> {
                    val verb = if (progress.kind == TransferKind.DOWNLOAD) "Download" else "Upload"
                    "$verb failed"
                }
            }
            val pctText = String.format(Locale.US, "%d%%", (animatedFraction * 100f).toInt().coerceIn(0, 100))
            val subtitle = when {
                progress.phase == TransferPhase.FAILED -> progress.errorMessage ?: "Tap dismiss to close"
                progress.phase == TransferPhase.COMPLETED && progress.totalBytes > 0L ->
                    "${formatBytes(progress.bytesTransferred.coerceAtLeast(progress.totalBytes))} total"
                progress.totalBytes > 0L ->
                    listOfNotNull(
                        progress.currentFileName?.takeIf { it.isNotBlank() },
                        "${formatBytes(progress.bytesTransferred)} / ${formatBytes(progress.totalBytes)}"
                    ).joinToString(" · ")
                !progress.currentFileName.isNullOrBlank() -> progress.currentFileName
                else -> "Preparing files…"
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp)
                    .testTag(cardTag),
                shape = RoundedCornerShape(18.dp),
                color = containerColor,
                tonalElevation = 1.dp
            ) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = progress.phase,
                                transitionSpec = {
                                    (fadeIn(DriveMotion.effectsDefault()) + scaleIn(DriveMotion.spatialFast())) togetherWith
                                        (fadeOut(DriveMotion.effectsDefault()) + scaleOut(DriveMotion.spatialFast()))
                                },
                                label = "transfer_phase_icon"
                            ) { phase ->
                                val icon = when {
                                    phase == TransferPhase.COMPLETED -> Icons.Filled.CheckCircle
                                    phase == TransferPhase.FAILED -> Icons.Filled.ErrorOutline
                                    progress.kind == TransferKind.DOWNLOAD -> Icons.Filled.ArrowDownward
                                    else -> Icons.Filled.UploadFile
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = headline,
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = headline,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = onContainerColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (progress.phase != TransferPhase.FAILED) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = pctText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                        fontWeight = FontWeight.SemiBold,
                                        color = accentColor
                                    )
                                }
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = onContainerColor.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag(dismissTag)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Dismiss transfer progress",
                                tint = onContainerColor.copy(alpha = 0.72f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Box(modifier = Modifier.padding(end = 10.dp)) {
                        if (progress.phase == TransferPhase.ACTIVE && progress.totalBytes <= 0L && progress.completedCount == 0) {
                            LinearProgressIndicator(
                                color = accentColor,
                                trackColor = accentColor.copy(alpha = 0.18f),
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { animatedFraction },
                                color = accentColor,
                                trackColor = accentColor.copy(alpha = 0.18f),
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FolderBreadcrumbBar(
    crumbs: List<String>,
    onCrumbClick: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        crumbs.forEachIndexed { index, name ->
            val isLast = index == crumbs.lastIndex
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isLast) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onCrumbClick(index) }
                    .testTag("crumb_$index")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    if (index == 0) {
                        Icon(
                            imageVector = Icons.Filled.Home,
                            contentDescription = null,
                            tint = if (isLast) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isLast) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!isLast) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun SortHeaderRow(
    title: String,
    sortOption: SortOption,
    onSortChange: (SortOption) -> Unit,
    showSelectButton: Boolean = false,
    onSelectModeClick: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (showSelectButton) {
            IconButton(
                onClick = onSelectModeClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("enter_select_mode_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Checklist,
                    contentDescription = "Select multiple items",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
        }

        Box {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { menuExpanded = true }
                    .testTag("sort_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sortOption.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    val arrowRotation by animateFloatAsState(
                        targetValue = if (menuExpanded) 180f else 0f,
                        animationSpec = DriveMotion.bouncySpring(),
                        label = "sort_arrow_rotation"
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDownward,
                        contentDescription = "Sort options",
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer { rotationZ = arrowRotation },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                SortOption.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            menuExpanded = false
                            onSortChange(option)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SuggestedCarouselSection(
    suggested: List<FileItemEntity>,
    selectedIds: Set<String> = emptySet(),
    isSelectionMode: Boolean = false,
    onItemClick: (FileItemEntity) -> Unit,
    onItemLongClick: (FileItemEntity) -> Unit = {},
    onItemMoreClick: (FileItemEntity) -> Unit
) {
    Column(modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)) {
        Text(
            text = "Suggested",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(suggested, key = { "sug_${it.id}" }) { item ->
                val isSelected = item.id in selectedIds
                val visual = rememberFileVisualStyle(item)
                val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
                    it.exists() && item.mimeType.startsWith("image/")
                }

                Card(
                    modifier = Modifier
                        .width(184.dp)
                        .then(
                            if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(22.dp))
                            else Modifier
                        )
                        .combinedClickable(
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) }
                        )
                        .testTag("suggested_card_${item.id}"),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(106.dp)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (cachedImg != null) MaterialTheme.colorScheme.surfaceContainerLowest
                                    else visual.containerTint.copy(alpha = 0.55f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (cachedImg != null) {
                                AsyncImage(
                                    model = rememberThumbnailRequest(cachedImg, sizePx = 1024),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                FilePreviewPlaceholderGraphic(item = item)
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .size(22.dp)
                                )
                            } else if (isSelectionMode) {
                                Icon(
                                    imageVector = Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = "Not selected",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .size(22.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = if (isSelectionMode) 12.dp else 2.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DriveFileTypeBadge(item = item, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "You modified · ${formatRelativeDate(item.updatedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!isSelectionMode) {
                                IconButton(onClick = { onItemMoreClick(item) }) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreVert,
                                        contentDescription = "More actions",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
