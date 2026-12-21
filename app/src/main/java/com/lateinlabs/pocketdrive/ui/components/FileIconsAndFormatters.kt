package com.lateinlabs.pocketdrive.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.ui.theme.GoogleBrandBlue
import com.lateinlabs.pocketdrive.ui.theme.GoogleBrandGreen
import com.lateinlabs.pocketdrive.ui.theme.GoogleBrandRed
import com.lateinlabs.pocketdrive.ui.theme.GoogleBrandYellow
import com.lateinlabs.pocketdrive.ui.theme.LocalDriveColors
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

data class FileVisualStyle(
    val icon: ImageVector,
    val tint: Color,
    val containerTint: Color,
    val shortBadge: String? = null
)

@Composable
fun rememberFileVisualStyle(item: FileItemEntity): FileVisualStyle {
    val colors = LocalDriveColors.current
    if (item.isFolder) {
        return FileVisualStyle(Icons.Filled.Folder, colors.folderGray, colors.folderContainer)
    }
    val mime = item.mimeType.lowercase()
    val name = item.name.lowercase()
    return when {
        mime == "application/pdf" || name.endsWith(".pdf") ->
            FileVisualStyle(Icons.Filled.PictureAsPdf, colors.pdfRed, colors.pdfRedContainer, "PDF")
        mime.startsWith("image/") ->
            FileVisualStyle(Icons.Filled.Image, colors.mediaPurple, colors.mediaPurpleContainer)
        mime.startsWith("video/") ->
            FileVisualStyle(Icons.Filled.VideoFile, colors.mediaPurple, colors.mediaPurpleContainer)
        mime.startsWith("audio/") ->
            FileVisualStyle(Icons.Filled.AudioFile, colors.sheetGreen, colors.sheetGreenContainer)
        mime.contains("spreadsheet") || name.endsWith(".csv") || name.endsWith(".xlsx") ->
            FileVisualStyle(Icons.Filled.TableChart, colors.sheetGreen, colors.sheetGreenContainer, "XLS")
        mime.contains("zip") || mime.contains("tar") || name.endsWith(".zip") ->
            FileVisualStyle(Icons.Filled.FolderZip, colors.starAmber, colors.starAmberContainer, "ZIP")
        name.endsWith(".kt") || name.endsWith(".js") || name.endsWith(".json") ||
            name.endsWith(".xml") || name.endsWith(".yml") || name.endsWith(".yaml") ->
            FileVisualStyle(Icons.Filled.Code, colors.docBlue, colors.docBlueContainer)
        mime.startsWith("text/") || name.endsWith(".md") || name.endsWith(".txt") ->
            FileVisualStyle(Icons.Filled.Description, colors.docBlue, colors.docBlueContainer, "DOC")
        else ->
            FileVisualStyle(Icons.AutoMirrored.Filled.InsertDriveFile, colors.docBlue, colors.docBlueContainer)
    }
}

@Composable
fun DriveFileTypeBadge(
    item: FileItemEntity,
    size: Dp = 24.dp
) {
    val style = rememberFileVisualStyle(item)
    if (style.shortBadge != null && !item.isFolder) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape((size.value * 0.26f).dp.coerceAtLeast(5.dp)))
                .background(style.tint),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = style.shortBadge,
                color = Color.White,
                fontSize = (size.value * 0.34f).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
        }
    } else {
        Icon(
            imageVector = style.icon,
            contentDescription = null,
            tint = style.tint,
            modifier = Modifier.size(size)
        )
    }
}

/**
 * Google Drive style user avatar encircled with the 4-color brand arc ring.
 */
@Composable
fun DriveGoogleRingAvatar(
    initial: String,
    isSelfHosted: Boolean,
    hasPendingSync: Boolean,
    size: Dp = 36.dp,
    onClick: (() -> Unit)? = null,
    testTag: String? = null
) {
    val driveColors = LocalDriveColors.current
    val ringColors = if (hasPendingSync) {
        listOf(driveColors.starAmber, GoogleBrandYellow, driveColors.starAmber, GoogleBrandYellow)
    } else {
        listOf(GoogleBrandRed, GoogleBrandBlue, GoogleBrandGreen, GoogleBrandYellow)
    }

    val containerModifier = Modifier
        .let { if (onClick != null) it.minimumInteractiveComponentSize() else it }
        .size(size)
        .clip(CircleShape)
        .let { if (testTag != null) it.testTag(testTag) else it }
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Box(
        modifier = containerModifier
            .drawBehind {
                val stroke = 2.2.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
                val sweeps = listOf(84f, 84f, 84f, 84f)
                val starts = listOf(-42f, 48f, 138f, 228f)
                for (i in 0..3) {
                    drawArc(
                        color = ringColors[i],
                        startAngle = starts[i],
                        sweepAngle = sweeps[i],
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
            }
            .padding(4.dp)
            .clip(CircleShape)
            .background(
                if (isSelfHosted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.secondaryContainer
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial.ifBlank { "P" }.take(1).uppercase(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (isSelfHosted) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

/**
 * Custom Canvas Drive-inspired folded prism mark for the drawer and account switcher headers.
 */
@Composable
fun DrivePrismMark(modifier: Modifier = Modifier.size(28.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Top-left green ribbon
        drawPath(
            path = Path().apply {
                moveTo(w * 0.34f, h * 0.12f)
                lineTo(w * 0.66f, h * 0.12f)
                lineTo(w * 0.34f, h * 0.72f)
                lineTo(w * 0.12f, h * 0.56f)
                close()
            },
            color = GoogleBrandGreen
        )
        // Right yellow/amber ribbon
        drawPath(
            path = Path().apply {
                moveTo(w * 0.36f, h * 0.12f)
                lineTo(w * 0.66f, h * 0.12f)
                lineTo(w * 0.88f, h * 0.56f)
                lineTo(w * 0.64f, h * 0.72f)
                close()
            },
            color = GoogleBrandYellow
        )
        // Bottom blue base ribbon
        drawPath(
            path = Path().apply {
                moveTo(w * 0.14f, h * 0.60f)
                lineTo(w * 0.86f, h * 0.60f)
                lineTo(w * 0.76f, h * 0.86f)
                lineTo(w * 0.24f, h * 0.86f)
                close()
            },
            color = GoogleBrandBlue
        )
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
    return String.format(Locale.US, "%.1f %s", bytes / 1024.0.pow(digitGroups.toDouble()), units[digitGroups])
}

fun formatRelativeDate(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val diff = System.currentTimeMillis() - epochMs
    return when {
        diff < 60_000L -> "Just now"
        diff < 3_600_000L -> "${diff / 60_000L}m ago"
        diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMs))
    }
}

fun formatFullTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Unknown"
    return SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()).format(Date(epochMs))
}

fun isEditableTextItem(item: FileItemEntity): Boolean {
    val mime = item.mimeType.lowercase()
    val name = item.name.lowercase()
    return mime.startsWith("text/") ||
        mime == "application/json" ||
        mime == "application/javascript" ||
        name.endsWith(".md") ||
        name.endsWith(".txt") ||
        name.endsWith(".json") ||
        name.endsWith(".kt") ||
        name.endsWith(".js") ||
        name.endsWith(".yml") ||
        name.endsWith(".yaml") ||
        name.endsWith(".xml") ||
        name.endsWith(".csv")
}

fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
    if (content.isBlank()) return null
    return runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
            }
        }
        bmp
    }.getOrNull()
}
