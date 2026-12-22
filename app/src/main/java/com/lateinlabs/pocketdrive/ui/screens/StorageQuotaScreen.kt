package com.lateinlabs.pocketdrive.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.data.local.StorageMode
import com.lateinlabs.pocketdrive.ui.DriveUiState
import com.lateinlabs.pocketdrive.ui.components.DriveFileTypeBadge
import com.lateinlabs.pocketdrive.ui.components.formatBytes
import com.lateinlabs.pocketdrive.ui.theme.DriveMotion
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import com.lateinlabs.pocketdrive.ui.theme.m3StaggeredEntrance
import java.util.Locale

enum class StorageCategoryKind(val label: String) {
    IMAGES("Images"),
    VIDEOS("Videos"),
    PDFS("PDF Documents"),
    AUDIO("Audio"),
    OTHER("Docs & Other")
}

data class StorageCategorySlice(
    val kind: StorageCategoryKind,
    val bytes: Long,
    val fileCount: Int,
    val fractionOfUsed: Float
)

data class StorageBreakdownSummary(
    val totalIndexedBytes: Long,
    val slices: List<StorageCategorySlice>,
    val largestFiles: List<FileItemEntity>
)

fun classifyFileStorageCategory(item: FileItemEntity): StorageCategoryKind {
    val mime = item.mimeType.lowercase(Locale.US)
    val name = item.name.lowercase(Locale.US)
    return when {
        mime.startsWith("image/") -> StorageCategoryKind.IMAGES
        mime.startsWith("video/") -> StorageCategoryKind.VIDEOS
        mime == "application/pdf" || name.endsWith(".pdf") -> StorageCategoryKind.PDFS
        mime.startsWith("audio/") -> StorageCategoryKind.AUDIO
        else -> StorageCategoryKind.OTHER
    }
}

fun computeStorageBreakdown(allFiles: List<FileItemEntity>): StorageBreakdownSummary {
    val nonFolder = allFiles.filter { !it.isFolder && !it.isTrashed }
    val grouped = nonFolder.groupBy(::classifyFileStorageCategory)
    val totalBytes = nonFolder.sumOf { it.sizeBytes.coerceAtLeast(0L) }

    val slices = StorageCategoryKind.entries.map { kind ->
        val items = grouped[kind].orEmpty()
        val bytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val fraction = if (totalBytes > 0L) (bytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
        StorageCategorySlice(
            kind = kind,
            bytes = bytes,
            fileCount = items.size,
            fractionOfUsed = fraction
        )
    }

    val largest = nonFolder
        .filter { it.sizeBytes > 0L }
        .sortedByDescending { it.sizeBytes }
        .take(5)

    return StorageBreakdownSummary(
        totalIndexedBytes = totalBytes,
        slices = slices,
        largestFiles = largest
    )
}

@Composable
fun StorageQuotaScreen(
    uiState: DriveUiState,
    allFiles: List<FileItemEntity>,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val driveColors = LocalDriveColors.current
    val isSelfHosted = uiState.config.activeMode == StorageMode.SELF_HOSTED
    val breakdown = remember(allFiles) { computeStorageBreakdown(allFiles) }
    val used = if (isSelfHosted && uiState.config.quotaUsedBytes > 0L) {
        uiState.config.quotaUsedBytes
    } else {
        breakdown.totalIndexedBytes.coerceAtLeast(uiState.localUsedBytes)
    }
    val total = uiState.config.quotaTotalBytes.coerceAtLeast(1L)
    val quotaRatio = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    var selectedCategory by remember { mutableStateOf<StorageCategoryKind?>(null) }

    fun colorFor(kind: StorageCategoryKind): Color = when (kind) {
        StorageCategoryKind.IMAGES -> driveColors.mediaPurple
        StorageCategoryKind.VIDEOS -> driveColors.starAmber
        StorageCategoryKind.PDFS -> driveColors.pdfRed
        StorageCategoryKind.AUDIO -> driveColors.sheetGreen
        StorageCategoryKind.OTHER -> driveColors.docBlue
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier
                .m3StaggeredEntrance(0)
                .testTag("storage_summary_card")
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = formatBytes(used),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isSelfHosted) {
                                "used of ${formatBytes(total)} on your server"
                            } else {
                                "used in on-device Local Vault"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f%%", quotaRatio * 100f),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { quotaRatio },
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                )
            }
        }

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.m3StaggeredEntrance(1)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Storage by file type",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (selectedCategory != null) "Tap row to reset" else "Tap a type to inspect",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                StorageBreakdownDonutChart(
                    slices = breakdown.slices,
                    totalIndexedBytes = breakdown.totalIndexedBytes,
                    selectedCategory = selectedCategory,
                    colorFor = ::colorFor
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                breakdown.slices.forEachIndexed { idx, slice ->
                    val isSelected = selectedCategory == slice.kind
                    val sliceColor = colorFor(slice.kind)
                    CategoryStorageRow(
                        slice = slice,
                        color = sliceColor,
                        isSelected = isSelected,
                        onClick = {
                            selectedCategory = if (isSelected) null else slice.kind
                        }
                    )
                    if (idx < breakdown.slices.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    }
                }
            }
        }

        if (breakdown.largestFiles.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.m3StaggeredEntrance(2)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Largest files",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    breakdown.largestFiles.forEachIndexed { idx, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DriveFileTypeBadge(item = item, size = 24.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatBytes(item.sizeBytes),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (idx < breakdown.largestFiles.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun StorageBreakdownDonutChart(
    slices: List<StorageCategorySlice>,
    totalIndexedBytes: Long,
    selectedCategory: StorageCategoryKind?,
    colorFor: (StorageCategoryKind) -> Color
) {
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        revealed = true
    }
    val sweepProgress by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = DriveMotion.spatialSlow(),
        label = "storage_donut_reveal"
    )

    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val nonZeroSlices = remember(slices) { slices.filter { it.bytes > 0L } }
    val selectedSlice = remember(slices, selectedCategory) {
        slices.firstOrNull { it.kind == selectedCategory }
    }

    val centerTitle = when {
        totalIndexedBytes <= 0L -> "Empty"
        selectedSlice != null -> formatBytes(selectedSlice.bytes)
        else -> formatBytes(totalIndexedBytes)
    }
    val centerSubtitle = when {
        totalIndexedBytes <= 0L -> "No files yet"
        selectedSlice != null -> "${selectedSlice.kind.label} · ${String.format(Locale.US, "%.0f%%", selectedSlice.fractionOfUsed * 100f)}"
        else -> "${slices.sumOf { it.fileCount }} active files"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(204.dp)
                .semantics {
                    contentDescription = "Storage breakdown chart: $centerTitle, $centerSubtitle"
                }
                .testTag("storage_breakdown_chart"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseStrokePx = 22.dp.toPx()
                val highlightStrokePx = 28.dp.toPx()
                val inset = highlightStrokePx / 2f + 4.dp.toPx()
                val arcSize = Size(
                    width = (size.width - inset * 2f).coerceAtLeast(1f),
                    height = (size.height - inset * 2f).coerceAtLeast(1f)
                )
                val topLeft = Offset(inset, inset)

                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = baseStrokePx, cap = StrokeCap.Butt)
                )

                if (totalIndexedBytes > 0L && nonZeroSlices.isNotEmpty()) {
                    val gapDegrees = if (nonZeroSlices.size > 1) 3.5f else 0f
                    var currentStart = -90f
                    nonZeroSlices.forEach { slice ->
                        val rawSweep = (slice.fractionOfUsed * 360f) * sweepProgress
                        val drawnSweep = (rawSweep - gapDegrees).coerceAtLeast(
                            if (rawSweep > 1f) 1.5f else 0f
                        )
                        val isHighlighted = selectedCategory == null || selectedCategory == slice.kind
                        val sliceColor = colorFor(slice.kind).copy(alpha = if (isHighlighted) 1f else 0.28f)
                        val strokeWidth = if (selectedCategory == slice.kind) highlightStrokePx else baseStrokePx

                        if (drawnSweep > 0f) {
                            drawArc(
                                color = sliceColor,
                                startAngle = currentStart + gapDegrees / 2f,
                                sweepAngle = drawnSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                            )
                        }
                        currentStart += rawSweep
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                Text(
                    text = centerTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = centerSubtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CategoryStorageRow(
    slice: StorageCategorySlice,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val pctLabel = String.format(Locale.US, "%.1f%%", slice.fractionOfUsed * 100f)
    val countLabel = if (slice.fileCount == 1) "1 file" else "${slice.fileCount} files"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (isSelected) {
                    Modifier
                        .background(color.copy(alpha = 0.12f))
                        .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("storage_category_${slice.kind.name.lowercase(Locale.US)}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = slice.kind.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    )
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatBytes(slice.bytes),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = pctLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        LinearProgressIndicator(
            progress = { slice.fractionOfUsed },
            color = color,
            trackColor = color.copy(alpha = 0.14f),
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}
