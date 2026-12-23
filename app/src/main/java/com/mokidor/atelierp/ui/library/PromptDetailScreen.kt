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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ControlPointDuplicate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mokidor.atelierp.domain.comfyui.ComfyDependencyComparator
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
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

private const val MAX_WORKFLOW_PREVIEW_CHARS = 16_384

private val StatusInstalledGreen = Color(0xFF10B981)
private val StatusQueuedBlue = Color(0xFF3B82F6)
private val StatusMissingAmber = Color(0xFFF59E0B)

private val DEPENDENCY_SUBDIR_ORDER = listOf(
    "checkpoints",
    "diffusion_models",
    "text_encoders",
    "vae",
    "loras",
    "controlnet",
    "upscale_models",
    "clip_vision",
    "embeddings",
    "hypernetworks",
)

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
    val dependencySyncState by viewModel.dependencySyncState.collectAsStateWithLifecycle()

    val detailFlow = remember(promptId, viewModel) {
        viewModel.observePromptDetail(promptId).map { DetailLoadState.Loaded(it) }
    }
    val loadState by detailFlow.collectAsStateWithLifecycle(initialValue = DetailLoadState.Loading)

    var moreMenuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showClearWorkflowConfirm by remember { mutableStateOf(false) }
    var showWorkflowPreviewDialog by remember { mutableStateOf(false) }
    var pendingSafExportJson by remember { mutableStateOf<String?>(null) }
    var pendingManualUrlItem by remember { mutableStateOf<DependencyCheckItem?>(null) }
    var pendingRemoveResource by remember { mutableStateOf<PromptResource?>(null) }
    var pendingDeleteThumbnailImage by remember { mutableStateOf<PromptImage?>(null) }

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

    val isNsfwHidden = hideNsfw && prompt?.isNsfw == true

    val hasWorkflowOrResources = prompt != null && (
        !prompt.workflowApiJson.isNullOrBlank() ||
            !prompt.workflowUiJson.isNullOrBlank() ||
            prompt.resources.isNotEmpty()
        )

    LaunchedEffect(
        prompt?.id,
        hasWorkflowOrResources,
        isNsfwHidden,
        prompt?.workflowApiJson,
        prompt?.workflowUiJson,
        activeComfyServer?.id,
    ) {
        val current = prompt ?: return@LaunchedEffect
        if (hasWorkflowOrResources && !isNsfwHidden) {
            viewModel.inspectPromptDependencies(current)
        }
    }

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
                    if (isNsfwHidden) {
                        Text(
                            text = "隐私内容已隐藏",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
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
                    }
                },
                actions = {
                    if (prompt != null && !isNsfwHidden) {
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
                } else if (isNsfwHidden) {
                    NsfwHiddenPromptShield(
                        onDisableHideNsfw = { viewModel.setHideNsfw(false) },
                        onNavigateBack = onNavigateBack,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                    )
                } else {
                    val activeDependencyState = if (dependencySyncState.promptId == prompt.id) {
                        dependencySyncState
                    } else {
                        PromptDependencyUiState(promptId = prompt.id)
                    }
                    PromptDetailContent(
                        promptWithImages = promptWithImages,
                        activeComfyServer = activeComfyServer,
                        dependencyState = activeDependencyState,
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
                        onRequestDeleteWorkflow = { showClearWorkflowConfirm = true },
                        onRefreshDependencies = { viewModel.inspectPromptDependencies(prompt) },
                        onSyncAllMissingDependencies = {
                            viewModel.syncAllMissingDependencies(prompt.id)
                        },
                        onPushResourceDownload = { resource ->
                            viewModel.pushResourceRemoteDownload(resource)
                        },
                        onRequestManualUrl = { item -> pendingManualUrlItem = item },
                        onRequestRemoveResource = { resource -> pendingRemoveResource = resource },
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
                        onRequestDeleteImage = { image -> pendingDeleteThumbnailImage = image },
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

    if (showDeleteConfirm && prompt != null && !isNsfwHidden) {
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

    if (showClearWorkflowConfirm && prompt != null && !isNsfwHidden) {
        ClearWorkflowConfirmDialog(
            onDismiss = { showClearWorkflowConfirm = false },
            onConfirm = { clearResources ->
                showClearWorkflowConfirm = false
                viewModel.clearPromptWorkflow(
                    promptId = prompt.id,
                    clearResources = clearResources,
                )
            },
        )
    }

    pendingManualUrlItem?.let { item ->
        if (prompt != null && !isNsfwHidden) {
            ManualDependencyUrlDialog(
                item = item,
                onDismiss = { pendingManualUrlItem = null },
                onConfirm = { manualUrl ->
                    pendingManualUrlItem = null
                    viewModel.pushManualDependencyUrl(
                        promptId = prompt.id,
                        resource = item.resource,
                        manualUrl = manualUrl,
                        targetSubdir = item.subdir,
                    )
                },
            )
        }
    }

    pendingRemoveResource?.let { target ->
        if (prompt != null && !isNsfwHidden) {
            val label = target.fileName.ifBlank { target.name.ifBlank { "该依赖项" } }
            AlertDialog(
                onDismissRequest = { pendingRemoveResource = null },
                title = { Text("移除此依赖？") },
                text = {
                    Text("将从当前提示词的依赖清单中移除「$label」（不会删除 ComfyUI 服务器上的已安装模型）。")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingRemoveResource = null
                            viewModel.removePromptResource(prompt.id, target)
                        },
                    ) {
                        Text(
                            text = "确认移除",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRemoveResource = null }) {
                        Text("取消")
                    }
                },
            )
        }
    }

    pendingDeleteThumbnailImage?.let { targetImage ->
        if (!isNsfwHidden) {
            AlertDialog(
                onDismissRequest = { pendingDeleteThumbnailImage = null },
                title = { Text("删除这张图片？") },
                text = { Text("图片将从当前提示词的本地图库中永久移除，封面图与 NSFW 状态会自动更新。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingDeleteThumbnailImage = null
                            viewModel.deleteImage(targetImage)
                        },
                    ) {
                        Text(
                            text = "确认删除",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteThumbnailImage = null }) {
                        Text("取消")
                    }
                },
            )
        }
    }

    if (showWorkflowPreviewDialog && prompt != null && !isNsfwHidden) {
        WorkflowJsonPreviewDialog(
            promptTitle = prompt.title,
            promptId = prompt.id,
            workflowApiJson = prompt.workflowApiJson,
            workflowUiJson = prompt.workflowUiJson,
            onDismiss = { showWorkflowPreviewDialog = false },
            onCopyJson = { label, json ->
                val copied = runCatching {
                    copyTextToClipboard(context, label, json)
                }.isSuccess
                if (copied) {
                    viewModel.showMessage("已复制 $label JSON")
                } else {
                    viewModel.showMessage("工作流过大无法直接写入剪贴板，请使用导出或系统分享 .json")
                }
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
    dependencyState: PromptDependencyUiState,
    isBusy: Boolean,
    privacyBlurEnabled: Boolean,
    hideNsfw: Boolean,
    hiddenNsfwImageCount: Int,
    onDisableHideNsfw: () -> Unit,
    resolveTargetSubdir: (PromptResource) -> String,
    onGenerateTxt2Img: () -> Unit,
    onPushWorkflowToSidebar: () -> Unit,
    onOpenWorkflowPreview: () -> Unit,
    onRequestDeleteWorkflow: () -> Unit,
    onRefreshDependencies: () -> Unit,
    onSyncAllMissingDependencies: () -> Unit,
    onPushResourceDownload: (PromptResource) -> Unit,
    onRequestManualUrl: (DependencyCheckItem) -> Unit,
    onRequestRemoveResource: (PromptResource) -> Unit,
    onCopyFullBlock: () -> Unit,
    onClone: () -> Unit,
    onAddLocalImages: () -> Unit,
    onOpenLightbox: (Int) -> Unit,
    onRequestDeleteImage: (PromptImage) -> Unit,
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
    val hasDependenciesSection = hasAnyWorkflow ||
        prompt.resources.isNotEmpty() ||
        (dependencyState.summary?.totalCount ?: 0) > 0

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
                onRequestDeleteImage = onRequestDeleteImage,
            )
        }

        // Embedded Original ComfyUI Workflow Card
        if (hasAnyWorkflow) {
            item(key = "original_workflow") {
                val apiJsonSizeBytes = remember(prompt.workflowApiJson) {
                    prompt.workflowApiJson?.toByteArray(StandardCharsets.UTF_8)?.size?.toLong() ?: 0L
                }
                val uiJsonSizeBytes = remember(prompt.workflowUiJson) {
                    prompt.workflowUiJson?.toByteArray(StandardCharsets.UTF_8)?.size?.toLong() ?: 0L
                }
                DetailOriginalWorkflowCard(
                    hasApiWorkflow = hasApiWorkflow,
                    hasUiWorkflow = hasUiWorkflow,
                    apiJsonSizeBytes = apiJsonSizeBytes,
                    uiJsonSizeBytes = uiJsonSizeBytes,
                    activeComfyServer = activeComfyServer,
                    isBusy = isBusy,
                    onGenerateWithWorkflow = onGenerateTxt2Img,
                    onPushWorkflowToSidebar = onPushWorkflowToSidebar,
                    onOpenPreviewExport = onOpenWorkflowPreview,
                    onRequestDeleteWorkflow = onRequestDeleteWorkflow,
                )
            }
        }

        // Full Workflow Dependencies Section
        if (hasDependenciesSection) {
            item(key = "workflow_dependencies") {
                DetailWorkflowDependenciesCard(
                    resources = prompt.resources,
                    dependencyState = dependencyState,
                    activeComfyServer = activeComfyServer,
                    isBusy = isBusy,
                    resolveTargetSubdir = resolveTargetSubdir,
                    onRefreshInspect = onRefreshDependencies,
                    onSyncAllMissing = onSyncAllMissingDependencies,
                    onPushDownload = onPushResourceDownload,
                    onRequestManualUrl = onRequestManualUrl,
                    onRequestRemoveResource = onRequestRemoveResource,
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
    onRequestDeleteWorkflow: () -> Unit,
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
            if (hasApiWorkflow) {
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
            } else if (hasUiWorkflow) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "当前仅含 UI 工作流（支持推送到 ComfyUI 侧边栏或导出 .json）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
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

            OutlinedButton(
                onClick = onRequestDeleteWorkflow,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("仅删除附带工作流")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailWorkflowDependenciesCard(
    resources: List<PromptResource>,
    dependencyState: PromptDependencyUiState,
    activeComfyServer: ComfyServerConfig?,
    isBusy: Boolean,
    resolveTargetSubdir: (PromptResource) -> String,
    onRefreshInspect: () -> Unit,
    onSyncAllMissing: () -> Unit,
    onPushDownload: (PromptResource) -> Unit,
    onRequestManualUrl: (DependencyCheckItem) -> Unit,
    onRequestRemoveResource: (PromptResource) -> Unit,
    onCopyFileName: (String) -> Unit,
    onOpenDownloadUrl: (String) -> Unit,
) {
    val supportsRemoteDownload = activeComfyServer?.capabilities?.supportsColabDownloader == true
    val summary = dependencyState.summary

    val displayItems = remember(summary, resources) {
        val rawItems = summary?.allItems ?: resources.map { resource ->
            val subdir = ComfyDependencyComparator.resolveSubdir(resource)
            val displayTypeZh = ModelDirMapper.displayTypeZh(
                type = resource.type,
                suggestedSubdir = subdir,
            )
            val status = if (!resource.downloadUrl.isNullOrBlank()) {
                DependencyInstallStatus.MISSING_WITH_URL
            } else {
                DependencyInstallStatus.UNRESOLVED
            }
            DependencyCheckItem(
                resource = resource,
                subdir = subdir,
                displayTypeZh = displayTypeZh,
                status = status,
            )
        }
        rawItems.sortedBy { item ->
            val canonical = ModelDirMapper.normalizeSubdir(item.subdir) ?: item.subdir
            val idx = DEPENDENCY_SUBDIR_ORDER.indexOf(canonical)
            if (idx >= 0) idx else Int.MAX_VALUE
        }
    }

    val titleCountSuffix = if (displayItems.isNotEmpty()) " (${displayItems.size})" else ""

    DetailSectionCard(
        title = "工作流依赖$titleCountSuffix",
        icon = Icons.Rounded.Extension,
        trailingAction = {
            IconButton(
                onClick = onRefreshInspect,
                enabled = !dependencyState.isInspecting && !dependencyState.isSyncing,
                modifier = Modifier.size(34.dp),
            ) {
                if (dependencyState.isInspecting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "重新检测依赖状态",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
    ) {
        // Prominent One-Click Inspect & Download CTA
        Button(
            onClick = onSyncAllMissing,
            enabled = !dependencyState.isSyncing && !isBusy,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (dependencyState.isSyncing) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("正在检测并下载缺失依赖…")
            } else {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("一键检测并下载全部缺失模型/编码器")
            }
        }

        // Live status overview chips when summary is available
        if (summary != null && summary.totalCount > 0) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (summary.alreadyInstalled.isNotEmpty()) {
                    DependencyStatusSummaryPill(
                        label = "已安装 ${summary.alreadyInstalled.size}",
                        color = StatusInstalledGreen,
                    )
                }
                if (summary.alreadyQueued.isNotEmpty()) {
                    DependencyStatusSummaryPill(
                        label = "下载中 ${summary.alreadyQueued.size}",
                        color = StatusQueuedBlue,
                    )
                }
                if (summary.triggered.isNotEmpty()) {
                    DependencyStatusSummaryPill(
                        label = "缺失 ${summary.triggered.size}",
                        color = StatusMissingAmber,
                    )
                }
                if (summary.failedToTrigger.isNotEmpty()) {
                    DependencyStatusSummaryPill(
                        label = "提交失败 ${summary.failedToTrigger.size}（可重试）",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (summary.unresolved.isNotEmpty()) {
                    DependencyStatusSummaryPill(
                        label = "未知来源 ${summary.unresolved.size}",
                        color = StatusMissingAmber,
                        outlinedOnly = true,
                    )
                }
            }
        }

        val hasSubmitFailure = !dependencyState.errorMessage.isNullOrBlank() ||
            (summary?.failedToTrigger?.isNotEmpty() == true)
        val infoBanner = dependencyState.errorMessage?.takeIf { it.isNotBlank() }
            ?: summary?.skippedReason?.takeIf { it.isNotBlank() }
            ?: summary?.failedToTrigger?.takeIf { it.isNotEmpty() }?.let {
                "${it.size} 个缺失依赖提交下载失败，请检查服务器日志后重试"
            }
        if (infoBanner != null) {
            val bannerAccent = if (hasSubmitFailure) {
                MaterialTheme.colorScheme.error
            } else {
                StatusMissingAmber
            }
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (hasSubmitFailure) {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = BorderStroke(1.dp, bannerAccent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = bannerAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = infoBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasSubmitFailure) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }

        if (dependencyState.isInspecting && displayItems.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "正在对照 ComfyUI 已安装模型与下载队列检测工作流依赖…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (displayItems.isEmpty()) {
            Text(
                text = "未在该工作流中检测到外部模型或编码器依赖。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val failedToTriggerItems = summary?.failedToTrigger.orEmpty()
                displayItems.forEach { item ->
                    val resource = item.resource
                    val displaySubdir = item.subdir.ifBlank { resolveTargetSubdir(resource) }
                    val resolvedPushDir = resolveTargetSubdir(resource)
                    val typeBadgeZh = item.displayTypeZh.ifBlank {
                        ModelDirMapper.displayTypeZh(
                            type = resource.type,
                            suggestedSubdir = displaySubdir,
                        )
                    }
                    val copyTarget = resource.fileName.ifBlank { resource.name }
                    val hasDownloadUrl = !resource.downloadUrl.isNullOrBlank()
                    val isFailedToTrigger = item in failedToTriggerItems
                    val effectiveStatus = if (isFailedToTrigger) {
                        DependencyInstallStatus.MISSING_WITH_URL
                    } else {
                        item.status
                    }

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
                                    text = resource.name.ifBlank {
                                        resource.fileName.ifBlank { "未命名依赖" }
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (resource.weight != null) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                        ) {
                                            Text(
                                                text = "权重 ${formatCleanFloat(resource.weight!!)}",
                                                style = AtelierPMonoTextStyle.copy(
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                ),
                                                modifier = Modifier.padding(
                                                    horizontal = 6.dp,
                                                    vertical = 2.dp,
                                                ),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onRequestRemoveResource(resource) },
                                        enabled = !isBusy,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "移除此依赖",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                // Chinese type badge via ModelDirMapper.displayTypeZh
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                ) {
                                    Text(
                                        text = typeBadgeZh,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }

                                // Real-time ComfyUI status chip
                                DependencyStatusChip(status = effectiveStatus)

                                // Target ComfyUI models/<subdir> badge
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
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
                                            text = "models/$displaySubdir",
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

                            val matchedName = item.matchedInstalledName?.trim().orEmpty()
                            if (effectiveStatus == DependencyInstallStatus.INSTALLED &&
                                matchedName.isNotEmpty() &&
                                !matchedName.equals(resource.fileName.trim(), ignoreCase = true)
                            ) {
                                Text(
                                    text = "服务器已匹配：$matchedName",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusInstalledGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (effectiveStatus == DependencyInstallStatus.UNRESOLVED) {
                                    FilledTonalButton(
                                        onClick = { onRequestManualUrl(item) },
                                        enabled = !isBusy && !dependencyState.isSyncing,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Link,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("手动粘贴下载链接")
                                    }
                                } else if (effectiveStatus == DependencyInstallStatus.MISSING_WITH_URL &&
                                    supportsRemoteDownload &&
                                    hasDownloadUrl
                                ) {
                                    FilledTonalButton(
                                        onClick = { onPushDownload(resource) },
                                        enabled = !isBusy && !dependencyState.isSyncing,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            if (isFailedToTrigger) {
                                                "重新推送下载到 models/$resolvedPushDir"
                                            } else {
                                                "推送下载到 models/$resolvedPushDir"
                                            },
                                        )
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
}

@Composable
private fun DependencyStatusChip(status: DependencyInstallStatus) {
    val label = when (status) {
        DependencyInstallStatus.INSTALLED -> "已安装"
        DependencyInstallStatus.QUEUED -> "下载中"
        DependencyInstallStatus.MISSING_WITH_URL -> "缺失"
        DependencyInstallStatus.UNRESOLVED -> "未知来源"
    }
    val tint = when (status) {
        DependencyInstallStatus.INSTALLED -> StatusInstalledGreen
        DependencyInstallStatus.QUEUED -> StatusQueuedBlue
        DependencyInstallStatus.MISSING_WITH_URL -> StatusMissingAmber
        DependencyInstallStatus.UNRESOLVED -> StatusMissingAmber
    }
    val icon = when (status) {
        DependencyInstallStatus.INSTALLED -> Icons.Rounded.CheckCircle
        DependencyInstallStatus.QUEUED -> Icons.Rounded.Downloading
        DependencyInstallStatus.MISSING_WITH_URL -> Icons.Rounded.WarningAmber
        DependencyInstallStatus.UNRESOLVED -> Icons.AutoMirrored.Rounded.HelpOutline
    }
    val isOutlinedOnly = status == DependencyInstallStatus.UNRESOLVED
    val containerColor = if (isOutlinedOnly) Color.Transparent else tint.copy(alpha = 0.14f)
    val borderColor = if (isOutlinedOnly) tint.copy(alpha = 0.78f) else tint.copy(alpha = 0.45f)

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = tint,
            )
        }
    }
}

@Composable
private fun DependencyStatusSummaryPill(
    label: String,
    color: Color,
    outlinedOnly: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (outlinedOnly) Color.Transparent else color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = if (outlinedOnly) 0.72f else 0.4f)),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ClearWorkflowConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: (clearResources: Boolean) -> Unit,
) {
    var clearResources by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("仅删除附带工作流？") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "将移除该提示词附带的 ComfyUI API/UI 工作流 JSON，提示词正文、参数及本地图片将完整保留。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable { clearResources = !clearResources }
                        .padding(vertical = 2.dp),
                ) {
                    Checkbox(
                        checked = clearResources,
                        onCheckedChange = { clearResources = it },
                    )
                    Text(
                        text = "同时清空工作流依赖清单",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(clearResources) }) {
                Text(
                    text = "确认删除",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun ManualDependencyUrlDialog(
    item: DependencyCheckItem,
    onDismiss: () -> Unit,
    onConfirm: (manualUrl: String) -> Unit,
) {
    val context = LocalContext.current
    var urlInput by remember(item) { mutableStateOf(item.resource.downloadUrl.orEmpty()) }
    val trimmed = urlInput.trim()
    val isValidUrl = trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    val displayName = item.resource.fileName.ifBlank { item.resource.name.ifBlank { "未知模型" } }
    val typeBadgeZh = item.displayTypeZh.ifBlank {
        ModelDirMapper.displayTypeZh(item.resource.type, item.subdir)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动粘贴下载链接") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = displayName,
                            style = AtelierPMonoTextStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = typeBadgeZh,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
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
                                        text = "models/${item.subdir}",
                                        style = AtelierPMonoTextStyle.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("模型下载直链 URL") },
                    placeholder = {
                        Text(
                            text = "例如 https://your-host.example/model.safetensors",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clip = readTextFromClipboard(context)?.trim().orEmpty()
                                if (clip.isNotEmpty()) {
                                    urlInput = clip
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "粘贴剪贴板链接",
                            )
                        }
                    },
                    isError = trimmed.isNotEmpty() && !isValidUrl,
                    supportingText = if (trimmed.isNotEmpty() && !isValidUrl) {
                        { Text("请输入以 http:// 或 https:// 开头的下载链接") }
                    } else {
                        { Text("推送后将自动保存到 models/${item.subdir} 并记住该链接") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmed) },
                enabled = isValidUrl,
            ) {
                Text("推送下载")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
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
    val activeJsonSizeBytes = remember(activeJson) {
        activeJson.toByteArray(StandardCharsets.UTF_8).size.toLong()
    }
    val isTruncated = activeJson.length > MAX_WORKFLOW_PREVIEW_CHARS
    val previewText = remember(activeJson) {
        if (activeJson.length > MAX_WORKFLOW_PREVIEW_CHARS) {
            activeJson.take(MAX_WORKFLOW_PREVIEW_CHARS) + "\n…（已截断预览，复制与导出将包含完整 JSON）"
        } else {
            activeJson
        }
    }
    val previewScrollState = rememberScrollState()
    LaunchedEffect(activeTab) {
        previewScrollState.scrollTo(0)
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
                }
                Text(
                    text = "当前格式：$activeLabel（${formatFileSize(activeJsonSizeBytes)}）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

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
                            .verticalScroll(previewScrollState)
                            .padding(10.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = previewText,
                                softWrap = true,
                                style = AtelierPMonoTextStyle.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (isTruncated) {
                    Text(
                        text = "为防止大图卡顿仅预览前 16 KB，复制或导出将保存完整 JSON",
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
    onRequestDeleteImage: (PromptImage) -> Unit,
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

                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.62f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { onRequestDeleteImage(image) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除此图片",
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp),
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

@Composable
private fun NsfwHiddenPromptShield(
    onDisableHideNsfw: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(60.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Text(
                    text = "此条目已标记为 NSFW，当前已隐藏",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "全局 NSFW 隐藏模式已开启，标题、提示词正文、工作流、依赖清单与图库内容均已隐藏保护。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onDisableHideNsfw,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("关闭 NSFW 隐藏模式查看")
                    }
                    OutlinedButton(
                        onClick = onNavigateBack,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("返回")
                    }
                }
            }
        }
    }
}

private fun writeShareableJsonFile(
    context: Context,
    fileName: String,
    jsonContent: String,
): Result<Uri> = runCatching {
    val shareDir = File(context.cacheDir, "share_cache").apply { mkdirs() }
    pruneShareCacheDir(shareDir)
    val leafName = fileName.substringAfterLast('/').substringAfterLast('\\')
    val safeName = if (leafName.endsWith(".json", ignoreCase = true)) leafName else "$leafName.json"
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
