package com.mokidor.atelierp.ui.library

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.ui.theme.StudioAmber
import com.mokidor.atelierp.ui.theme.StudioCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface LightboxLoadState {
    data object Loading : LightboxLoadState
    data class Loaded(val data: PromptWithImages?) : LightboxLoadState
}

private val LightboxBackdrop = Color(0xFF07080B)
private const val LIGHTBOX_MIN_SCALE = 1f
private const val LIGHTBOX_MAX_SCALE = 5f
private const val LIGHTBOX_DOUBLE_TAP_SCALE = 2.5f

@Composable
fun LightboxScreen(
    promptId: String,
    initialIndex: Int,
    viewModel: LibraryViewModel,
    onNavigateBack: () -> Unit,
    onImg2Img: (promptId: String, localImagePath: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val libraryUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hideNsfw by viewModel.hideNsfw.collectAsStateWithLifecycle()

    val promptFlow = remember(promptId, viewModel) {
        viewModel.observePrompt(promptId).map { LightboxLoadState.Loaded(it) }
    }
    val loadState by promptFlow.collectAsStateWithLifecycle(initialValue = LightboxLoadState.Loading)

    var hasNavigatedBack by remember { mutableStateOf(false) }
    val navigateBackOnce: () -> Unit = remember(onNavigateBack) {
        {
            if (!hasNavigatedBack) {
                hasNavigatedBack = true
                onNavigateBack()
            }
        }
    }

    LaunchedEffect(libraryUiState.userMessage) {
        val msg = libraryUiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LightboxBackdrop),
    ) {
        when (val state = loadState) {
            LightboxLoadState.Loading -> {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            is LightboxLoadState.Loaded -> {
                val promptWithImages = state.data
                val images = remember(promptWithImages, hideNsfw) {
                    val raw = promptWithImages?.images.orEmpty()
                    if (hideNsfw) {
                        val parentNsfw = promptWithImages?.prompt?.isNsfw == true
                        raw.filterNot { it.isNsfw || parentNsfw }
                    } else {
                        raw
                    }
                }

                if (promptWithImages == null || images.isEmpty()) {
                    LaunchedEffect(promptWithImages, images.isEmpty()) {
                        navigateBackOnce()
                    }
                } else {
                    LightboxPagerViewer(
                        promptId = promptId,
                        promptTitle = promptWithImages.prompt.title,
                        images = images,
                        coverImageId = promptWithImages.coverImage?.id,
                        initialIndex = initialIndex,
                        snackbarHostState = snackbarHostState,
                        onNavigateBack = navigateBackOnce,
                        onSetCover = { image ->
                            viewModel.setCoverImage(promptId, image.id)
                        },
                        onSaveToGallery = { image ->
                            viewModel.exportImageToSystemGallery(
                                image = image,
                                displayNameHint = promptWithImages.prompt.title.ifBlank { null },
                            )
                        },
                        onShareImage = { image ->
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    resolveShareableUri(context, File(image.localPath))
                                }
                                result.fold(
                                    onSuccess = { uri ->
                                        val shareLaunched = launchImageShareChooser(
                                            context = context,
                                            imageUri = uri,
                                            title = promptWithImages.prompt.title,
                                        )
                                        if (!shareLaunched) {
                                            viewModel.showMessage("未找到可接收分享的应用")
                                        }
                                    },
                                    onFailure = { error ->
                                        viewModel.showMessage(UserErrorMapper.toUserMessage(error))
                                    },
                                )
                            }
                        },
                        onImg2Img = { image ->
                            onImg2Img(promptId, image.localPath)
                        },
                        onDeleteImage = { image ->
                            val isLastImage = images.size <= 1
                            viewModel.deleteImage(image) {
                                if (isLastImage) {
                                    navigateBackOnce()
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LightboxPagerViewer(
    promptId: String,
    promptTitle: String,
    images: List<PromptImage>,
    coverImageId: String?,
    initialIndex: Int,
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    onSetCover: (PromptImage) -> Unit,
    onSaveToGallery: (PromptImage) -> Unit,
    onShareImage: (PromptImage) -> Unit,
    onImg2Img: (PromptImage) -> Unit,
    onDeleteImage: (PromptImage) -> Unit,
) {
    val safeInitial = remember(promptId, initialIndex) {
        initialIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    }
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { images.size },
    )

    var barsVisible by remember { mutableStateOf(true) }
    var currentPageZoomed by remember { mutableStateOf(false) }
    var pendingDeleteImage by remember { mutableStateOf<PromptImage?>(null) }

    LaunchedEffect(images.size) {
        if (images.isNotEmpty() && pagerState.currentPage >= images.size) {
            pagerState.scrollToPage(images.lastIndex)
        }
    }

    val safeCurrentIndex = pagerState.currentPage.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    val currentImage = images[safeCurrentIndex]
    val isCurrentCover = currentImage.id == coverImageId

    LaunchedEffect(pagerState.currentPage) {
        currentPageZoomed = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !currentPageZoomed,
            key = { page -> images.getOrNull(page)?.id ?: page },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val image = images.getOrNull(page) ?: return@HorizontalPager
            val isActive = page == pagerState.currentPage
            ZoomableLightboxImage(
                image = image,
                isActivePage = isActive,
                onZoomChanged = { zoomed ->
                    if (isActive) {
                        currentPageZoomed = zoomed
                    }
                },
                onToggleBars = { barsVisible = !barsVisible },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Top Overlay Bar
        AnimatedVisibility(
            visible = barsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.78f),
                                Color.Black.copy(alpha = 0.35f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "退出全屏预览",
                            tint = Color.White,
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${safeCurrentIndex + 1} / ${images.size}",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val metaInfo = buildList {
                            if (currentImage.width > 0 && currentImage.height > 0) {
                                add("${currentImage.width}×${currentImage.height}")
                            }
                            val sizeLabel = formatFileSize(currentImage.fileSize)
                            if (sizeLabel.isNotEmpty()) add(sizeLabel)
                            if (promptTitle.isNotBlank()) add(promptTitle)
                        }.joinToString(" · ")
                        if (metaInfo.isNotBlank()) {
                            Text(
                                text = metaInfo,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (isCurrentCover) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = StudioAmber.copy(alpha = 0.22f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = StudioAmber,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "当前封面",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioAmber,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Snackbar positioned cleanly above bottom action bar
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (barsVisible) 92.dp else 16.dp, start = 16.dp, end = 16.dp),
        )

        // Bottom Overlay Action Bar
        AnimatedVisibility(
            visible = barsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.55f),
                                Color.Black.copy(alpha = 0.88f),
                            ),
                        ),
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LightboxActionItem(
                        icon = if (isCurrentCover) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        label = if (isCurrentCover) "已设封面" else "设为封面",
                        tint = if (isCurrentCover) StudioAmber else Color.White,
                        onClick = { onSetCover(currentImage) },
                        modifier = Modifier.weight(1f),
                    )
                    LightboxActionItem(
                        icon = Icons.Rounded.Download,
                        label = "保存相册",
                        tint = Color.White,
                        onClick = { onSaveToGallery(currentImage) },
                        modifier = Modifier.weight(1f),
                    )
                    LightboxActionItem(
                        icon = Icons.Rounded.Share,
                        label = "系统分享",
                        tint = Color.White,
                        onClick = { onShareImage(currentImage) },
                        modifier = Modifier.weight(1f),
                    )
                    LightboxActionItem(
                        icon = Icons.Rounded.AutoFixHigh,
                        label = "图生图重绘",
                        tint = Color.White,
                        onClick = { onImg2Img(currentImage) },
                        modifier = Modifier.weight(1f),
                    )
                    LightboxActionItem(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "删除图片",
                        tint = StudioCoral,
                        onClick = { pendingDeleteImage = currentImage },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    pendingDeleteImage?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteImage = null },
            title = { Text("删除这张图片？") },
            text = { Text("图片将从当前提示词的本地图库中永久移除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteImage = null
                        onDeleteImage(target)
                    },
                ) {
                    Text(
                        text = "确认删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteImage = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun ZoomableLightboxImage(
    image: PromptImage,
    isActivePage: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onToggleBars: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var scale by remember(image.id) { mutableFloatStateOf(LIGHTBOX_MIN_SCALE) }
    var offset by remember(image.id) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != LIGHTBOX_MIN_SCALE) {
            scale = LIGHTBOX_MIN_SCALE
            offset = Offset.Zero
        }
    }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.01f)
    }

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(image.id) {
                detectTapGestures(
                    onTap = { onToggleBars() },
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.05f) {
                            scale = LIGHTBOX_MIN_SCALE
                            offset = Offset.Zero
                        } else {
                            val targetScale = LIGHTBOX_DOUBLE_TAP_SCALE
                            val centerX = containerSize.width / 2f
                            val centerY = containerSize.height / 2f
                            val rawOffset = Offset(
                                x = (centerX - tapOffset.x) * (targetScale - 1f),
                                y = (centerY - tapOffset.y) * (targetScale - 1f),
                            )
                            scale = targetScale
                            offset = clampPanOffset(rawOffset, targetScale, containerSize)
                        }
                    },
                )
            }
            .pointerInput(image.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pressedCount >= 2) {
                            val updatedScale = (scale * zoomChange)
                                .coerceIn(LIGHTBOX_MIN_SCALE, LIGHTBOX_MAX_SCALE)
                            val updatedOffset = if (updatedScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                clampPanOffset(
                                    offset = offset + panChange,
                                    scale = updatedScale,
                                    containerSize = containerSize,
                                )
                            }
                            scale = updatedScale
                            offset = updatedOffset
                            event.changes.forEach { change ->
                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        } else if (pressedCount == 1 && scale > 1.01f) {
                            val updatedOffset = clampPanOffset(
                                offset = offset + panChange,
                                scale = scale,
                                containerSize = containerSize,
                            )
                            offset = updatedOffset
                            event.changes.forEach { change ->
                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        }
                        // When pressedCount == 1 and scale <= 1.01f, intentionally do NOT consume
                        // so HorizontalPager smoothly handles horizontal page swiping.
                    } while (event.changes.any { it.pressed })

                    if (scale < 1.03f) {
                        scale = LIGHTBOX_MIN_SCALE
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(File(image.localPath))
                .crossfade(true)
                .build(),
            contentDescription = "全屏图片预览",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

@Composable
private fun LightboxActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun clampPanOffset(
    offset: Offset,
    scale: Float,
    containerSize: IntSize,
): Offset {
    if (scale <= 1f || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = (containerSize.width * (scale - 1f)) / 2f
    val maxY = (containerSize.height * (scale - 1f)) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}

internal fun pruneShareCacheDir(
    shareDir: File,
    nowMillis: Long = System.currentTimeMillis(),
    maxAgeMillis: Long = 24L * 60L * 60L * 1000L,
    maxFilesToKeep: Int = 10,
) {
    runCatching {
        val files = shareDir.listFiles()?.filter { it.isFile } ?: return
        val cutoff = nowMillis - maxAgeMillis
        val survivors = mutableListOf<File>()
        for (file in files) {
            if (file.lastModified() < cutoff) {
                file.delete()
            } else {
                survivors.add(file)
            }
        }
        val keepBeforeWrite = (maxFilesToKeep - 1).coerceAtLeast(0)
        if (survivors.size > keepBeforeWrite) {
            survivors
                .sortedByDescending { it.lastModified() }
                .drop(keepBeforeWrite)
                .forEach { it.delete() }
        }
    }
}

private fun resolveShareableUri(context: Context, sourceFile: File): Result<Uri> = runCatching {
    require(sourceFile.isFile) { "本地图片文件不存在，无法分享" }
    val authority = "${context.packageName}.fileprovider"
    try {
        FileProvider.getUriForFile(context, authority, sourceFile)
    } catch (_: IllegalArgumentException) {
        // Fallback into configured <cache-path name="share_cache" path="share_cache/" />
        val shareDir = File(context.cacheDir, "share_cache").apply { mkdirs() }
        pruneShareCacheDir(shareDir)
        val ext = sourceFile.extension.ifBlank { "png" }
        val targetFile = File(shareDir, "share_${System.currentTimeMillis()}.$ext")
        sourceFile.copyTo(targetFile, overwrite = true)
        FileProvider.getUriForFile(context, authority, targetFile)
    }
}

private fun launchImageShareChooser(
    context: Context,
    imageUri: Uri,
    title: String,
): Boolean = runCatching {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/*"
        putExtra(Intent.EXTRA_STREAM, imageUri)
        if (title.isNotBlank()) {
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        clipData = ClipData.newRawUri("AtelierP 分享图片", imageUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(shareIntent, "分享图像").apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(chooser)
}.isSuccess
