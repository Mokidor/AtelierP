package com.mokidor.atelierp.ui.library

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ControlPointDuplicate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

private sealed interface DetailLoadState {
    data object Loading : DetailLoadState
    data class Loaded(val viewData: PromptDetailViewData?) : DetailLoadState
}

private enum class WorkflowJsonTab {
    API,
    UI,
}

private const val MAX_WORKFLOW_PREVIEW_CHARS = 32_768

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PromptDetailScreen(
    promptId: String,
    viewModel: LibraryViewModel,
    privacyBlurEnabled: Boolean = false,
    onNavigateBack: () -> Unit,
    onEditPrompt: (promptId: String) -> Unit,
    onGenerateTxt2Img: (promptId: String) -> Unit,
    onOpenLightbox: (promptId: String, initialIndex: Int) -> Unit,
    onClonedPrompt: (newPromptId: String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val libraryUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeComfyServer by viewModel.activeComfyServer.collectAsStateWithLifecycle()
    val hideNsfw by viewModel.hideNsfw.collectAsStateWithLifecycle()

    val detailFlow = remember(promptId, viewModel) {
        viewModel.observePromptDetail(promptId).map { DetailLoadState.Loaded(it) }
    }
    val loadState by detailFlow.collectAsStateWithLifecycle(initialValue = DetailLoadState.Loading)

    var moreMenuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showWorkflowPreviewDialog by remember { mutableStateOf(false) }
    var pendingSafExportJson by remember { mutableStateOf<String?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addImagesToPrompt(
                promptId = promptId,
                uriStrings = uris.map { it.toString() },
            )
        }
    }

    val exportJsonDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { targetUri ->
        val jsonToWrite = pendingSafExportJson
        pendingSafExportJson = null
        if (targetUri == null || jsonToWrite.isNullOrBlank()) return@rememberLauncherForActivityResult

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(targetUri)?.use { output ->
                        output.write(jsonToWrite.toByteArray(StandardCharsets.UTF_8))
                        output.flush()
                    } ?: error("无法写入目标文件")
                }
            }
            result.fold(
                onSuccess = { viewModel.showMessage("已导出工作流 JSON 文件") },
                onFailure = { viewModel.showMessage(UserErrorMapper.toUserMessage(it)) },
            )
        }
    }

    LaunchedEffect(libraryUiState.userMessage) {
        val msg = libraryUiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    val detailViewData = (loadState as? DetailLoadState.Loaded)?.viewData
    val promptWithImages = detailViewData?.promptWithImages
    val hiddenNsfwImageCount = detailViewData?.hiddenNsfwImageCount ?: 0
    val prompt = promptWithImages?.prompt

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = prompt?.title?.ifBlank { "提示词详情" } ?: "提示词详情",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (prompt?.isNsfw == true) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                            ) {
                                Text(
                                    text = "NSFW",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (prompt != null) {
                        IconButton(onClick = { onEditPrompt(prompt.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "编辑提示词",
                            )
                        }
                        Box {
                            IconButton(onClick = { moreMenuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "更多操作",
                                )
                            }
                            DropdownMenu(
                                expanded = moreMenuExpanded,
                                onDismissRequest = { moreMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("复制完整参数块") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        val block = viewModel.formatParameterBlock(prompt)
                                        copyTextToClipboard(context, "AtelierP 参数块", block)
                                        viewModel.showMessage("已复制完整参数块")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("复制为新变体 (克隆)") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ControlPointDuplicate,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        viewModel.clonePrompt(prompt.id) { newId ->
                                            onClonedPrompt(newId)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (prompt.isNsfw) "取消 NSFW 标记" else "标记为 NSFW")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (prompt.isNsfw) {
                                                Icons.Rounded.Visibility
                                            } else {
                                                Icons.Rounded.VisibilityOff
                                            },
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        viewModel.setPromptNsfw(prompt.id, !prompt.isNsfw)
                                    },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "删除提示词",
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        showDeleteConfirm = true
                                    },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        when (loadState) {
            DetailLoadState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            is DetailLoadState.Loaded -> {
                if (promptWithImages == null || prompt == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "未找到该提示词",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "该条目可能已被删除或移除。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onNavigateBack) {
                                Text("返回列表")
                            }
                        }
                    }
                } else {
                    PromptDetailContent(
                        promptWithImages = promptWithImages,
                        activeComfyServer = activeComfyServer,
                        isBusy = libraryUiState.isBusy,
                        privacyBlurEnabled = privacyBlurEnabled,
                        hideNsfw = hideNsfw,
                        hiddenNsfwImageCount = hiddenNsfwImageCount,
                        onDisableHideNsfw = { viewModel.setHideNsfw(false) },
                        resolveTargetSubdir = { resource ->
                            viewModel.resolveResourceTargetDir(
                                resource = resource,
                                availableDirs = activeComfyServer?.capabilities?.colabDownloadDirs.orEmpty(),
                            )
                        },
                        onGenerateTxt2Img = { onGenerateTxt2Img(prompt.id) },
                        onPushWorkflowToSidebar = { viewModel.pushWorkflowToComfySidebar(prompt) },
                        onOpenWorkflowPreview = { showWorkflowPreviewDialog = true },
                        onPushResourceDownload = { resource ->
                            viewModel.pushResourceRemoteDownload(resource)
                        },
                        onCopyFullBlock = {
                            val block = viewModel.formatParameterBlock(prompt)
                            copyTextToClipboard(context, "AtelierP 参数块", block)
                            viewModel.showMessage("已复制完整参数块")
                        },
                        onClone = {
                            viewModel.clonePrompt(prompt.id) { newId ->
                                onClonedPrompt(newId)
                            }
                        },
                        onAddLocalImages = {
                            imagePickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onOpenLightbox = { index -> onOpenLightbox(prompt.id, index) },
                        onCopyText = { label, text, msg ->
                            copyTextToClipboard(context, label, text)
                            viewModel.showMessage(msg)
                        },
                        onOpenUrl = { url ->
                            val opened = runCatching {
                                val normalized = if (
                                    url.startsWith("http://", ignoreCase = true) ||
                                    url.startsWith("https://", ignoreCase = true)
                                ) {
                                    url
                                } else {
                                    "https://$url"
                                }
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
                                context.startActivity(intent)
                            }.isSuccess
                            if (!opened) {
                                viewModel.showMessage("无法打开链接，已为您保留可复制地址")
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && prompt != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("确认删除提示词？") },
            text = {
                Text("删除「${prompt.title.ifBlank { "未命名提示词" }}」后，关联的本地记录将无法恢复。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deletePrompt(prompt.id) {
                            onNavigateBack()
                        }
                    },
                ) {
                    Text(
                        text = "确认删除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    if (showWorkflowPreviewDialog && prompt != null) {
        WorkflowJsonPreviewDialog(
            promptTitle = prompt.title,
            promptId = prompt.id,
            workflowApiJson = prompt.workflowApiJson,
            workflowUiJson = prompt.workflowUiJson,
            onDismiss = { showWorkflowPreviewDialog = false },
            onCopyJson = { label, json ->
                copyTextToClipboard(context, label, json)
                viewModel.showMessage("已复制 $label JSON")
            },
            onShareJson = { fileName, json ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        writeShareableJsonFile(context, fileName, json)
                    }
                    result.fold(
                        onSuccess = { uri ->
                            val launched = launchJsonShareChooser(
                                context = context,
                                jsonUri = uri,
                                title = fileName,
                            )
                            if (!launched) {
                                viewModel.showMessage("未找到可接收 JSON 文件的分享应用")
                            }
                        },
                        onFailure = { viewModel.showMessage(UserErrorMapper.toUserMessage(it)) },
                    )
                }
            },
            onExportSafJson = { suggestedFileName, json ->
                pendingSafExportJson = json
                exportJsonDocumentLauncher.launch(suggestedFileName)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptDetailContent(
    promptWithImages: PromptWithImages,
    activeComfyServer: ComfyServerConfig?,
    isBusy: Boolean,
    privacyBlurEnabled: Boolean,
    hideNsfw: Boolean,
    hiddenNsfwImageCount: Int,
    onDisableHideNsfw: () -> Unit,
    resolveTargetSubdir: (PromptResource) -> String,
    onGenerateTxt2Img: () -> Unit,
    onPushWorkflowToSidebar: () -> Unit,
    onOpenWorkflowPreview: () -> Unit,
    onPushResourceDownload: (PromptResource) -> Unit,
    onCopyFullBlock: () -> Unit,
    onClone: () -> Unit,
    onAddLocalImages: () -> Unit,
    onOpenLightbox: (Int) -> Unit,
    onCopyText: (label: String, text: String, feedback: String) -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prompt = promptWithImages.prompt
    val images = promptWithImages.images
    val coverId = promptWithImages.coverImage?.id
    val hasApiWorkflow = !prompt.workflowApiJson.isNullOrBlank()
    val hasUiWorkflow = !prompt.workflowUiJson.isNullOrBlank()
    val hasAnyWorkflow = hasApiWorkflow || hasUiWorkflow

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Quick Action Bar
        item(key = "quick_actions") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onGenerateTxt2Img,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(vertical = 13.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hasApiWorkflow) "用原工作流去生图" else "去生图 (文生图)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item {
                        FilledTonalButton(
                            onClick = onCopyFullBlock,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("复制参数块")
                        }
                    }
                    item {
                        FilledTonalButton(
                            onClick = onClone,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ControlPointDuplicate,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("克隆变体")
                        }
                    }
                    item {
                        FilledTonalButton(
                            onClick = onAddLocalImages,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("添加本地图片")
                        }
                    }
                }
            }
        }

        // Gallery Section
        item(key = "gallery") {
            DetailGallerySection(
                images = images,
                coverImageId = coverId,
                privacyBlurEnabled = privacyBlurEnabled,
                hideNsfw = hideNsfw,
                hiddenNsfwImageCount = hiddenNsfwImageCount,
                onDisableHideNsfw = onDisableHideNsfw,
                onImageClick = onOpenLightbox,
                onAddLocalImages = onAddLocalImages,
            )
        }

        // Embedded Original ComfyUI Workflow Card
        if (hasAnyWorkflow) {
            item(key = "original_workflow") {
                DetailOriginalWorkflowCard(
                    hasApiWorkflow = hasApiWorkflow,
                    hasUiWorkflow = hasUiWorkflow,
                    apiJsonSizeBytes = prompt.workflowApiJson?.toByteArray(StandardCharsets.UTF_8)?.size?.toLong() ?: 0L,
                    uiJsonSizeBytes = prompt.workflowUiJson?.toByteArray(StandardCharsets.UTF_8)?.size?.toLong() ?: 0L,
                    activeComfyServer = activeComfyServer,
                    isBusy = isBusy,
                    onGenerateWithWorkflow = onGenerateTxt2Img,
                    onPushWorkflowToSidebar = onPushWorkflowToSidebar,
                    onOpenPreviewExport = onOpenWorkflowPreview,
                )
            }
        }

        // Associated Base Models & LoRAs Resources Card
        if (prompt.resources.isNotEmpty()) {
            item(key = "associated_resources") {
                DetailResourcesCard(
                    resources = prompt.resources,
                    activeComfyServer = activeComfyServer,
                    isBusy = isBusy,
                    resolveTargetSubdir = resolveTargetSubdir,
                    onPushDownload = onPushResourceDownload,
                    onCopyFileName = { fileName ->
                        onCopyText("模型文件名", fileName, "已复制文件名：$fileName")
                    },
                    onOpenDownloadUrl = onOpenUrl,
                )
            }
        }

        // Positive Prompt Card
        item(key = "positive_prompt") {
            DetailPromptTextCard(
                title = "正向提示词",
                subtitle = "Positive Prompt",
                text = prompt.positivePrompt,
                emptyPlaceholder = "暂未填写正向提示词",
                accentColor = MaterialTheme.colorScheme.primary,
                onCopy = {
                    onCopyText("正向提示词", prompt.positivePrompt, "已复制正向提示词")
                },
            )
        }

        // Negative Prompt Card
        item(key = "negative_prompt") {
            DetailPromptTextCard(
                title = "负向提示词",
                subtitle = "Negative Prompt",
                text = prompt.negativePrompt,
                emptyPlaceholder = "未设置负向提示词",
                accentColor = MaterialTheme.colorScheme.secondary,
                onCopy = {
                    onCopyText("负向提示词", prompt.negativePrompt, "已复制负向提示词")
                },
            )
        }

        // Generation Parameters Card
        item(key = "generation_params") {
            DetailParamsCard(
                prompt = prompt,
                onCopySeed = { seed ->
                    onCopyText("Seed", seed, "已复制 Seed：$seed")
                },
                onCopyFullBlock = onCopyFullBlock,
            )
        }

        // Tags Card
        if (prompt.tags.isNotEmpty()) {
            item(key = "tags") {
                DetailSectionCard(
                    title = "标签",
                    icon = Icons.Rounded.Tag,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        prompt.tags.forEach { tag ->
                            AssistChip(
                                onClick = {
                                    onCopyText("标签", tag, "已复制标签 #$tag")
                                },
                                label = { Text("#$tag") },
                            )
                        }
                    }
                }
            }
        }

        // Source URL Card
        if (prompt.sourceUrl.isNotBlank()) {
            item(key = "source_url") {
                DetailSectionCard(
                    title = "来源链接",
                    icon = Icons.Rounded.Link,
                    trailingAction = {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = {
                                    onCopyText("来源链接", prompt.sourceUrl, "已复制来源链接")
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "复制链接",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { onOpenUrl(prompt.sourceUrl) },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "打开链接",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                ) {
                    Text(
                        text = prompt.sourceUrl,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onOpenUrl(prompt.sourceUrl) }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }

        // Notes Card
        if (prompt.notes.isNotBlank()) {
            item(key = "notes") {
                DetailSectionCard(
                    title = "笔记与备注",
                    icon = Icons.AutoMirrored.Rounded.Notes,
                    trailingAction = {
                        IconButton(
                            onClick = { onCopyText("备注", prompt.notes, "已复制备注") },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "复制备注",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                ) {
                    SelectionContainer {
                        Text(
                            text = prompt.notes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        // Timestamps Footer
        item(key = "timestamps") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "创建：${formatTimestamp(prompt.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "更新：${formatTimestamp(prompt.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailOriginalWorkflowCard(
    hasApiWorkflow: Boolean,
    hasUiWorkflow: Boolean,
    apiJsonSizeBytes: Long,
    uiJsonSizeBytes: Long,
    activeComfyServer: ComfyServerConfig?,
    isBusy: Boolean,
    onGenerateWithWorkflow: () -> Unit,
    onPushWorkflowToSidebar: () -> Unit,
    onOpenPreviewExport: () -> Unit,
) {
    DetailSectionCard(
        title = "原图自带工作流",
        icon = Icons.Rounded.AccountTree,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (hasApiWorkflow) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    val sizeHint = formatFileSize(apiJsonSizeBytes).let {
                        if (it.isNotEmpty()) " · $it" else ""
                    }
                    Text(
                        text = "API 工作流$sizeHint",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
            if (hasUiWorkflow) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    val sizeHint = formatFileSize(uiJsonSizeBytes).let {
                        if (it.isNotEmpty()) " · $it" else ""
                    }
                    Text(
                        text = "UI 工作流$sizeHint",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }

        Text(
            text = when {
                hasApiWorkflow && hasUiWorkflow ->
                    "已完整保存 API 执行图与 UI 界面图，可直接带入生图工作台，或推送至 ComfyUI 网页端侧边栏编辑。"
                hasApiWorkflow ->
                    "已保存 API 格式工作流，可在生图工作台自动加载并修补提示词、Seed 与画幅，或一键复刻运行。"
                else ->
                    "已保存 ComfyUI 界面工作流（UI JSON），支持推送至 ComfyUI 侧边栏打开或导出 .json 文件。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onGenerateWithWorkflow,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("用原工作流直接生图")
            }

            FilledTonalButton(
                onClick = onPushWorkflowToSidebar,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudUpload,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                val serverSuffix = activeComfyServer?.alias?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                Text(
                    text = "推送工作流到 ComfyUI 侧边栏$serverSuffix",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = onOpenPreviewExport,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("预览 / 复制 / 分享导出 .json")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailResourcesCard(
    resources: List<PromptResource>,
    activeComfyServer: ComfyServerConfig?,
    isBusy: Boolean,
    resolveTargetSubdir: (PromptResource) -> String,
    onPushDownload: (PromptResource) -> Unit,
    onCopyFileName: (String) -> Unit,
    onOpenDownloadUrl: (String) -> Unit,
) {
    val supportsRemoteDownload = activeComfyServer?.capabilities?.supportsColabDownloader == true

    DetailSectionCard(
        title = "关联底模 & LoRA 资源 (${resources.size})",
        icon = Icons.Rounded.Extension,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            resources.forEach { resource ->
                val targetSubdir = resolveTargetSubdir(resource)
                val copyTarget = resource.fileName.ifBlank { resource.name }
                val hasDownloadUrl = !resource.downloadUrl.isNullOrBlank()

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = resource.name.ifBlank { resource.fileName.ifBlank { "未命名资源" } },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (resource.weight != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                ) {
                                    Text(
                                        text = "权重 ${formatCleanFloat(resource.weight!!)}",
                                        style = AtelierPMonoTextStyle.copy(
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        ),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (resource.type.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                                ) {
                                    Text(
                                        text = resource.type,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = "models/$targetSubdir",
                                        style = AtelierPMonoTextStyle.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    )
                                }
                            }
                        }

                        if (resource.fileName.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = resource.fileName,
                                        style = AtelierPMonoTextStyle.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (supportsRemoteDownload && hasDownloadUrl) {
                                FilledTonalButton(
                                    onClick = { onPushDownload(resource) },
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("推送下载到 models/$targetSubdir")
                                }
                            }

                            if (copyTarget.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { onCopyFileName(copyTarget) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("复制文件名")
                                }
                            }

                            if (hasDownloadUrl) {
                                OutlinedButton(
                                    onClick = { onOpenDownloadUrl(resource.downloadUrl!!) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("浏览器打开下载链接")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowJsonPreviewDialog(
    promptTitle: String,
    promptId: String,
    workflowApiJson: String?,
    workflowUiJson: String?,
    onDismiss: () -> Unit,
    onCopyJson: (label: String, json: String) -> Unit,
    onShareJson: (fileName: String, json: String) -> Unit,
    onExportSafJson: (suggestedFileName: String, json: String) -> Unit,
) {
    val hasApi = !workflowApiJson.isNullOrBlank()
    val hasUi = !workflowUiJson.isNullOrBlank()
    var activeTab by remember(hasApi, hasUi) {
        mutableStateOf(if (hasApi) WorkflowJsonTab.API else WorkflowJsonTab.UI)
    }

    val activeJson = when (activeTab) {
        WorkflowJsonTab.API -> workflowApiJson.orEmpty()
        WorkflowJsonTab.UI -> workflowUiJson.orEmpty()
    }
    val activeLabel = when (activeTab) {
        WorkflowJsonTab.API -> "API 工作流"
        WorkflowJsonTab.UI -> "UI 工作流"
    }
    val suffixTag = when (activeTab) {
        WorkflowJsonTab.API -> "api"
        WorkflowJsonTab.UI -> "ui"
    }
    val suggestedFileName = remember(promptTitle, promptId, suffixTag) {
        val base = LibraryViewModel.buildSafeWorkflowFilename(promptTitle, promptId)
            .removeSuffix(".json")
        "${base}_${suffixTag}.json"
    }
    val isTruncated = activeJson.length > MAX_WORKFLOW_PREVIEW_CHARS
    val previewText = remember(activeJson) {
        if (activeJson.length > MAX_WORKFLOW_PREVIEW_CHARS) {
            activeJson.take(MAX_WORKFLOW_PREVIEW_CHARS) + "\n…（已截断预览，复制与导出将包含完整 JSON）"
        } else {
            activeJson
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text("工作流 JSON 预览与导出")
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (hasApi && hasUi) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = activeTab == WorkflowJsonTab.API,
                            onClick = { activeTab = WorkflowJsonTab.API },
                            label = { Text("API 工作流") },
                        )
                        FilterChip(
                            selected = activeTab == WorkflowJsonTab.UI,
                            onClick = { activeTab = WorkflowJsonTab.UI },
                            label = { Text("UI 工作流") },
                        )
                    }
                } else {
                    Text(
                        text = "当前格式：$activeLabel（${formatFileSize(activeJson.toByteArray(StandardCharsets.UTF_8).size.toLong())}）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 300.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = previewText,
                                style = AtelierPMonoTextStyle.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                            )
                        }
                    }
                }

                if (isTruncated) {
                    Text(
                        text = "完整大小 ${formatFileSize(activeJson.toByteArray(StandardCharsets.UTF_8).size.toLong())}，点击下方按钮可完整复制或导出。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilledTonalButton(
                        onClick = { onCopyJson(activeLabel, activeJson) },
                        enabled = activeJson.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("复制 JSON")
                    }
                    FilledTonalButton(
                        onClick = { onShareJson(suggestedFileName, activeJson) },
                        enabled = activeJson.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("系统分享 .json")
                    }
                    OutlinedButton(
                        onClick = { onExportSafJson(suggestedFileName, activeJson) },
                        enabled = activeJson.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("导出 .json 文件")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
private fun DetailGallerySection(
    images: List<PromptImage>,
    coverImageId: String?,
    privacyBlurEnabled: Boolean,
    hideNsfw: Boolean,
    hiddenNsfwImageCount: Int,
    onDisableHideNsfw: () -> Unit,
    onImageClick: (Int) -> Unit,
    onAddLocalImages: () -> Unit,
) {
    val context = LocalContext.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "参考图与成图 (${images.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            TextButton(onClick = onAddLocalImages) {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("添加图片")
            }
        }

        if (hideNsfw && hiddenNsfwImageCount > 0) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "安全模式已隐藏 $hiddenNsfwImageCount 张 NSFW 图片",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onDisableHideNsfw,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("显示")
                    }
                }
            }
        }

        if (images.isEmpty()) {
            Card(
                onClick = onAddLocalImages,
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = if (hiddenNsfwImageCount > 0) {
                            Icons.Rounded.Shield
                        } else {
                            Icons.Rounded.AddPhotoAlternate
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                    Column {
                        Text(
                            text = if (hiddenNsfwImageCount > 0) {
                                "暂无可显示的非 NSFW 图片"
                            } else {
                                "尚未关联任何图片"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = if (hiddenNsfwImageCount > 0) {
                                "已有 $hiddenNsfwImageCount 张 NSFW 图片被安全模式隐藏，关闭开关后即可查看，或继续添加本地图片。"
                            } else {
                                "点击从相册添加本地参考图，或通过上方「去生图」自动归档成图。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(
                    items = images,
                    key = { _, img -> img.id },
                ) { index, image ->
                    val isCover = image.id == coverImageId
                    Card(
                        onClick = { onImageClick(index) },
                        shape = MaterialTheme.shapes.medium,
                        border = if (isCover) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        },
                        modifier = Modifier
                            .width(156.dp)
                            .height(206.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(File(image.localPath))
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "图库图片 ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (privacyBlurEnabled) Modifier.blur(20.dp) else Modifier),
                            )

                            if (privacyBlurEnabled) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.4f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VisibilityOff,
                                        contentDescription = "隐私模糊",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }

                            if (!hideNsfw && image.isNsfw) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp),
                                ) {
                                    Text(
                                        text = "NSFW",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            if (isCover) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = "封面",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                            }

                            if (image.width > 0 && image.height > 0) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color.Black.copy(alpha = 0.62f),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(8.dp),
                                ) {
                                    Text(
                                        text = "${image.width}×${image.height}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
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

@Composable
private fun DetailPromptTextCard(
    title: String,
    subtitle: String,
    text: String,
    emptyPlaceholder: String,
    accentColor: Color,
    onCopy: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accentColor),
                    )
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (text.isNotBlank()) {
                    TextButton(
                        onClick = onCopy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("复制")
                    }
                }
            }

            if (text.isBlank()) {
                Text(
                    text = emptyPlaceholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = text,
                            style = AtelierPMonoTextStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailParamsCard(
    prompt: PromptEntry,
    onCopySeed: (String) -> Unit,
    onCopyFullBlock: () -> Unit,
) {
    val hasAnyParams = prompt.baseModel.isNotBlank() ||
        prompt.seed.isNotBlank() ||
        prompt.steps != null ||
        prompt.cfg != null ||
        prompt.sampler.isNotBlank() ||
        prompt.scheduler.isNotBlank() ||
        (prompt.width != null && prompt.height != null) ||
        prompt.loras.isNotEmpty()

    DetailSectionCard(
        title = "生成参数",
        icon = Icons.Rounded.Tune,
        trailingAction = {
            TextButton(
                onClick = onCopyFullBlock,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("复制参数块")
            }
        },
    ) {
        if (!hasAnyParams) {
            Text(
                text = "尚未记录底模、采样或尺寸参数，可点击右上角编辑补充。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@DetailSectionCard
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (prompt.baseModel.isNotBlank()) {
                ParamTile(
                    label = "底模 Base Model",
                    value = prompt.baseModel,
                    mono = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (prompt.seed.isNotBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "种子 Seed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SelectionContainer {
                                Text(
                                    text = prompt.seed,
                                    style = AtelierPMonoTextStyle.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                        IconButton(
                            onClick = { onCopySeed(prompt.seed) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "复制 Seed",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            val gridItems = buildList {
                prompt.steps?.let { add("步数 Steps" to it.toString()) }
                prompt.cfg?.let { add("引导系数 CFG" to formatCleanNumber(it)) }
                if (prompt.sampler.isNotBlank()) add("采样器 Sampler" to prompt.sampler)
                if (prompt.scheduler.isNotBlank()) add("调度器 Scheduler" to prompt.scheduler)
                if (prompt.width != null && prompt.height != null) {
                    add("分辨率 Size" to "${prompt.width} × ${prompt.height}")
                }
            }

            gridItems.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { (label, value) ->
                        ParamTile(
                            label = label,
                            value = value,
                            mono = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (prompt.loras.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "LoRA (${prompt.loras.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        prompt.loras.forEach { lora ->
                            LoraBadgeChip(lora = lora)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParamTile(
    label: String,
    value: String,
    mono: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = if (mono) {
                    AtelierPMonoTextStyle.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                    )
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LoraBadgeChip(lora: LoraSpec) {
    val weightLabel = if (lora.strengthModel == lora.strengthClip) {
        formatCleanFloat(lora.strengthModel)
    } else {
        "M:${formatCleanFloat(lora.strengthModel)} / C:${formatCleanFloat(lora.strengthClip)}"
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = lora.name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
            ) {
                Text(
                    text = weightLabel,
                    style = AtelierPMonoTextStyle.copy(
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun DetailSectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                trailingAction?.invoke()
            }
            content()
        }
    }
}

private fun writeShareableJsonFile(
    context: Context,
    fileName: String,
    jsonContent: String,
): Result<Uri> = runCatching {
    val shareDir = File(context.cacheDir, "share_cache").apply { mkdirs() }
    val safeName = if (fileName.endsWith(".json", ignoreCase = true)) fileName else "$fileName.json"
    val outFile = File(shareDir, safeName)
    outFile.writeText(jsonContent, StandardCharsets.UTF_8)
    val authority = "${context.packageName}.fileprovider"
    FileProvider.getUriForFile(context, authority, outFile)
}

private fun launchJsonShareChooser(
    context: Context,
    jsonUri: Uri,
    title: String,
): Boolean = runCatching {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, jsonUri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        clipData = ClipData.newRawUri("AtelierP 工作流 JSON", jsonUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(shareIntent, "分享工作流 JSON").apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(chooser)
}.isSuccess
