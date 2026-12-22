package com.lateinlabs.pocketdrive.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lateinlabs.pocketdrive.data.local.FileItemEntity
import com.lateinlabs.pocketdrive.ui.components.DriveFileTypeBadge
import com.lateinlabs.pocketdrive.ui.components.ExpressiveOrbitLoadingState
import com.lateinlabs.pocketdrive.ui.components.MarkdownLiveEditor
import com.lateinlabs.pocketdrive.ui.components.formatBytes
import com.lateinlabs.pocketdrive.ui.components.isEditableTextItem
import com.lateinlabs.pocketdrive.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.material.icons.filled.History

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewScreen(
    fileItem: FileItemEntity,
    localFile: File?,
    streamInfo: Pair<String, String>?,
    isLoading: Boolean,
    isGuestMode: Boolean = false,
    isReadOnly: Boolean = false,
    adaptiveQualityLabel: String? = null,
    onClose: () -> Unit,
    onToggleStar: () -> Unit,
    onShare: () -> Unit,
    onOpenWith: () -> Unit,
    onExport: () -> Unit,
    onSaveText: (String) -> Unit,
    onOpenVersions: () -> Unit = {},
    onOpenComments: () -> Unit = {},
    onOpenAccess: () -> Unit = {},
    siblingItems: List<FileItemEntity> = emptyList(),
    onActiveSiblingChange: (FileItemEntity) -> Unit = {}
) {
    BackHandler { onClose() }

    val mime = fileItem.mimeType.lowercase()
    val name = fileItem.name.lowercase()
    val isImage = mime.startsWith("image/")
    val isPdf = mime == "application/pdf" || name.endsWith(".pdf")
    val isMedia = mime.startsWith("video/") || mime.startsWith("audio/")
    val isText = isEditableTextItem(fileItem)

    var savedText by remember(fileItem.id, localFile) { mutableStateOf("") }
    var textBuffer by remember(fileItem.id, localFile) { mutableStateOf("") }
    var textLoaded by remember(fileItem.id, localFile) { mutableStateOf(false) }

    LaunchedEffect(localFile, isText) {
        if (isText && localFile != null && localFile.exists()) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { localFile.readText() }.getOrDefault("")
            }
            savedText = loaded
            textBuffer = loaded
            textLoaded = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = fileItem.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (!adaptiveQualityLabel.isNullOrBlank()) {
                                "${formatBytes(fileItem.sizeBytes)} · $adaptiveQualityLabel"
                            } else {
                                formatBytes(fileItem.sizeBytes)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("preview_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close preview")
                    }
                },
                actions = {
                    if (!isGuestMode && !isReadOnly && isText && textLoaded && textBuffer != savedText) {
                        IconButton(
                            onClick = {
                                onSaveText(textBuffer)
                                savedText = textBuffer
                            },
                            modifier = Modifier.testTag("preview_edit_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Save note"
                            )
                        }
                    }
                    if (!isGuestMode) {
                        IconButton(
                            onClick = onOpenComments,
                            modifier = Modifier.testTag("preview_comments_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = "Comments")
                        }
                        IconButton(
                            onClick = onOpenAccess,
                            modifier = Modifier.testTag("preview_access_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = "Access and roles")
                        }
                        IconButton(
                            onClick = onOpenVersions,
                            modifier = Modifier.testTag("preview_versions_button")
                        ) {
                            Icon(Icons.Filled.History, contentDescription = "Version history")
                        }
                    }
                    if (!isGuestMode && !isReadOnly) {
                        IconButton(onClick = onToggleStar) {
                            Icon(
                                imageVector = if (fileItem.isStarred) Icons.Filled.Star else Icons.Filled.StarBorder,
                                contentDescription = "Star file"
                            )
                        }
                    }
                    if (!isGuestMode) {
                        IconButton(onClick = onShare) {
                            Icon(Icons.Filled.Share, contentDescription = "Share file")
                        }
                    }
                    if (localFile != null) {
                        IconButton(onClick = onOpenWith) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open with")
                        }
                        IconButton(onClick = onExport) {
                            Icon(Icons.Filled.Download, contentDescription = "Save copy")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        val fileSiblings = remember(siblingItems, fileItem.id) {
            val filtered = siblingItems.filter { !it.isFolder }
            if (filtered.any { it.id == fileItem.id }) filtered else listOf(fileItem)
        }
        val initialPage = remember(fileSiblings) {
            fileSiblings.indexOfFirst { it.id == fileItem.id }.coerceAtLeast(0)
        }
        val pagerState = rememberPagerState(initialPage = initialPage) { fileSiblings.size }

        LaunchedEffect(fileItem.id, fileSiblings) {
            val targetIdx = fileSiblings.indexOfFirst { it.id == fileItem.id }
            if (targetIdx >= 0 && targetIdx != pagerState.currentPage) {
                pagerState.scrollToPage(targetIdx)
            }
        }
        LaunchedEffect(pagerState.currentPage, fileSiblings) {
            val pageItem = fileSiblings.getOrNull(pagerState.currentPage)
            if (pageItem != null && pageItem.id != fileItem.id) {
                onActiveSiblingChange(pageItem)
            }
        }

        HorizontalPager(
            state = pagerState,
            userScrollEnabled = fileSiblings.size > 1 && !isText,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(
                    if (isImage || isMedia) Color.Black else MaterialTheme.colorScheme.background
                )
        ) { pageIndex ->
            val pageItem = fileSiblings[pageIndex]
            val isCurrent = pageItem.id == fileItem.id
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (!isCurrent) {
                    ExpressiveOrbitLoadingState(
                        title = pageItem.name,
                        subtitle = "Loading sibling preview..."
                    )
                } else when {
                isLoading && localFile == null && streamInfo == null -> {
                    ExpressiveOrbitLoadingState(
                        title = "Loading preview...",
                        subtitle = adaptiveQualityLabel?.let { "Adapting for network ($it)" }
                            ?: "Fetching ${fileItem.name}"
                    )
                }

                isImage && localFile != null -> {
                    ZoomableImagePreview(file = localFile, contentDescription = fileItem.name)
                }

                isPdf && localFile != null -> {
                    PdfPagesViewer(file = localFile)
                }

                isMedia && (localFile != null || streamInfo != null) -> {
                    MediaPlayerPreview(localFile = localFile, streamInfo = streamInfo)
                }

                isText && localFile != null -> {
                    MarkdownLiveEditor(
                        fileName = fileItem.name,
                        text = textBuffer,
                        onTextChange = { textBuffer = it },
                        isDirty = textLoaded && textBuffer != savedText,
                        isReadOnly = isGuestMode || isReadOnly,
                        onSave = {
                            onSaveText(textBuffer)
                            savedText = textBuffer
                        }
                    )
                }

                else -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(96.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                DriveFileTypeBadge(item = fileItem, size = 48.dp)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = fileItem.name,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${fileItem.mimeType} · ${formatBytes(fileItem.sizeBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onOpenWith) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Open With")
                            }
                            OutlinedButton(onClick = onExport) {
                                Icon(Icons.Filled.Download, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Download")
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun ZoomableImagePreview(file: File, contentDescription: String) {
    val context = LocalContext.current
    // Cap decode size: the preview is zoomable, but a full-resolution 12 MP+ decode
    // is still the main OOM risk on this screen.
    val previewRequest =
        remember(file) {
            ImageRequest.Builder(context)
                .data(file)
                .size(2048)
                .crossfade(true)
                .build()
        }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    if (newScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = previewRequest,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        )
    }
}

@Composable
private fun PdfPagesViewer(file: File) {
    var pages by remember(file) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var isRendering by remember(file) { mutableStateOf(true) }
    var errorMsg by remember(file) { mutableStateOf<String?>(null) }

    LaunchedEffect(file) {
        isRendering = true
        errorMsg = null
        withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                val rendered = mutableListOf<Bitmap>()
                val count = renderer.pageCount.coerceAtMost(40)
                for (i in 0 until count) {
                    val page = renderer.openPage(i)
                    val bmp = Bitmap.createBitmap(
                        (page.width * 2).coerceAtMost(1800),
                        (page.height * 2).coerceAtMost(2400),
                        Bitmap.Config.ARGB_8888
                    )
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()
                    rendered.add(bmp)
                }
                renderer.close()
                pfd.close()
                rendered
            }.onSuccess {
                pages = it
                isRendering = false
            }.onFailure {
                errorMsg = it.message ?: "Unable to render PDF"
                isRendering = false
            }
        }
    }

    when {
        isRendering -> ExpressiveOrbitLoadingState(
            title = "Rendering PDF pages...",
            subtitle = "Preparing crisp document layout"
        )
        errorMsg != null -> Text(errorMsg ?: "PDF error", color = MaterialTheme.colorScheme.error)
        else -> {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(pages) { index, bitmap ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "PDF Page ${index + 1}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Page ${index + 1} of ${pages.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MediaPlayerPreview(
    localFile: File?,
    streamInfo: Pair<String, String>?
) {
    val context = LocalContext.current
    val player = remember(localFile, streamInfo) {
        val builder = ExoPlayer.Builder(context)
        if (streamInfo != null && localFile == null) {
            val httpFactory = DefaultHttpDataSource.Factory().apply {
                if (streamInfo.second.isNotBlank()) {
                    setDefaultRequestProperties(mapOf("Authorization" to "Bearer ${streamInfo.second}"))
                }
            }
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
        }
        builder.build().apply {
            val uri = if (localFile != null) Uri.fromFile(localFile) else Uri.parse(streamInfo!!.first)
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}
