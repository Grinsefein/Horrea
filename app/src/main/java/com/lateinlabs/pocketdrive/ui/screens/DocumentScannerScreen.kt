package com.lateinlabs.pocketdrive.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lateinlabs.pocketdrive.scanner.DocumentScanPdfBuilder
import com.lateinlabs.pocketdrive.scanner.ScanFilter
import com.lateinlabs.pocketdrive.scanner.ScannedPageDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Pure-FOSS CameraX document scanner with multi-page capture, reorder, delete,
 * 90-degree rotate, border crop, ColorMatrix filters, and native PdfDocument export.
 */
@Composable
fun DocumentScannerScreen(
    onClose: () -> Unit,
    onSavePdf: (pdfFile: File, suggestedName: String) -> Unit
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }
    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val scanDir = remember {
        File(context.cacheDir, "document_scans").apply { mkdirs() }
    }
    val pages = remember { mutableStateListOf<ScannedPageDraft>() }
    var selectedPageIndex by remember { mutableIntStateOf(-1) }
    var flashEnabled by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var isBuildingPdf by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var fileName by remember {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        mutableStateOf("Scan_$stamp.pdf")
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    LaunchedEffect(flashEnabled) {
        imageCapture.flashMode = if (flashEnabled) {
            ImageCapture.FLASH_MODE_ON
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pages.forEach { runCatching { it.imageFile.delete() } }
        }
    }

    val activePage = pages.getOrNull(selectedPageIndex)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("scanner_screen")
    ) {
        // Top controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("scanner_close_btn")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close scanner", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (activePage != null) {
                        "Edit page ${selectedPageIndex + 1} of ${pages.size}"
                    } else {
                        "Scan document"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (pages.isEmpty()) "Pure on-device multi-page PDF" else "${pages.size} page(s) captured",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
            if (activePage == null) {
                IconButton(onClick = { flashEnabled = !flashEnabled }) {
                    Icon(
                        imageVector = if (flashEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = "Toggle flash",
                        tint = if (flashEnabled) Color(0xFFFFD54F) else Color.White
                    )
                }
            } else {
                IconButton(onClick = { selectedPageIndex = -1 }) {
                    Icon(Icons.Filled.CameraAlt, contentDescription = "Back to camera", tint = Color.White)
                }
            }
        }

        // Main viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when {
                !hasCameraPermission -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Camera permission is required to scan documents.",
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("Grant camera access")
                        }
                    }
                }

                activePage != null -> {
                    val previewBitmap = remember(
                        activePage.imageFile,
                        activePage.rotationDegrees,
                        activePage.filter,
                        activePage.cropInsetFraction
                    ) {
                        val raw = BitmapFactory.decodeFile(
                            activePage.imageFile.absolutePath,
                            BitmapFactory.Options().apply { inSampleSize = 2 }
                        )
                        raw?.let {
                            DocumentScanPdfBuilder.renderFilteredBitmap(
                                source = it,
                                rotationDegrees = activePage.rotationDegrees,
                                filter = activePage.filter,
                                cropInsetFraction = activePage.cropInsetFraction
                            )
                        }
                    }
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "Scanned page ${selectedPageIndex + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp)
                        )
                    }
                }

                else -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                runCatching {
                                    val provider = future.get()
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        imageCapture
                                    )
                                }.onFailure {
                                    errorMessage = it.message ?: "Unable to start camera"
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        }
                    )
                    // Subtle framing guide
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp, vertical = 32.dp)
                            .border(2.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    )
                }
            }

            if (isCapturing || isBuildingPdf) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(22.dp))
                        Text(
                            text = if (isBuildingPdf) "Building multi-page PDF..." else "Capturing...",
                            color = Color.White
                        )
                    }
                }
            }
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage.orEmpty(),
                color = MaterialTheme.colorScheme.errorContainer,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Per-page edit controls when inspecting a captured page
        if (activePage != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF141414))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScanFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = activePage.filter == filter,
                            onClick = {
                                pages[selectedPageIndex] = activePage.copy(filter = filter)
                            },
                            label = { Text(filter.label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        pages[selectedPageIndex] = activePage.copy(
                            rotationDegrees = (activePage.rotationDegrees + 90) % 360
                        )
                    }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate 90°", tint = Color.White)
                    }
                    IconButton(onClick = {
                        val nextInset = when {
                            activePage.cropInsetFraction < 0.05f -> 0.08f
                            activePage.cropInsetFraction < 0.12f -> 0.15f
                            else -> 0f
                        }
                        pages[selectedPageIndex] = activePage.copy(cropInsetFraction = nextInset)
                    }) {
                        Icon(
                            Icons.Filled.Crop,
                            contentDescription = "Cycle border crop",
                            tint = if (activePage.cropInsetFraction > 0f) MaterialTheme.colorScheme.primary else Color.White
                        )
                    }
                    IconButton(
                        enabled = selectedPageIndex > 0,
                        onClick = {
                            val idx = selectedPageIndex
                            val item = pages.removeAt(idx)
                            pages.add(idx - 1, item)
                            selectedPageIndex = idx - 1
                        }
                    ) {
                        Icon(
                            Icons.Filled.ChevronLeft,
                            contentDescription = "Move page left",
                            tint = if (selectedPageIndex > 0) Color.White else Color.Gray
                        )
                    }
                    IconButton(
                        enabled = selectedPageIndex < pages.lastIndex,
                        onClick = {
                            val idx = selectedPageIndex
                            val item = pages.removeAt(idx)
                            pages.add(idx + 1, item)
                            selectedPageIndex = idx + 1
                        }
                    ) {
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = "Move page right",
                            tint = if (selectedPageIndex < pages.lastIndex) Color.White else Color.Gray
                        )
                    }
                    IconButton(onClick = {
                        val removed = pages.removeAt(selectedPageIndex)
                        runCatching { removed.imageFile.delete() }
                        selectedPageIndex = if (pages.isEmpty()) -1 else selectedPageIndex.coerceAtMost(pages.lastIndex)
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete page", tint = Color(0xFFFF8A80))
                    }
                }
            }
        }

        // Bottom strip: thumbnails + shutter + save PDF
        Surface(
            color = Color(0xFF101010),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pages.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        pages.forEachIndexed { idx, draft ->
                            val isSelected = idx == selectedPageIndex
                            val thumb = remember(draft.imageFile) {
                                BitmapFactory.decodeFile(
                                    draft.imageFile.absolutePath,
                                    BitmapFactory.Options().apply { inSampleSize = 8 }
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(56.dp, 72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.3f),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        selectedPageIndex = if (isSelected) -1 else idx
                                    }
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = "Page ${idx + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Surface(
                                    color = Color.Black.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(topEnd = 6.dp),
                                    modifier = Modifier.align(Alignment.BottomStart)
                                ) {
                                    Text(
                                        text = "${idx + 1}",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        label = { Text("PDF filename", color = Color.White.copy(alpha = 0.7f)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(onClick = onClose) {
                        Text("Cancel", color = Color.White)
                    }

                    // Shutter button
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .border(3.dp, Color.White, CircleShape)
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(enabled = hasCameraPermission && !isCapturing && !isBuildingPdf) {
                                isCapturing = true
                                errorMessage = null
                                val outFile = File(scanDir, "page_${UUID.randomUUID()}.jpg")
                                val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                                imageCapture.takePicture(
                                    opts,
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            pages.add(
                                                ScannedPageDraft(
                                                    id = UUID.randomUUID().toString(),
                                                    imageFile = outFile
                                                )
                                            )
                                            isCapturing = false
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            errorMessage = exception.message ?: "Capture failed"
                                            isCapturing = false
                                        }
                                    }
                                )
                            }
                            .testTag("scanner_shutter_btn")
                    )

                    Button(
                        enabled = pages.isNotEmpty() && !isCapturing && !isBuildingPdf,
                        onClick = {
                            isBuildingPdf = true
                            errorMessage = null
                            val cleanName = fileName.trim().ifBlank { "Scan.pdf" }
                                .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
                            val outputPdf = File(context.cacheDir, "scan_${UUID.randomUUID()}.pdf")
                            val snapshot = pages.toList()
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    DocumentScanPdfBuilder.buildPdfFromPages(snapshot, outputPdf)
                                }
                                isBuildingPdf = false
                                result.onSuccess { pdf ->
                                    onSavePdf(pdf, cleanName)
                                }.onFailure { err ->
                                    errorMessage = err.message ?: "Failed to build PDF"
                                }
                            }
                        },
                        modifier = Modifier.testTag("scanner_save_pdf_btn")
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save PDF")
                    }
                }
            }
        }
    }
}
