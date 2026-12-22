package com.lateinlabs.pocketdrive.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UploadFile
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lateinlabs.pocketdrive.R
import com.lateinlabs.pocketdrive.data.local.CachedFileEntity
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.OfflineCacheStatus
import com.lateinlabs.pocketdrive.data.local.SortOption
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.data.local.SyncStatus
import com.lateinlabs.pocketdrive.data.local.ViewLayout
import com.lateinlabs.pocketdrive.ui.DrawerDestination
import com.lateinlabs.pocketdrive.ui.DriveTab
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.FilesSubTab
import com.lateinlabs.pocketdrive.ui.HomeSubTab
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import java.io.File

/**
 * Bounded-size Coil request for list/grid thumbnails. Without an explicit [sizePx],
 * Coil decodes the full-resolution cached image for every row.
 */
@Composable
internal fun rememberThumbnailRequest(model: Any?, sizePx: Int): ImageRequest {
    val context = LocalContext.current
    return remember(model, sizePx) {
        ImageRequest.Builder(context)
            .data(model)
            .size(sizePx)
            .crossfade(true)
            .build()
    }
}

@Composable
internal fun FilePreviewPlaceholderGraphic(item: FileItemEntity) {
    val visual = rememberFileVisualStyle(item)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        DriveFileTypeBadge(item = item, size = 34.dp)
        if (!item.isFolder) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(visual.tint.copy(alpha = 0.28f))
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.48f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(visual.tint.copy(alpha = 0.18f))
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DriveActivityFeedCard(
    item: FileItemEntity,
    isSelected: Boolean,
    isSelectionMode: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val driveColors = LocalDriveColors.current
    val visual = rememberFileVisualStyle(item)
    val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
        it.exists() && item.mimeType.startsWith("image/")
    }
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = DriveMotion.effectsDefault(),
        label = "activity_card_color"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(22.dp))
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("activity_card_${item.id}"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(visual.containerTint),
                    contentAlignment = Alignment.Center
                ) {
                    DriveFileTypeBadge(item = item, size = 20.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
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
                if (isSelectionMode) {
                    Icon(
                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = if (isSelected) "Selected" else "Not selected",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp)
                    )
                } else {
                    IconButton(onClick = onMoreClick) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More actions for ${item.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (cachedImg != null) {
                AsyncImage(
                    model = rememberThumbnailRequest(cachedImg, sizePx = 1024),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Text(
                    text = "You modified · ${formatRelativeDate(item.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (item.isStarred) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Starred",
                        tint = driveColors.starAmber,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (item.isOfflinePinned) {
                    Icon(
                        imageVector = Icons.Filled.OfflinePin,
                        contentDescription = "Available offline",
                        tint = driveColors.sheetGreen,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (item.shareToken != null) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Shared link active",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DriveListItemRow(
    item: FileItemEntity,
    isSelected: Boolean,
    isSelectionMode: Boolean = false,
    isTrashView: Boolean,
    isSpamView: Boolean = false,
    isReadOnly: Boolean,
    showActivitySubtitle: Boolean,
    retentionDays: Int = 30,
    cacheEntry: CachedFileEntity? = null,
    transferProgress: Float? = null,
    transferLabel: String? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    modifier: Modifier = Modifier
) {
    val driveColors = LocalDriveColors.current
    val visual = rememberFileVisualStyle(item)
    val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
        it.exists() && item.mimeType.startsWith("image/")
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.965f
            isSelected -> 0.985f
            else -> 1f
        },
        animationSpec = DriveMotion.expressiveSpatialFast(),
        label = "row_press_selection_scale"
    )
    val rowCorner by animateDpAsState(
        targetValue = when {
            isPressed -> 22.dp
            isSelected -> 20.dp
            else -> 16.dp
        },
        animationSpec = DriveMotion.dpSpringFast(),
        label = "row_corner_morph"
    )
    val rowBg by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
        else MaterialTheme.colorScheme.background,
        animationSpec = DriveMotion.expressiveEffectsFast(),
        label = "row_selection_bg"
    )

    val animatedTransfer by animateFloatAsState(
        targetValue = (transferProgress ?: 0f).coerceIn(0f, 1f),
        animationSpec = DriveMotion.spatialDefault(),
        label = "row_transfer_progress"
    )
    val isPendingUpload = !item.isFolder && item.syncStatus == SyncStatus.PENDING_UPLOAD.name
    val rowShape = RoundedCornerShape(rowCorner)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(rowShape)
            .then(
                if (isSelected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), rowShape)
                else Modifier
            )
            .background(rowBg)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("file_row_${item.id}")
    ) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (cachedImg != null) MaterialTheme.colorScheme.surfaceContainerLowest else visual.containerTint),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = isSelected,
                transitionSpec = {
                    (scaleIn(initialScale = 0.65f, animationSpec = DriveMotion.bouncySpring()) +
                        fadeIn(DriveMotion.effectsDefault())) togetherWith
                        (scaleOut(targetScale = 0.72f, animationSpec = DriveMotion.spatialFast()) +
                            fadeOut(DriveMotion.effectsDefault()))
                },
                label = "row_leading_check_morph"
            ) { selected ->
                if (selected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                } else if (cachedImg != null) {
                    AsyncImage(
                        model = rememberThumbnailRequest(cachedImg, sizePx = 256),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    DriveFileTypeBadge(item = item, size = 24.dp)
                }
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isStarred) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = "Starred",
                        tint = driveColors.starAmber,
                        modifier = Modifier.size(14.dp)
                    )
                }
                if (item.shareToken != null) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = "Shared link active",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val cacheStatus = cacheEntry?.status
                if (!item.isFolder && (item.isOfflinePinned || cacheStatus != null)) {
                    when (cacheStatus) {
                        OfflineCacheStatus.QUEUED.name,
                        OfflineCacheStatus.DOWNLOADING.name -> {
                            Icon(
                                imageVector = Icons.Filled.Sync,
                                contentDescription = if (cacheStatus == OfflineCacheStatus.DOWNLOADING.name) {
                                    "Downloading offline"
                                } else {
                                    "Queued for offline"
                                },
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        OfflineCacheStatus.STALE.name -> {
                            Icon(
                                imageVector = Icons.Filled.OfflinePin,
                                contentDescription = "Cached offline, update pending",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        OfflineCacheStatus.FAILED.name -> {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "Offline cache retry pending",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        else -> if (item.isOfflinePinned || cacheStatus == OfflineCacheStatus.CACHED.name) {
                            Icon(
                                imageVector = Icons.Filled.OfflinePin,
                                contentDescription = "Available offline",
                                tint = driveColors.sheetGreen,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                    }
                }
                if (item.syncStatus == SyncStatus.CONFLICT.name) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = "Sync conflict",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                } else if (item.syncStatus != SyncStatus.SYNCED.name) {
                    Icon(
                        imageVector = Icons.Filled.Sync,
                        contentDescription = "Pending sync",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                val cacheSuffix = when (cacheStatus) {
                    OfflineCacheStatus.QUEUED.name -> " · Queued offline"
                    OfflineCacheStatus.DOWNLOADING.name -> " · Caching…"
                    OfflineCacheStatus.STALE.name -> " · Update pending"
                    OfflineCacheStatus.FAILED.name -> " · Offline retry"
                    else -> ""
                }
                val transferSuffix = when {
                    transferLabel != null && transferProgress != null ->
                        " · $transferLabel ${(transferProgress * 100f).toInt().coerceIn(0, 100)}%"
                    transferLabel != null -> " · $transferLabel"
                    else -> ""
                }
                val safeRetention = retentionDays.coerceIn(1, 365).toLong()
                val trashDaysLeft = if (isTrashView) {
                    val trashedMs = item.trashedAt ?: item.updatedAt
                    val elapsedDays = ((System.currentTimeMillis() - trashedMs).coerceAtLeast(0L)) / 86_400_000L
                    (safeRetention - elapsedDays).coerceAtLeast(0L).toInt()
                } else {
                    null
                }
                val isExpiringSoon = trashDaysLeft != null && trashDaysLeft <= 3
                val warnPulseAlpha = if (isExpiringSoon) {
                    val pulse = rememberInfiniteTransition(label = "row_expiry_pulse")
                    val a by pulse.animateFloat(
                        initialValue = 0.65f,
                        targetValue = 1f,
                        animationSpec = DriveMotion.pulseSpec(durationMs = 880),
                        label = "row_expiry_alpha"
                    )
                    a
                } else {
                    1f
                }
                val trashCountdown = when (trashDaysLeft) {
                    null -> ""
                    0 -> " · Deletes today"
                    1 -> " · 1 day left"
                    else -> " · $trashDaysLeft days left"
                }
                val metaText = when {
                    isTrashView && item.isFolder -> "Folder$trashCountdown"
                    isTrashView -> "${formatBytes(item.sizeBytes)}$trashCountdown"
                    showActivitySubtitle -> "You modified · ${formatRelativeDate(item.updatedAt)}"
                    item.isFolder -> "Folder · ${formatRelativeDate(item.updatedAt)}"
                    else -> "${formatBytes(item.sizeBytes)} · ${formatRelativeDate(item.updatedAt)}$cacheSuffix$transferSuffix"
                }
                val metaColor = when {
                    isExpiringSoon -> MaterialTheme.colorScheme.error
                    transferLabel != null -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isExpiringSoon) FontWeight.Medium else FontWeight.Normal,
                    color = metaColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .graphicsLayer { alpha = warnPulseAlpha }
                        .then(if (isTrashView) Modifier.testTag("trash_countdown_${item.id}") else Modifier)
                )
            }
        }

        AnimatedContent(
            targetState = Triple(isSelectionMode, isTrashView || isSpamView, isReadOnly),
            transitionSpec = {
                (fadeIn(DriveMotion.effectsDefault()) + scaleIn(initialScale = 0.8f, animationSpec = DriveMotion.bouncySpring())) togetherWith
                    (fadeOut(DriveMotion.effectsDefault()) + scaleOut(targetScale = 0.8f, animationSpec = DriveMotion.spatialFast()))
            },
            label = "row_trailing_actions_morph"
        ) { (selecting, inBin, readOnly) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    val checkScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.16f else 1f,
                        animationSpec = DriveMotion.bouncySpring(),
                        label = "trailing_check_bounce"
                    )
                    Icon(
                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = if (isSelected) "Selected" else "Not selected",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = checkScale
                                scaleY = checkScale
                            }
                    )
                } else if (inBin && !readOnly) {
                    IconButton(onClick = onRestore, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(
                            Icons.Filled.RestoreFromTrash,
                            contentDescription = if (isSpamView) "Not spam" else "Restore"
                        )
                    }
                    IconButton(onClick = onDeleteForever, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(
                            Icons.Filled.DeleteForever,
                            contentDescription = "Delete forever",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                } else if (!inBin) {
                    IconButton(
                        onClick = onMoreClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("more_button_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More actions for ${item.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
        AnimatedVisibility(
            visible = transferProgress != null || isPendingUpload,
            enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialFast()),
            exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialFast())
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 70.dp, end = 16.dp, bottom = 6.dp)
            ) {
                if (transferProgress != null) {
                    LinearProgressIndicator(
                        progress = { animatedTransfer },
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .testTag("row_progress_${item.id}")
                    )
                } else {
                    LinearProgressIndicator(
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .testTag("row_progress_${item.id}")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DriveGridCard(
    item: FileItemEntity,
    isSelected: Boolean,
    isSelectionMode: Boolean = false,
    isTrashView: Boolean = false,
    retentionDays: Int = 30,
    transferProgress: Float? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val driveColors = LocalDriveColors.current
    val visual = rememberFileVisualStyle(item)
    val cachedImg = item.localCachePath?.let { File(it) }?.takeIf {
        it.exists() && item.mimeType.startsWith("image/")
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val cardScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.94f
            isSelected -> 0.96f
            else -> 1f
        },
        animationSpec = DriveMotion.expressiveSpatialFast(),
        label = "grid_card_scale"
    )
    val cardCorner by animateDpAsState(
        targetValue = when {
            isPressed -> 28.dp
            isSelected -> 26.dp
            else -> 22.dp
        },
        animationSpec = DriveMotion.dpSpringFast(),
        label = "grid_card_corner_morph"
    )
    val cardShape = RoundedCornerShape(cardCorner)
    val cardContainer by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = DriveMotion.expressiveEffectsFast(),
        label = "grid_card_bg"
    )
    val gridDaysLeft = if (isTrashView) {
        val elapsedDays = ((System.currentTimeMillis() - (item.trashedAt ?: item.updatedAt)).coerceAtLeast(0L)) / 86_400_000L
        (retentionDays.coerceIn(1, 365).toLong() - elapsedDays).coerceAtLeast(0L).toInt()
    } else null

    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            }
            .then(
                if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, cardShape)
                else Modifier
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("file_grid_${item.id}"),
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = cardContainer)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.32f)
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
                        model = rememberThumbnailRequest(cachedImg, sizePx = 512),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    FilePreviewPlaceholderGraphic(item = item)
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = isSelectionMode || isSelected,
                    enter = scaleIn(initialScale = 0.5f, animationSpec = DriveMotion.bouncySpring()) + fadeIn(DriveMotion.effectsDefault()),
                    exit = scaleOut(targetScale = 0.5f, animationSpec = DriveMotion.spatialFast()) + fadeOut(DriveMotion.effectsDefault()),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = if (isSelected) "Selected" else "Not selected",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (!isSelectionMode && !isSelected && item.isStarred) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = "Starred",
                            tint = driveColors.starAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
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
                    val subtitleText = when {
                        gridDaysLeft != null -> when (gridDaysLeft) {
                            0 -> "Deletes today"
                            1 -> "1 day left"
                            else -> "$gridDaysLeft days left"
                        }
                        item.isFolder -> "Folder"
                        else -> formatBytes(item.sizeBytes)
                    }
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (gridDaysLeft != null && gridDaysLeft <= 3) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (!isSelectionMode) {
                    IconButton(onClick = onMoreClick) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "More actions",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = transferProgress != null || (!item.isFolder && item.syncStatus == SyncStatus.PENDING_UPLOAD.name),
                enter = fadeIn(DriveMotion.effectsDefault()) + expandVertically(DriveMotion.spatialFast()),
                exit = fadeOut(DriveMotion.effectsDefault()) + shrinkVertically(DriveMotion.spatialFast())
            ) {
                val animatedGridTransfer by animateFloatAsState(
                    targetValue = (transferProgress ?: 0f).coerceIn(0f, 1f),
                    animationSpec = DriveMotion.spatialDefault(),
                    label = "grid_transfer_progress"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                ) {
                    if (transferProgress != null) {
                        LinearProgressIndicator(
                            progress = { animatedGridTransfer },
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DriveEmptyState(
    uiState: DriveUiState,
    onUploadMediaClick: () -> Unit,
    onUploadFileClick: () -> Unit,
    onNewFolderClick: () -> Unit,
    onNewNoteClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_drive_1797331968162),
            contentDescription = "Empty Drive illustration",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(175.dp)
                .clip(RoundedCornerShape(24.dp))
        )

        Spacer(Modifier.height(18.dp))

        val (headline, subcopy) = when {
            uiState.searchQuery.isNotBlank() ->
                "No matching files" to "Try a different keyword or clear your file-type filter."
            uiState.drawerDestination == DrawerDestination.SPAM ->
                "No spam files" to "Files you mark as spam are isolated here so they stay out of your Drive."
            uiState.drawerDestination == DrawerDestination.TRASH ->
                "Trash is empty" to "Items you delete will show up here until removed permanently."
            uiState.drawerDestination == DrawerDestination.OFFLINE || uiState.filesSubTab == FilesSubTab.OFFLINE ->
                "No offline files yet" to "Pin any file from its menu to access it without a connection."
            uiState.selectedTab == DriveTab.STARRED ->
                "No starred files" to "Star important documents and folders to find them fast."
            uiState.selectedTab == DriveTab.SHARED ->
                "No active share links" to "Create a public link on any file or folder to share it with guests."
            else ->
                "Your Drive is empty" to "Upload photos or files, create folders, or write a quick note."
        }

        Text(
            text = headline,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subcopy,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (!uiState.config.readOnlyMode &&
            uiState.drawerDestination == null &&
            (uiState.selectedTab == DriveTab.HOME || uiState.selectedTab == DriveTab.FILES) &&
            uiState.searchQuery.isBlank()
        ) {
            Spacer(Modifier.height(20.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilledTonalButton(
                    onClick = onUploadMediaClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_upload_media_btn")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Photos")
                }
                FilledTonalButton(
                    onClick = onUploadFileClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_upload_file_btn")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Files")
                }
                OutlinedButton(
                    onClick = onNewFolderClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_new_folder_btn")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Folder")
                }
                OutlinedButton(
                    onClick = onNewNoteClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("empty_new_note_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Note")
                }
            }
        }
    }
}
