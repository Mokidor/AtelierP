package com.mokidor.atelierp.ui.studio

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
import com.mokidor.atelierp.domain.model.GenerationJobState
import com.mokidor.atelierp.domain.model.GenerationJobStatus
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import com.mokidor.atelierp.ui.theme.StudioSuccessDark
import com.mokidor.atelierp.ui.theme.StudioSuccessLight
import com.mokidor.atelierp.ui.theme.StudioWarningDark
import com.mokidor.atelierp.ui.theme.StudioWarningLight
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private const val SAFE_INLINE_JSON_EDITOR_CHARS = 16_384

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    onOpenServerSettings: () -> Unit,
    onOpenPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showPromptPickerSheet by rememberSaveable { mutableStateOf(false) }
    var showPromptImagePickerSheet by rememberSaveable { mutableStateOf(false) }
    var showAddLoraDialog by rememberSaveable { mutableStateOf(false) }
    var editingTemplate by remember { mutableStateOf<WorkflowTemplate?>(null) }
    var showTemplateEditorDialog by rememberSaveable { mutableStateOf(false) }
    var manualPushDependency by remember { mutableStateOf<DependencyCheckItem?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.importReferenceImageFromUri(uri.toString())
        }
    }

    LaunchedEffect(state.statusNotice) {
        val notice = state.statusNotice
        if (!notice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(notice)
            viewModel.dismissStatusNotice()
        }
    }

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val successColor = if (isDarkTheme) StudioSuccessDark else StudioSuccessLight
    val warningColor = if (isDarkTheme) StudioWarningDark else StudioWarningLight
    val infoColor = if (isDarkTheme) Color(0xFF60A5FA) else Color(0xFF2563EB)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            StudioTopBar(
                servers = state.servers,
                activeServer = state.activeServer,
                isLoadingResources = state.isLoadingResources,
                onSelectServer = viewModel::selectServer,
                onRefreshResources = viewModel::refreshResources,
                onOpenConsole = viewModel::openConsole,
                onOpenServerSettings = onOpenServerSettings,
            )
        },
        bottomBar = {
            StickyGenerateBar(
                state = state,
                onGenerate = viewModel::submitGeneration,
                onInterrupt = viewModel::interruptActiveJob,
                onOpenServerSettings = onOpenServerSettings,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Empty server onboarding banner
            if (state.activeServer == null) {
                item(key = "no_server_empty_state") {
                    EmptyServerCard(onOpenServerSettings = onOpenServerSettings)
                }
            }

            // Workbench error banner (400 node_errors, 401/403, 502, weak network, validation)
            val workbenchError = state.workbenchError?.takeIf { it.isNotBlank() }
            if (workbenchError != null) {
                item(key = "workbench_error") {
                    StudioErrorBanner(
                        title = "生成工作台提示",
                        message = workbenchError,
                        onDismiss = viewModel::dismissWorkbenchError,
                    )
                }
            }

            // Resource loading error banner
            val resourceError = state.resourceError?.takeIf { it.isNotBlank() }
            if (resourceError != null) {
                item(key = "resource_error") {
                    StudioErrorBanner(
                        title = "服务器模型资源拉取失败",
                        message = resourceError,
                        actionLabel = "重新拉取",
                        onAction = viewModel::refreshResources,
                        onDismiss = viewModel::dismissResourceError,
                    )
                }
            }

            // Live generation progress card
            if (state.jobState.status != GenerationJobStatus.IDLE) {
                item(key = "live_job_progress") {
                    LiveGenerationProgressCard(
                        jobState = state.jobState,
                        boundPromptId = state.boundPromptId,
                        isJobActive = state.isJobActive,
                        hideGeneratedPreview = state.hideNsfw && (state.markOutputNsfw || state.boundPromptIsNsfw),
                        successColor = successColor,
                        warningColor = warningColor,
                        onInterrupt = viewModel::interruptActiveJob,
                        onApplySeed = viewModel::applySeedFromLastJob,
                        onOpenPrompt = onOpenPrompt,
                    )
                }
            }

            // Bound prompt banner
            val displayBoundPromptTitle = if (state.hideNsfw && state.boundPromptIsNsfw) {
                "已绑定隐私条目（NSFW 隐藏模式）"
            } else {
                state.boundPromptTitle
            }
            item(key = "bound_prompt_banner") {
                BoundPromptBanner(
                    promptId = state.boundPromptId,
                    promptTitle = displayBoundPromptTitle,
                    imageCount = state.boundPromptImages.size,
                    hasOriginalWorkflow = state.hasOriginalPromptWorkflow,
                    matchedLoraCount = state.matchedLoraCount,
                    totalPromptLoraCount = state.totalPromptLoraCount,
                    hasServerLoraList = state.resources.loras.isNotEmpty(),
                    successColor = successColor,
                    onOpenPrompt = onOpenPrompt,
                    onPickPrompt = { showPromptPickerSheet = true },
                    onUnbindPrompt = viewModel::unbindPrompt,
                )
            }

            // Live workflow dependency status card (right below BoundPromptBanner)
            val dependencySummary = state.dependencySummary
            val showDependencyCard = dependencySummary != null && dependencySummary.totalCount > 0
            if (dependencySummary != null && dependencySummary.totalCount > 0) {
                item(key = "workflow_dependency_status") {
                    WorkflowDependencyStatusCard(
                        summary = dependencySummary,
                        isInspecting = state.isInspectingDependencies,
                        isSyncing = state.isSyncingDependencies,
                        hasActiveServer = state.activeServer != null,
                        supportsColabDownloader = state.activeServer?.capabilities?.supportsColabDownloader == true,
                        successColor = successColor,
                        warningColor = warningColor,
                        infoColor = infoColor,
                        onRefresh = viewModel::inspectBoundPromptDependencies,
                        onSyncAllMissing = viewModel::syncAllMissingDependencies,
                        onRequestManualPush = { item -> manualPushDependency = item },
                        onCopyFileName = { fileName ->
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("dependency_filename", fileName))
                            viewModel.showStatusNotice("已复制文件名：$fileName")
                        },
                        onOpenExternalUrl = { url ->
                            val opened = runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }.isSuccess
                            if (!opened) {
                                viewModel.showStatusNotice("无法打开外部浏览器链接")
                            }
                        },
                    )
                }
            }

            // Missing LoRAs warning & one-click download banner (fallback when no full dependency summary is active)
            if (!showDependencyCard && state.missingLoraResources.isNotEmpty() && state.resources.loras.isNotEmpty()) {
                item(key = "missing_loras_banner") {
                    MissingLorasWarningBanner(
                        missingResources = state.missingLoraResources,
                        supportsColabDownloader = state.activeServer?.capabilities?.supportsColabDownloader == true,
                        isPushing = state.isPushingMissingLoras,
                        warningColor = warningColor,
                        onPushDownload = viewModel::pushMissingLorasDownload,
                        onCopyFileNames = { namesText ->
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("missing_loras", namesText))
                            viewModel.showStatusNotice("已复制 ${state.missingLoraResources.size} 个缺失 LoRA 文件名")
                        },
                        onOpenExternalUrl = { url ->
                            val opened = runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }.isSuccess
                            if (!opened) {
                                viewModel.showStatusNotice("无法打开外部浏览器链接")
                            }
                        },
                    )
                }
            }

            // 5-Mode selector strip
            item(key = "mode_selector") {
                ModeSelectorSection(
                    selectedMode = state.mode,
                    onSelectMode = viewModel::selectMode,
                )
            }

            // Mode-specific Model / CLIP / VAE / Template card
            item(key = "model_pipeline_card") {
                ModelPipelineCard(
                    state = state,
                    successColor = successColor,
                    onRefreshResources = viewModel::refreshResources,
                    onUpdateUnet = viewModel::updateUnetName,
                    onUpdateCheckpoint = viewModel::updateCheckpointName,
                    onUpdateClip1 = viewModel::updateClipName1,
                    onUpdateClip2 = viewModel::updateClipName2,
                    onUpdateGenericDualClip = viewModel::updateGenericUseDualClip,
                    onUpdateClipType = viewModel::updateClipType,
                    onUpdateVae = viewModel::updateVaeName,
                    onUpdateClipSkip = viewModel::updateClipSkip,
                    onUpdateShiftEnabled = viewModel::updateShiftEnabled,
                    onUpdateShiftValue = viewModel::updateShiftValue,
                    onUpdateGuidanceEnabled = viewModel::updateGuidanceEnabled,
                    onUpdateGuidanceValue = viewModel::updateGuidanceValue,
                    onUpdateGenericUseNegative = viewModel::updateGenericUseNegativePrompt,
                    onSelectTemplate = viewModel::selectTemplate,
                    onUpdateCustomTemplateJson = viewModel::updateCustomTemplateJson,
                    onUpdatePatchOriginalWorkflow = viewModel::setPatchOriginalWorkflow,
                    onCreateTemplate = {
                        editingTemplate = null
                        showTemplateEditorDialog = true
                    },
                    onEditTemplate = { template ->
                        editingTemplate = template
                        showTemplateEditorDialog = true
                    },
                    onDeleteTemplate = viewModel::deleteWorkflowTemplate,
                )
            }

            // Prompts card
            item(key = "prompts_card") {
                PromptsCard(
                    positivePrompt = state.positivePrompt,
                    negativePrompt = state.negativePrompt,
                    usesNegativePrompt = state.usesNegativePrompt,
                    mode = state.mode,
                    onUpdatePositive = viewModel::updatePositivePrompt,
                    onUpdateNegative = viewModel::updateNegativePrompt,
                )
            }

            // Multi-LoRA card (modes 1-4)
            if (state.mode != GenerationMode.CUSTOM_TEMPLATE) {
                item(key = "multi_lora_card") {
                    MultiLoraCard(
                        loras = state.loras,
                        isModelOnlyMode = state.mode == GenerationMode.Z_IMAGE_TURBO,
                        matchedLoraCount = state.matchedLoraCount,
                        totalPromptLoraCount = state.totalPromptLoraCount,
                        hasServerLoraList = state.resources.loras.isNotEmpty(),
                        successColor = successColor,
                        onOpenAddDialog = { showAddLoraDialog = true },
                        onUpdateStrength = viewModel::updateLoraStrength,
                        onRemoveLora = viewModel::removeLora,
                    )
                }
            }

            // Img2Img card
            item(key = "img2img_card") {
                Img2ImgCard(
                    inputImageLocalPath = state.inputImageLocalPath,
                    isImportingImage = state.isImportingImage,
                    denoise = state.denoise,
                    batchSize = state.batchSize,
                    hasBoundPromptImages = state.boundPromptImages.isNotEmpty(),
                    onPickFromPromptGallery = { showPromptImagePickerSheet = true },
                    onPickFromSystemAlbum = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onClearImage = viewModel::clearReferenceImage,
                    onUpdateDenoise = viewModel::updateDenoise,
                )
            }

            // Common sampling parameters card
            item(key = "sampling_params_card") {
                SamplingParametersCard(
                    state = state,
                    onUpdateSeed = viewModel::updateSeed,
                    onSetRandomSeed = viewModel::setRandomSeedEnabled,
                    onRollConcreteSeed = viewModel::rollConcreteSeed,
                    onUpdateSteps = viewModel::updateSteps,
                    onUpdateCfg = viewModel::updateCfg,
                    onUpdateSampler = viewModel::updateSampler,
                    onUpdateScheduler = viewModel::updateScheduler,
                    onUpdateWidth = viewModel::updateWidth,
                    onUpdateHeight = viewModel::updateHeight,
                    onSwapDimensions = viewModel::swapDimensions,
                    onApplyAspectPreset = viewModel::applyAspectRatioPreset,
                    onUpdateBatchSize = viewModel::updateBatchSize,
                    onUpdateWriteBackSeed = viewModel::updateWriteBackSeed,
                    onUpdateMarkOutputNsfw = viewModel::setMarkOutputNsfw,
                )
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // Server Console ModalBottomSheet
    val consoleServer = state.activeServer
    if (state.console.isVisible && consoleServer != null) {
        ServerConsoleSheet(
            server = consoleServer,
            consoleState = state.console,
            localTemplates = state.templates,
            onDismiss = viewModel::closeConsole,
            onRefreshConsole = viewModel::refreshConsole,
            onFreeVram = viewModel::freeVram,
            onInterruptServer = viewModel::interruptServer,
            onRefreshRemoteWorkflows = { viewModel.refreshRemoteWorkflows(silent = false) },
            onUpdateWorkflowSearchQuery = viewModel::updateWorkflowSearchQuery,
            onDeleteRemoteWorkflow = viewModel::deleteRemoteWorkflow,
            onDeleteLocalTemplate = viewModel::deleteWorkflowTemplate,
            onRefreshRemoteDownloads = { viewModel.refreshRemoteDownloads(silent = false) },
            onSubmitRemoteDownload = viewModel::submitRemoteDownload,
            onDismissFeedback = viewModel::dismissConsoleFeedback,
        )
    }

    // Prompt library picker sheet
    if (showPromptPickerSheet) {
        val visiblePrompts = remember(state.availablePrompts, state.hideNsfw) {
            if (!state.hideNsfw) {
                state.availablePrompts
            } else {
                state.availablePrompts.filterNot { item ->
                    NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = item.prompt.positivePrompt,
                        tags = item.prompt.tags,
                        explicitFlag = item.prompt.isNsfw,
                    )
                }
            }
        }
        PromptPickerSheet(
            prompts = visiblePrompts,
            boundPromptId = state.boundPromptId,
            onDismiss = { showPromptPickerSheet = false },
            onPrefillPrompt = { promptId ->
                showPromptPickerSheet = false
                viewModel.prefillFromPrompt(promptId = promptId, img2imgLocalPath = state.inputImageLocalPath)
            },
            onBindPromptOnly = { promptId ->
                showPromptPickerSheet = false
                viewModel.bindPromptOnly(promptId)
            },
        )
    }

    // Reference image picker from prompt gallery sheet
    if (showPromptImagePickerSheet) {
        val safeBoundImages = remember(state.boundPromptImages, state.hideNsfw, state.boundPromptIsNsfw) {
            if (!state.hideNsfw) {
                state.boundPromptImages
            } else {
                state.boundPromptImages.filterNot { img ->
                    NsfwContentDetector.isImageHiddenBySafeMode(
                        image = img,
                        parentPromptIsNsfw = state.boundPromptIsNsfw,
                        hideNsfw = true,
                    )
                }
            }
        }
        val safeAllPrompts = remember(state.availablePrompts, state.hideNsfw) {
            if (!state.hideNsfw) {
                state.availablePrompts
            } else {
                state.availablePrompts.mapNotNull { item ->
                    val parentIsNsfw = NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = item.prompt.positivePrompt,
                        tags = item.prompt.tags,
                        explicitFlag = item.prompt.isNsfw,
                    )
                    if (parentIsNsfw) {
                        null
                    } else {
                        item.copy(
                            images = item.images.filterNot { img ->
                                NsfwContentDetector.isImageHiddenBySafeMode(img, false, true)
                            },
                        )
                    }
                }
            }
        }
        val pickerBoundTitle = if (state.hideNsfw && state.boundPromptIsNsfw) {
            "已绑定隐私条目（NSFW 隐藏模式）"
        } else {
            state.boundPromptTitle
        }
        PromptImagePickerSheet(
            boundPromptTitle = pickerBoundTitle,
            boundImages = safeBoundImages,
            allPrompts = safeAllPrompts,
            onDismiss = { showPromptImagePickerSheet = false },
            onSelectImage = { localPath ->
                showPromptImagePickerSheet = false
                viewModel.selectReferenceImagePath(localPath)
            },
        )
    }

    // Add LoRA dialog
    if (showAddLoraDialog) {
        AddLoraDialog(
            availableLoras = state.resources.loras,
            isModelOnlyMode = state.mode == GenerationMode.Z_IMAGE_TURBO,
            onDismiss = { showAddLoraDialog = false },
            onConfirm = { name, modelWeight, clipWeight ->
                viewModel.addLora(name, modelWeight, clipWeight)
                showAddLoraDialog = false
            },
        )
    }

    // Custom template create/edit dialog
    if (showTemplateEditorDialog) {
        CustomTemplateEditorDialog(
            initialTemplate = editingTemplate,
            initialJsonFallback = when {
                editingTemplate == null -> state.customTemplateJson
                editingTemplate?.id == state.selectedTemplateId -> state.customTemplateJson
                else -> editingTemplate?.apiPromptJson
            },
            validateJson = viewModel::validateTemplateJson,
            onDismiss = { showTemplateEditorDialog = false },
            onDelete = editingTemplate?.let { tpl ->
                {
                    viewModel.deleteWorkflowTemplate(tpl.id)
                    showTemplateEditorDialog = false
                }
            },
            onSave = { name, desc, json, onError ->
                viewModel.saveWorkflowTemplate(
                    existingId = editingTemplate?.id,
                    name = name,
                    description = desc,
                    apiPromptJson = json,
                ) { result ->
                    result.fold(
                        onSuccess = { showTemplateEditorDialog = false },
                        onFailure = { err -> onError(UserErrorMapper.toUserMessage(err)) },
                    )
                }
            },
        )
    }

    // Manual dependency download URL push dialog for UNRESOLVED workflow dependencies
    manualPushDependency?.let { item ->
        ManualDependencyDownloadDialog(
            item = item,
            supportsColabDownloader = state.activeServer?.capabilities?.supportsColabDownloader == true,
            onDismiss = { manualPushDependency = null },
            onConfirm = { manualUrl, targetSubdir ->
                viewModel.pushManualDependencyDownload(
                    resource = item.resource,
                    manualUrl = manualUrl,
                    targetSubdir = targetSubdir,
                )
                manualPushDependency = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioTopBar(
    servers: List<ComfyServerConfig>,
    activeServer: ComfyServerConfig?,
    isLoadingResources: Boolean,
    onSelectServer: (String) -> Unit,
    onRefreshResources: () -> Unit,
    onOpenConsole: () -> Unit,
    onOpenServerSettings: () -> Unit,
) {
    var serverMenuExpanded by remember { mutableStateOf(false) }

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        title = {
            Box {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.clickable { serverMenuExpanded = true },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (activeServer != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                ),
                        )
                        Column {
                            Text(
                                text = activeServer?.alias ?: "未配置服务器",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = "切换服务器",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                DropdownMenu(
                    expanded = serverMenuExpanded,
                    onDismissRequest = { serverMenuExpanded = false },
                ) {
                    if (servers.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("暂无 ComfyUI 服务器") },
                            onClick = {
                                serverMenuExpanded = false
                                onOpenServerSettings()
                            },
                            enabled = true,
                        )
                    } else {
                        servers.forEach { server ->
                            val isSelected = server.id == activeServer?.id
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = server.alias,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                        )
                                        Text(
                                            text = server.baseUrl,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                leadingIcon = {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                                onClick = {
                                    serverMenuExpanded = false
                                    onSelectServer(server.id)
                                },
                            )
                        }
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("管理服务器配置…") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            serverMenuExpanded = false
                            onOpenServerSettings()
                        },
                    )
                }
            }
        },
        actions = {
            IconButton(
                onClick = onRefreshResources,
                enabled = activeServer != null && !isLoadingResources,
            ) {
                if (isLoadingResources) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新服务器模型资源",
                    )
                }
            }
            IconButton(
                onClick = onOpenConsole,
                enabled = activeServer != null,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = "控制台",
                )
            }
        },
    )
}

@Composable
private fun EmptyServerCard(onOpenServerSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "尚未配置 ComfyUI 服务器",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "添加你自己的 ComfyUI 节点后即可在线拉取模型、采样器并生图",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "AtelierP 不内置任何固定域名或凭证。支持本地局域网、自建反代及多种鉴权方式。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onOpenServerSettings,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("配置 ComfyUI 服务器")
            }
        }
    }
}

@Composable
private fun StudioErrorBanner(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭错误提示",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (actionLabel != null && onAction != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onAction) {
                        Text(
                            text = actionLabel,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoundPromptBanner(
    promptId: String?,
    promptTitle: String?,
    imageCount: Int,
    hasOriginalWorkflow: Boolean,
    matchedLoraCount: Int,
    totalPromptLoraCount: Int,
    hasServerLoraList: Boolean,
    successColor: Color,
    onOpenPrompt: (String) -> Unit,
    onPickPrompt: () -> Unit,
    onUnbindPrompt: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (promptId != null) Icons.Rounded.Link else Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (promptId != null) {
                            promptTitle.orEmpty().ifBlank { "已关联提示词" }
                        } else {
                            "未关联提示词（生图自动新建入库）"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (promptId != null) {
                            "生成图将自动归档到此提示词 · 当前 $imageCount 张图"
                        } else {
                            "点击右侧可从提示词图库载入或指定归档目标"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (promptId != null) {
                    IconButton(
                        onClick = { onOpenPrompt(promptId) },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "打开关联提示词",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onUnbindPrompt,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = "解除关联",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                TextButton(
                    onClick = onPickPrompt,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(if (promptId != null) "更换" else "选择")
                }
            }

            val showMatchedChip = totalPromptLoraCount > 0 && matchedLoraCount > 0 && hasServerLoraList
            if (hasOriginalWorkflow || showMatchedChip) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hasOriginalWorkflow) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Code,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "已自动载入原图工作流",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    if (showMatchedChip) {
                        LoraMatchSuccessChip(
                            matchedCount = matchedLoraCount,
                            totalCount = totalPromptLoraCount,
                            successColor = successColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoraMatchSuccessChip(
    matchedCount: Int,
    totalCount: Int,
    successColor: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = successColor.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircleOutline,
                contentDescription = null,
                tint = successColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "已自动匹配 $matchedCount/$totalCount 个在线 LoRA",
                style = MaterialTheme.typography.labelSmall,
                color = successColor,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissingLorasWarningBanner(
    missingResources: List<PromptResource>,
    supportsColabDownloader: Boolean,
    isPushing: Boolean,
    warningColor: Color,
    onPushDownload: () -> Unit,
    onCopyFileNames: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
) {
    val downloadable = remember(missingResources) {
        missingResources.filter { !it.downloadUrl.isNullOrBlank() }
    }
    val canPushRemote = supportsColabDownloader && downloadable.isNotEmpty()
    val allDisplayNames = remember(missingResources) {
        missingResources.joinToString("\n") { res ->
            res.fileName.trim().ifBlank { res.name.trim() }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.52f),
        border = BorderStroke(1.dp, warningColor.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = warningColor,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (canPushRemote) {
                        "缺失 ${missingResources.size} 个 LoRA — 一键推送下载"
                    } else {
                        "缺失 ${missingResources.size} 个 LoRA（服务端未找到）"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                missingResources.forEach { res ->
                    val displayName = res.fileName.trim().ifBlank { res.name.trim() }
                    val url = res.downloadUrl?.trim().orEmpty()
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    style = AtelierPMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subtitleParts = buildList {
                                    if (res.name.isNotBlank() && !res.name.equals(displayName, ignoreCase = true)) {
                                        add(res.name.trim())
                                    }
                                    res.weight?.takeIf { it.isFinite() }?.let { add("权重 ${String.format(Locale.US, "%.2f", it)}") }
                                }
                                if (subtitleParts.isNotEmpty()) {
                                    Text(
                                        text = subtitleParts.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (url.isNotEmpty()) {
                                IconButton(
                                    onClick = { onOpenExternalUrl(url) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "打开外部下载链接",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val firstDownloadUrl = downloadable.firstOrNull()?.downloadUrl?.trim().orEmpty()
                if (canPushRemote) {
                    Button(
                        onClick = onPushDownload,
                        enabled = !isPushing,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        if (isPushing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在推送…")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("一键推送下载 (${downloadable.size})")
                        }
                    }
                } else if (firstDownloadUrl.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = { onOpenExternalUrl(firstDownloadUrl) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("打开下载链接")
                    }
                }

                OutlinedButton(
                    onClick = { onCopyFileNames(allDisplayNames) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("复制缺失文件名")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowDependencyStatusCard(
    summary: ModelSyncSummary,
    isInspecting: Boolean,
    isSyncing: Boolean,
    hasActiveServer: Boolean,
    supportsColabDownloader: Boolean,
    successColor: Color,
    warningColor: Color,
    infoColor: Color,
    onRefresh: () -> Unit,
    onSyncAllMissing: () -> Unit,
    onRequestManualPush: (DependencyCheckItem) -> Unit,
    onCopyFileName: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }

    val failedToTriggerSet = remember(summary) { summary.failedToTrigger.toSet() }
    val hasSubmitFailure = summary.failedToTrigger.isNotEmpty()
    val queuedCount = remember(summary) {
        summary.alreadyQueued.size +
            summary.triggered.count { it.status == DependencyInstallStatus.QUEUED }
    }
    val retryableMissingWithUrlCount = remember(summary) {
        summary.failedToTrigger.size +
            summary.triggered.count { it.status != DependencyInstallStatus.QUEUED }
    }
    val totalMissingDisplayCount = retryableMissingWithUrlCount + summary.unresolved.size

    val orderedItems = remember(summary, failedToTriggerSet) {
        summary.allItems.sortedBy { item ->
            when {
                item in failedToTriggerSet -> 0
                item.status == DependencyInstallStatus.MISSING_WITH_URL -> 1
                item.status == DependencyInstallStatus.UNRESOLVED -> 2
                item.status == DependencyInstallStatus.QUEUED -> 3
                else -> 4
            }
        }
    }

    val borderColor = when {
        hasSubmitFailure -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
        totalMissingDisplayCount > 0 -> warningColor.copy(alpha = 0.45f)
        queuedCount > 0 -> infoColor.copy(alpha = 0.45f)
        summary.isAllInstalled -> successColor.copy(alpha = 0.42f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = when {
        hasSubmitFailure -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f)
        totalMissingDisplayCount > 0 -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.36f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val headerIcon = when {
        hasSubmitFailure -> Icons.Rounded.ErrorOutline
        totalMissingDisplayCount > 0 -> Icons.Rounded.WarningAmber
        queuedCount > 0 -> Icons.Rounded.CloudDownload
        else -> Icons.Rounded.CheckCircleOutline
    }
    val headerTint = when {
        hasSubmitFailure -> MaterialTheme.colorScheme.error
        totalMissingDisplayCount > 0 -> warningColor
        queuedCount > 0 -> infoColor
        else -> successColor
    }

    val subtitleText = remember(summary, queuedCount, totalMissingDisplayCount) {
        if (summary.isAllInstalled) {
            "全部 ${summary.totalCount} 项依赖均已在 ComfyUI 就绪"
        } else {
            val parts = buildList {
                if (summary.alreadyInstalled.isNotEmpty()) add("${summary.alreadyInstalled.size} 已安装")
                if (queuedCount > 0) add("$queuedCount 下载中")
                if (totalMissingDisplayCount > 0) add("$totalMissingDisplayCount 缺失")
                if (summary.failedToTrigger.isNotEmpty()) add("${summary.failedToTrigger.size} 提交失败")
            }
            if (parts.isEmpty()) {
                "共 ${summary.totalCount} 项工作流依赖"
            } else {
                "共 ${summary.totalCount} 项 · ${parts.joinToString(" · ")}"
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = headerIcon,
                    contentDescription = null,
                    tint = headerTint,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "工作流依赖状态",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isInspecting && !isSyncing,
                    modifier = Modifier.size(34.dp),
                ) {
                    if (isInspecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "重新检测工作流依赖",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起依赖列表" else "展开依赖列表",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Compact live status count chips
            if (!summary.isAllInstalled) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (summary.alreadyInstalled.isNotEmpty()) {
                        DependencyBadgeChip(
                            text = "已安装 ${summary.alreadyInstalled.size}",
                            containerColor = successColor.copy(alpha = 0.16f),
                            contentColor = successColor,
                        )
                    }
                    if (queuedCount > 0) {
                        DependencyBadgeChip(
                            text = "下载中 $queuedCount",
                            containerColor = infoColor.copy(alpha = 0.16f),
                            contentColor = infoColor,
                        )
                    }
                    if (totalMissingDisplayCount > 0) {
                        DependencyBadgeChip(
                            text = "缺失 $totalMissingDisplayCount",
                            containerColor = warningColor.copy(alpha = 0.16f),
                            contentColor = warningColor,
                        )
                    }
                    if (summary.failedToTrigger.isNotEmpty()) {
                        DependencyBadgeChip(
                            text = "提交失败 ${summary.failedToTrigger.size}（可重试）",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    if (summary.unresolved.isNotEmpty()) {
                        DependencyBadgeChip(
                            text = "待补链接 ${summary.unresolved.size}",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Skipped reason or download submission failure banner
            val bannerMessage = summary.skippedReason?.trim().orEmpty().ifBlank {
                if (hasSubmitFailure) {
                    "${summary.failedToTrigger.size} 个缺失依赖提交下载失败，请检查服务器状态后重试"
                } else {
                    ""
                }
            }
            if (bannerMessage.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = if (hasSubmitFailure) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f)
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (hasSubmitFailure) Icons.Rounded.ErrorOutline else Icons.Rounded.Info,
                            contentDescription = null,
                            tint = if (hasSubmitFailure) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = bannerMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasSubmitFailure) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            // Prominent one-click inspect & download button
            if (!summary.isAllInstalled) {
                Button(
                    onClick = onSyncAllMissing,
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在检测并推送缺失模型/编码器…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("一键检测并下载全部缺失模型/编码器")
                    }
                }
            }

            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    orderedItems.forEach { item ->
                        DependencyStatusItemRow(
                            item = item,
                            isFailedSubmission = item in failedToTriggerSet,
                            isSyncing = isSyncing,
                            hasActiveServer = hasActiveServer,
                            supportsColabDownloader = supportsColabDownloader,
                            successColor = successColor,
                            warningColor = warningColor,
                            infoColor = infoColor,
                            onRequestManualPush = { onRequestManualPush(item) },
                            onCopyFileName = onCopyFileName,
                            onOpenExternalUrl = onOpenExternalUrl,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DependencyStatusItemRow(
    item: DependencyCheckItem,
    isFailedSubmission: Boolean = false,
    isSyncing: Boolean,
    hasActiveServer: Boolean,
    supportsColabDownloader: Boolean,
    successColor: Color,
    warningColor: Color,
    infoColor: Color,
    onRequestManualPush: () -> Unit,
    onCopyFileName: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
) {
    val typeLabel = item.displayTypeZh.trim().ifBlank {
        ModelDirMapper.displayTypeZh(item.resource.type, item.subdir)
    }
    val (statusLabel, statusColor) = when {
        isFailedSubmission -> "缺失" to warningColor
        item.status == DependencyInstallStatus.INSTALLED -> "已安装" to successColor
        item.status == DependencyInstallStatus.QUEUED -> "下载中" to infoColor
        item.status == DependencyInstallStatus.MISSING_WITH_URL -> "缺失" to warningColor
        else -> "缺失" to warningColor
    }
    val displayFileName = item.resource.fileName.trim().ifBlank { item.resource.name.trim() }
    val downloadUrl = item.resource.downloadUrl?.trim().orEmpty()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Badges row: Chinese type badge + target subdir + live status badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DependencyBadgeChip(
                    text = typeLabel,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                if (item.subdir.isNotBlank()) {
                    Text(
                        text = "models/${item.subdir}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                DependencyBadgeChip(
                    text = statusLabel,
                    containerColor = statusColor.copy(alpha = 0.16f),
                    contentColor = statusColor,
                )
            }

            // Filename + subtle metadata + quick copy / open link icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = displayFileName.ifBlank { "未命名依赖" },
                        style = AtelierPMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val secondaryHints = buildList {
                        if (item.status == DependencyInstallStatus.INSTALLED &&
                            !item.matchedInstalledName.isNullOrBlank() &&
                            !item.matchedInstalledName.equals(displayFileName, ignoreCase = true)
                        ) {
                            add("已匹配：${item.matchedInstalledName}")
                        } else if (item.resource.name.isNotBlank() &&
                            !item.resource.name.equals(displayFileName, ignoreCase = true)
                        ) {
                            add(item.resource.name.trim())
                        }
                        item.resource.weight?.takeIf { it.isFinite() }?.let { weight ->
                            add("权重 ${String.format(Locale.US, "%.2f", weight)}")
                        }
                        when {
                            isFailedSubmission -> add("上次提交下载失败，可点击上方按钮重试")
                            item.status == DependencyInstallStatus.UNRESOLVED -> add("未解析下载直链")
                        }
                    }
                    if (secondaryHints.isNotEmpty()) {
                        Text(
                            text = secondaryHints.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isFailedSubmission) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (displayFileName.isNotBlank()) {
                    IconButton(
                        onClick = { onCopyFileName(displayFileName) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制文件名",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (downloadUrl.isNotEmpty()) {
                    IconButton(
                        onClick = { onOpenExternalUrl(downloadUrl) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "打开外部下载链接",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Manual paste URL push action for truly UNRESOLVED items (not retryable failed submissions)
            if (!isFailedSubmission && item.status == DependencyInstallStatus.UNRESOLVED) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onRequestManualPush,
                        enabled = !isSyncing,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "手动粘贴链接推送",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (!hasActiveServer || !supportsColabDownloader) {
                        Text(
                            text = if (!hasActiveServer) "需先连接 ComfyUI 服务器" else "需启用远程下载扩展",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DependencyBadgeChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ManualDependencyDownloadDialog(
    item: DependencyCheckItem,
    supportsColabDownloader: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (manualUrl: String, targetSubdir: String) -> Unit,
) {
    val displayName = item.resource.fileName.trim().ifBlank { item.resource.name.trim() }
    val typeLabel = item.displayTypeZh.trim().ifBlank {
        ModelDirMapper.displayTypeZh(item.resource.type, item.subdir)
    }
    var manualUrl by rememberSaveable(item.resource.fileName, item.resource.name) { mutableStateOf("") }
    var targetSubdir by rememberSaveable(item.subdir) {
        mutableStateOf(item.subdir.ifBlank { ModelDirMapper.defaultDirForModelType(item.resource.type) })
    }
    var urlError by remember { mutableStateOf<String?>(null) }

    val cleanSubdir = targetSubdir.trim().removePrefix("models/").trim('/')
    val previewSubdir = cleanSubdir.ifBlank { item.subdir.ifBlank { "checkpoints" } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动粘贴链接推送") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DependencyBadgeChip(
                        text = typeLabel,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "models/$previewSubdir",
                        style = AtelierPMonoTextStyle,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = displayName.ifBlank { "未命名模型依赖" },
                    style = AtelierPMonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                OutlinedTextField(
                    value = manualUrl,
                    onValueChange = {
                        manualUrl = it
                        urlError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模型直链 URL") },
                    placeholder = { Text("例如 https://your-host.example/model.safetensors") },
                    singleLine = true,
                    isError = urlError != null,
                    supportingText = urlError?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )

                OutlinedTextField(
                    value = targetSubdir,
                    onValueChange = { targetSubdir = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("目标子目录（models/ 下）") },
                    placeholder = { Text("例如 checkpoints / text_encoders / vae / loras") },
                    supportingText = { Text("将推送下载至：models/$previewSubdir") },
                    singleLine = true,
                )

                if (!supportsColabDownloader) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = "当前 ComfyUI 服务器未检测到远程下载扩展，暂无法推送后台下载。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = manualUrl.trim()
                    if (!trimmed.startsWith("http://", ignoreCase = true) &&
                        !trimmed.startsWith("https://", ignoreCase = true)
                    ) {
                        urlError = "请输入以 http:// 或 https:// 开头的有效直链 URL"
                    } else {
                        onConfirm(trimmed, previewSubdir)
                    }
                },
                enabled = supportsColabDownloader && manualUrl.isNotBlank() && cleanSubdir.isNotBlank(),
            ) {
                Text("推送到 models/$previewSubdir")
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
private fun LiveGenerationProgressCard(
    jobState: GenerationJobState,
    boundPromptId: String?,
    isJobActive: Boolean,
    hideGeneratedPreview: Boolean,
    successColor: Color,
    warningColor: Color,
    onInterrupt: () -> Unit,
    onApplySeed: () -> Unit,
    onOpenPrompt: (String) -> Unit,
) {
    val (statusLabel, badgeColor) = when (jobState.status) {
        GenerationJobStatus.UPLOADING -> "正在上传参考图…" to MaterialTheme.colorScheme.primary
        GenerationJobStatus.QUEUED -> "已提交队列等待…" to MaterialTheme.colorScheme.primary
        GenerationJobStatus.RUNNING -> "正在推理生图…" to MaterialTheme.colorScheme.primary
        GenerationJobStatus.DOWNLOADING -> "正在保存结果到本地图库…" to MaterialTheme.colorScheme.primary
        GenerationJobStatus.SUCCEEDED -> "生成完成" to successColor
        GenerationJobStatus.FAILED -> "生成失败" to MaterialTheme.colorScheme.error
        GenerationJobStatus.INTERRUPTED -> "任务已中断" to warningColor
        GenerationJobStatus.IDLE -> "空闲" to MaterialTheme.colorScheme.outline
    }

    val targetPromptId = jobState.promptId ?: boundPromptId

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = badgeColor.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    if (jobState.currentNode.isNotBlank() && isJobActive) {
                        Text(
                            text = "节点 #${jobState.currentNode}",
                            style = AtelierPMonoTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isJobActive) {
                    OutlinedButton(
                        onClick = onInterrupt,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.StopCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("中断", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (isJobActive) {
                if (jobState.progressMax > 0) {
                    val fraction = (jobState.progressCurrent.toFloat() / jobState.progressMax.toFloat())
                        .coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "采样步数进度",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${jobState.progressCurrent} / ${jobState.progressMax}",
                            style = AtelierPMonoTextStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp),
                        strokeCap = StrokeCap.Round,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp),
                        strokeCap = StrokeCap.Round,
                    )
                }
            }

            if (jobState.actualSeed.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "本次 Seed：${jobState.actualSeed}",
                        style = AtelierPMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onApplySeed,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("锁定此 Seed", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (jobState.status == GenerationJobStatus.FAILED && !jobState.errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = jobState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            if (jobState.savedImagePaths.isNotEmpty()) {
                if (hideGeneratedPreview) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "已生成并按 NSFW 隐藏规则安全入库（关闭隐藏开关可查看）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "新生成图像（${jobState.savedImagePaths.size} 张 · 点击进入提示词详情）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (targetPromptId != null) {
                            TextButton(
                                onClick = { onOpenPrompt(targetPromptId) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("打开提示词")
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(jobState.savedImagePaths, key = { it }) { localPath ->
                            Surface(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable(enabled = targetPromptId != null) {
                                        targetPromptId?.let(onOpenPrompt)
                                    },
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            ) {
                                AsyncImage(
                                    model = File(localPath),
                                    contentDescription = "生成结果缩略图",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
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
private fun ModeSelectorSection(
    selectedMode: GenerationMode,
    onSelectMode: (GenerationMode) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "生图引擎模式",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(GenerationMode.entries) { mode ->
                FilterChip(
                    selected = selectedMode == mode,
                    onClick = { onSelectMode(mode) },
                    label = {
                        Text(
                            text = StudioViewModel.modeDisplayName(mode),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    leadingIcon = if (selectedMode == mode) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
        Text(
            text = StudioViewModel.modeSubtitle(selectedMode),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ModelPipelineCard(
    state: StudioUiState,
    successColor: Color,
    onRefreshResources: () -> Unit,
    onUpdateUnet: (String) -> Unit,
    onUpdateCheckpoint: (String) -> Unit,
    onUpdateClip1: (String) -> Unit,
    onUpdateClip2: (String) -> Unit,
    onUpdateGenericDualClip: (Boolean) -> Unit,
    onUpdateClipType: (String) -> Unit,
    onUpdateVae: (String) -> Unit,
    onUpdateClipSkip: (Int) -> Unit,
    onUpdateShiftEnabled: (Boolean) -> Unit,
    onUpdateShiftValue: (Float) -> Unit,
    onUpdateGuidanceEnabled: (Boolean) -> Unit,
    onUpdateGuidanceValue: (Float) -> Unit,
    onUpdateGenericUseNegative: (Boolean) -> Unit,
    onSelectTemplate: (String) -> Unit,
    onUpdateCustomTemplateJson: (String) -> Unit,
    onUpdatePatchOriginalWorkflow: (Boolean) -> Unit,
    onCreateTemplate: () -> Unit,
    onEditTemplate: (WorkflowTemplate) -> Unit,
    onDeleteTemplate: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (state.mode == GenerationMode.CUSTOM_TEMPLATE) {
                        "自定义 API 工作流模板"
                    } else {
                        "模型与管线配置"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (state.mode != GenerationMode.CUSTOM_TEMPLATE && state.activeServer != null) {
                    TextButton(
                        onClick = onRefreshResources,
                        enabled = !state.isLoadingResources,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("同步模型", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            when (state.mode) {
                GenerationMode.Z_IMAGE_TURBO -> {
                    ResourceDropdownField(
                        label = "UNET 模型 (diffusion_models)",
                        value = state.unetName,
                        options = state.resources.diffusionModels,
                        onValueChange = onUpdateUnet,
                    )
                    ResourceDropdownField(
                        label = "Text Encoder / CLIP (自动 type=lumina2)",
                        value = state.clipName1,
                        options = state.availableClips,
                        onValueChange = onUpdateClip1,
                    )
                    ResourceDropdownField(
                        label = "VAE 模型",
                        value = state.vaeName,
                        options = state.resources.vaes,
                        onValueChange = onUpdateVae,
                    )
                    val safeZShift = sanitizeSliderValue(state.shiftValue, 0.5f..10.0f)
                    LabeledSliderRow(
                        label = "AuraFlow Shift (ModelSamplingAuraFlow)",
                        valueText = String.format(Locale.US, "%.2f", safeZShift),
                        value = safeZShift,
                        valueRange = 0.5f..10.0f,
                        onValueChange = onUpdateShiftValue,
                    )
                    LockedCfgInfoChip()
                }

                GenerationMode.FLUX_KREA -> {
                    ResourceDropdownField(
                        label = "UNET 模型 (diffusion_models)",
                        value = state.unetName,
                        options = state.resources.diffusionModels,
                        onValueChange = onUpdateUnet,
                    )
                    ResourceDropdownField(
                        label = "Dual CLIP 1 (flux)",
                        value = state.clipName1,
                        options = state.availableClips,
                        onValueChange = onUpdateClip1,
                    )
                    ResourceDropdownField(
                        label = "Dual CLIP 2 (flux)",
                        value = state.clipName2,
                        options = state.availableClips,
                        onValueChange = onUpdateClip2,
                    )
                    ResourceDropdownField(
                        label = "VAE 模型",
                        value = state.vaeName,
                        options = state.resources.vaes,
                        onValueChange = onUpdateVae,
                    )
                    val safeFluxGuidance = sanitizeSliderValue(state.guidanceValue, 0.0f..10.0f)
                    val safeFluxShift = sanitizeSliderValue(state.shiftValue, 0.5f..10.0f)
                    LabeledSliderRow(
                        label = "FluxGuidance 引导强度",
                        valueText = String.format(Locale.US, "%.1f", safeFluxGuidance),
                        value = safeFluxGuidance,
                        valueRange = 0.0f..10.0f,
                        onValueChange = onUpdateGuidanceValue,
                    )
                    OptionalSliderToggle(
                        title = "启用 AuraFlow Shift",
                        checked = state.shiftEnabled,
                        onCheckedChange = onUpdateShiftEnabled,
                        valueText = String.format(Locale.US, "%.2f", safeFluxShift),
                        value = safeFluxShift,
                        valueRange = 0.5f..10.0f,
                        onValueChange = onUpdateShiftValue,
                    )
                    ModeHintChip(text = "FLUX Krea 使用 DualCLIPLoader(flux) + FluxGuidance + ConditioningZeroOut")
                }

                GenerationMode.ANIME_SDXL_CHECKPOINT -> {
                    ResourceDropdownField(
                        label = "Checkpoint 主模型",
                        value = state.checkpointName,
                        options = state.resources.checkpoints,
                        onValueChange = onUpdateCheckpoint,
                    )
                    ResourceDropdownField(
                        label = "外部 VAE（可选，留空使用内置 VAE）",
                        value = state.vaeName,
                        options = state.resources.vaes,
                        onValueChange = onUpdateVae,
                        emptyOptionLabel = "使用 Checkpoint 内置 VAE",
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "CLIP Skip (CLIPSetLastLayer)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(-1, -2, -3, -4).forEach { skip ->
                                FilterChip(
                                    selected = state.clipSkip == skip,
                                    onClick = { onUpdateClipSkip(skip) },
                                    label = { Text("$skip") },
                                )
                            }
                        }
                    }
                }

                GenerationMode.GENERIC_DIT -> {
                    ResourceDropdownField(
                        label = "UNET 模型 (diffusion_models)",
                        value = state.unetName,
                        options = state.resources.diffusionModels,
                        onValueChange = onUpdateUnet,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "CLIP 加载方式",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = !state.genericUseDualClip,
                                onClick = { onUpdateGenericDualClip(false) },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            ) {
                                Text("单 CLIP")
                            }
                            SegmentedButton(
                                selected = state.genericUseDualClip,
                                onClick = { onUpdateGenericDualClip(true) },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            ) {
                                Text("双 CLIP (Dual)")
                            }
                        }
                    }
                    ResourceDropdownField(
                        label = if (state.genericUseDualClip) "CLIP 1" else "Text Encoder / CLIP",
                        value = state.clipName1,
                        options = state.availableClips,
                        onValueChange = onUpdateClip1,
                    )
                    if (state.genericUseDualClip) {
                        ResourceDropdownField(
                            label = "CLIP 2",
                            value = state.clipName2,
                            options = state.availableClips,
                            onValueChange = onUpdateClip2,
                        )
                    }
                    ResourceDropdownField(
                        label = "CLIP 类型 (服务端 CLIPLoader 动态拉取)",
                        value = state.clipType,
                        options = state.resources.clipTypes,
                        onValueChange = onUpdateClipType,
                    )
                    ResourceDropdownField(
                        label = "VAE 模型",
                        value = state.vaeName,
                        options = state.resources.vaes,
                        onValueChange = onUpdateVae,
                    )
                    val safeGenericShift = sanitizeSliderValue(state.shiftValue, 0.5f..10.0f)
                    val safeGenericGuidance = sanitizeSliderValue(state.guidanceValue, 0.0f..10.0f)
                    OptionalSliderToggle(
                        title = "启用 AuraFlow Shift",
                        checked = state.shiftEnabled,
                        onCheckedChange = onUpdateShiftEnabled,
                        valueText = String.format(Locale.US, "%.2f", safeGenericShift),
                        value = safeGenericShift,
                        valueRange = 0.5f..10.0f,
                        onValueChange = onUpdateShiftValue,
                    )
                    OptionalSliderToggle(
                        title = "启用 FluxGuidance",
                        checked = state.guidanceEnabled,
                        onCheckedChange = onUpdateGuidanceEnabled,
                        valueText = String.format(Locale.US, "%.1f", safeGenericGuidance),
                        value = safeGenericGuidance,
                        valueRange = 0.0f..10.0f,
                        onValueChange = onUpdateGuidanceValue,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "启用反向提示词 (CLIPTextEncode)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (state.genericUseNegativePrompt) {
                                    "当前：使用反向提示词编码"
                                } else {
                                    "当前：使用 ConditioningZeroOut 置零"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.genericUseNegativePrompt,
                            onCheckedChange = onUpdateGenericUseNegative,
                        )
                    }
                }

                GenerationMode.CUSTOM_TEMPLATE -> {
                    CustomTemplateSection(
                        boundPromptId = state.boundPromptId,
                        templates = state.templates,
                        selectedTemplateId = state.selectedTemplateId,
                        customTemplateJson = state.customTemplateJson,
                        customTemplateByteSize = state.customTemplateByteSize,
                        validationState = state.templateValidation,
                        hasOriginalPromptWorkflow = state.hasOriginalPromptWorkflow,
                        patchOriginalWorkflow = state.patchOriginalWorkflow,
                        successColor = successColor,
                        onSelectTemplate = onSelectTemplate,
                        onUpdateJson = onUpdateCustomTemplateJson,
                        onUpdatePatchOriginalWorkflow = onUpdatePatchOriginalWorkflow,
                        onCreateTemplate = onCreateTemplate,
                        onEditTemplate = onEditTemplate,
                        onDeleteTemplate = onDeleteTemplate,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomTemplateSection(
    boundPromptId: String?,
    templates: List<WorkflowTemplate>,
    selectedTemplateId: String?,
    customTemplateJson: String,
    customTemplateByteSize: Int,
    validationState: TemplateValidationState,
    hasOriginalPromptWorkflow: Boolean,
    patchOriginalWorkflow: Boolean,
    successColor: Color,
    onSelectTemplate: (String) -> Unit,
    onUpdateJson: (String) -> Unit,
    onUpdatePatchOriginalWorkflow: (Boolean) -> Unit,
    onCreateTemplate: () -> Unit,
    onEditTemplate: (WorkflowTemplate) -> Unit,
    onDeleteTemplate: (String) -> Unit,
) {
    val selectedTemplate = templates.firstOrNull { it.id == selectedTemplateId }
    val isLargeWorkflow = customTemplateJson.length > SAFE_INLINE_JSON_EDITOR_CHARS
    val effectiveByteSize = if (customTemplateByteSize > 0) customTemplateByteSize else customTemplateJson.length
    val formattedSize = remember(effectiveByteSize) { formatWorkflowByteSize(effectiveByteSize) }
    val validNodeCount = (validationState as? TemplateValidationState.Valid)?.nodeCount

    // Collapse inline JSON editor by default when an original workflow is loaded or payload exceeds safe cap.
    var isInlineEditorExpanded by remember(hasOriginalPromptWorkflow, isLargeWorkflow, selectedTemplateId, boundPromptId) {
        mutableStateOf(!hasOriginalPromptWorkflow && !isLargeWorkflow)
    }
    var showWorkflowPreviewDialog by remember { mutableStateOf(false) }

    // NEVER mount large raw workflow JSON (> 16 KB) into an inline OutlinedTextField.
    val showInlineEditor = !isLargeWorkflow && (!hasOriginalPromptWorkflow || isInlineEditorExpanded)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Lightweight workflow summary & patching switch card
        if (customTemplateJson.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = if (hasOriginalPromptWorkflow) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = if (hasOriginalPromptWorkflow) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                } else {
                    null
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (hasOriginalPromptWorkflow) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.primary,
                            ) {
                                Text(
                                    text = "已载入原图 ComfyUI 工作流",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        } else if (isLargeWorkflow) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            ) {
                                Text(
                                    text = "已载入大型工作流摘要",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }

                        if (validNodeCount != null && validNodeCount > 0) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = "$validNodeCount 个节点",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = formattedSize,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }

                        when (validationState) {
                            is TemplateValidationState.Valid -> {
                                Surface(
                                    shape = MaterialTheme.shapes.extraSmall,
                                    color = successColor.copy(alpha = 0.16f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircleOutline,
                                            contentDescription = null,
                                            tint = successColor,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = "校验通过",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = successColor,
                                        )
                                    }
                                }
                            }
                            TemplateValidationState.Validating -> {
                                Surface(
                                    shape = MaterialTheme.shapes.extraSmall,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = "校验中…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            is TemplateValidationState.UiFormatError -> {
                                Surface(
                                    shape = MaterialTheme.shapes.extraSmall,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Text(
                                        text = "非 API 格式",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            is TemplateValidationState.InvalidJson -> {
                                Surface(
                                    shape = MaterialTheme.shapes.extraSmall,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Text(
                                        text = "JSON 异常",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            TemplateValidationState.Empty -> Unit
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "套用本次提示词 / 随机 Seed / 尺寸 / 图生图参考图",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (patchOriginalWorkflow) {
                                    "自动修补原工作流内 KSampler / RandomNoise / Seed / CLIPTextEncode / Empty*LatentImage / LoadImage 节点"
                                } else {
                                    "100% 原样复刻运行原始工作流 JSON（不修改任何节点参数）"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = patchOriginalWorkflow,
                            onCheckedChange = onUpdatePatchOriginalWorkflow,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showWorkflowPreviewDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("查看 JSON 预览", style = MaterialTheme.typography.labelMedium)
                        }

                        if (!isLargeWorkflow && hasOriginalPromptWorkflow) {
                            FilledTonalButton(
                                onClick = { isInlineEditorExpanded = !isInlineEditorExpanded },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = if (isInlineEditorExpanded) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isInlineEditorExpanded) "收起编辑 JSON" else "展开编辑 JSON",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        } else if (isLargeWorkflow && !hasOriginalPromptWorkflow) {
                            TextButton(
                                onClick = { onUpdateJson("") },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("清空重填", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    if (isLargeWorkflow) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "工作流体积较大（$formattedSize），为保障流畅度已切换为摘要模式，生图将提交完整工作流",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Saved templates strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "已保存模板 (${templates.size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FilledTonalButton(
                onClick = onCreateTemplate,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("新建模板", style = MaterialTheme.typography.labelMedium)
            }
        }

        if (templates.isEmpty()) {
            Text(
                text = "暂无本地工作流模板，可直接粘贴 ComfyUI 「Save (API Format)」JSON 或点击「新建模板」保存复用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(templates, key = { it.id }) { tpl ->
                    FilterChip(
                        selected = tpl.id == selectedTemplateId,
                        onClick = { onSelectTemplate(tpl.id) },
                        label = { Text(tpl.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }
        }

        if (selectedTemplate != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (selectedTemplate.description.isNotBlank()) {
                    Text(
                        text = selectedTemplate.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                TextButton(onClick = { onEditTemplate(selectedTemplate) }) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("编辑")
                }
                TextButton(
                    onClick = { onDeleteTemplate(selectedTemplate.id) },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("删除")
                }
            }
        }

        // Validation status banner (always show errors; show full status when inline editor is mounted)
        val hasValidationError = validationState is TemplateValidationState.UiFormatError ||
            validationState is TemplateValidationState.InvalidJson
        if (showInlineEditor || hasValidationError) {
            TemplateValidationBanner(
                validationState = validationState,
                successColor = successColor,
            )
        }

        // Inline JSON editor — ONLY mounted for small templates (<= 16 KB) and opt-in for original workflows
        if (showInlineEditor) {
            InlineTemplateJsonEditor(
                customTemplateJson = customTemplateJson,
                validationState = validationState,
                onUpdateJson = onUpdateJson,
            )
        }
    }

    if (showWorkflowPreviewDialog && customTemplateJson.isNotBlank()) {
        StudioWorkflowPreviewDialog(
            rawJson = customTemplateJson,
            byteSize = effectiveByteSize,
            nodeCount = validNodeCount,
            isOriginalPromptWorkflow = hasOriginalPromptWorkflow,
            onDismiss = { showWorkflowPreviewDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineTemplateJsonEditor(
    customTemplateJson: String,
    validationState: TemplateValidationState,
    onUpdateJson: (String) -> Unit,
) {
    var editorValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = customTemplateJson.take(SAFE_INLINE_JSON_EDITOR_CHARS),
                selection = TextRange.Zero,
            ),
        )
    }
    LaunchedEffect(customTemplateJson) {
        if (customTemplateJson.length <= SAFE_INLINE_JSON_EDITOR_CHARS &&
            editorValue.text != customTemplateJson
        ) {
            editorValue = TextFieldValue(
                text = customTemplateJson,
                selection = TextRange.Zero,
            )
        }
    }

    OutlinedTextField(
        value = editorValue,
        onValueChange = { updated ->
            if (updated.text.length > SAFE_INLINE_JSON_EDITOR_CHARS) {
                onUpdateJson(updated.text)
            } else {
                editorValue = updated
                onUpdateJson(updated.text)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp, max = 260.dp),
        textStyle = AtelierPMonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        label = { Text("ComfyUI API Format JSON") },
        placeholder = {
            Text(
                text = "粘贴 Save (API Format) 导出的节点 JSON，支持下方 12 个占位符…",
                style = AtelierPMonoTextStyle,
            )
        },
        maxLines = 12,
        isError = validationState is TemplateValidationState.UiFormatError ||
            validationState is TemplateValidationState.InvalidJson,
    )

    // All 12 clickable placeholder helper chips
    Text(
        text = "点击插入占位符（12 个可用）：",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StudioViewModel.TEMPLATE_PLACEHOLDERS.forEach { spec ->
            SuggestionChip(
                onClick = {
                    val inserted = insertAtSelection(editorValue, spec.token)
                    if (inserted.text.length > SAFE_INLINE_JSON_EDITOR_CHARS) {
                        onUpdateJson(inserted.text)
                    } else {
                        editorValue = inserted
                        onUpdateJson(inserted.text)
                    }
                },
                label = {
                    Text(
                        text = "${spec.token} · ${spec.label}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
        }
    }
}

@Composable
private fun StudioWorkflowPreviewDialog(
    rawJson: String,
    byteSize: Int,
    nodeCount: Int?,
    isOriginalPromptWorkflow: Boolean,
    onDismiss: () -> Unit,
) {
    val isTruncated = rawJson.length > SAFE_INLINE_JSON_EDITOR_CHARS
    val previewText = remember(rawJson) {
        if (rawJson.length > SAFE_INLINE_JSON_EDITOR_CHARS) {
            rawJson.take(SAFE_INLINE_JSON_EDITOR_CHARS)
        } else {
            rawJson
        }
    }
    val formattedSize = remember(byteSize, rawJson.length) {
        formatWorkflowByteSize(if (byteSize > 0) byteSize else rawJson.length)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isOriginalPromptWorkflow) "原图工作流 JSON 预览" else "工作流 JSON 预览",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val meta = buildList {
                            if (nodeCount != null && nodeCount > 0) add("$nodeCount 个节点")
                            add(formattedSize)
                        }.joinToString(" · ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }

                if (isTruncated) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "已截断展示前 16 KB，生图时提交完整工作流（完整大小：$formattedSize）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 420.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(
                            text = previewText,
                            style = AtelierPMonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                            softWrap = true,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDismiss) {
                        Text("关闭")
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateValidationBanner(
    validationState: TemplateValidationState,
    successColor: Color,
) {
    when (validationState) {
        TemplateValidationState.Empty -> Unit
        TemplateValidationState.Validating -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "正在后台校验 API 工作流 JSON…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        is TemplateValidationState.Valid -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = successColor.copy(alpha = 0.14f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircleOutline,
                        contentDescription = null,
                        tint = successColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (validationState.nodeCount != null && validationState.nodeCount > 0) {
                            "API 工作流 JSON 校验通过（共 ${validationState.nodeCount} 个节点）。"
                        } else {
                            "API 工作流 JSON 校验通过，占位符可正常替换。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = successColor,
                    )
                }
            }
        }
        is TemplateValidationState.UiFormatError -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = validationState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        is TemplateValidationState.InvalidJson -> {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = validationState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun PromptsCard(
    positivePrompt: String,
    negativePrompt: String,
    usesNegativePrompt: Boolean,
    mode: GenerationMode,
    onUpdatePositive: (String) -> Unit,
    onUpdateNegative: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "提示词",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            OutlinedTextField(
                value = positivePrompt,
                onValueChange = onUpdatePositive,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("正向提示词 (Positive)") },
                placeholder = { Text("描述画面主体、光影、材质、构图与风格…") },
                minLines = 3,
                maxLines = 8,
                trailingIcon = if (positivePrompt.isNotEmpty()) {
                    {
                        IconButton(onClick = { onUpdatePositive("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空正向提示词")
                        }
                    }
                } else {
                    null
                },
            )

            if (usesNegativePrompt) {
                OutlinedTextField(
                    value = negativePrompt,
                    onValueChange = onUpdateNegative,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("反向提示词 (Negative)") },
                    placeholder = { Text("需要避免的画面瑕疵或元素…") },
                    minLines = 2,
                    maxLines = 5,
                    trailingIcon = if (negativePrompt.isNotEmpty()) {
                        {
                            IconButton(onClick = { onUpdateNegative("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空反向提示词")
                            }
                        }
                    } else {
                        null
                    },
                )
            } else {
                ModeHintChip(
                    text = when (mode) {
                        GenerationMode.Z_IMAGE_TURBO -> "Z-Image-Turbo 使用 ConditioningZeroOut，无需填写反向提示词"
                        GenerationMode.FLUX_KREA -> "FLUX Krea 使用 ConditioningZeroOut，无需填写反向提示词"
                        else -> "已关闭反向提示词，管线将自动接入 ConditioningZeroOut"
                    },
                )
            }
        }
    }
}

@Composable
private fun MultiLoraCard(
    loras: List<LoraSpec>,
    isModelOnlyMode: Boolean,
    matchedLoraCount: Int,
    totalPromptLoraCount: Int,
    hasServerLoraList: Boolean,
    successColor: Color,
    onOpenAddDialog: () -> Unit,
    onUpdateStrength: (index: Int, strengthModel: Float, strengthClip: Float) -> Unit,
    onRemoveLora: (index: Int) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "多 LoRA 链式叠加",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (loras.isNotEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "${loras.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                FilledTonalButton(
                    onClick = onOpenAddDialog,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("添加 LoRA", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (totalPromptLoraCount > 0 && matchedLoraCount > 0 && hasServerLoraList) {
                LoraMatchSuccessChip(
                    matchedCount = matchedLoraCount,
                    totalCount = totalPromptLoraCount,
                    successColor = successColor,
                )
            }

            if (isModelOnlyMode) {
                ModeHintChip(text = "Z-Image-Turbo 使用 LoraLoaderModelOnly，仅应用 Model 权重")
            }

            if (loras.isEmpty()) {
                Text(
                    text = "未添加 LoRA。点击「添加 LoRA」从服务器列表选择或手动输入，可独立调节 Model 与 CLIP 权重。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                loras.forEachIndexed { index, lora ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = lora.name,
                                    style = AtelierPMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onRemoveLora(index) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "移除 LoRA",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            val safeModelStrength = sanitizeSliderValue(lora.strengthModel, -2.0f..2.0f)
                            val safeClipStrength = sanitizeSliderValue(lora.strengthClip, -2.0f..2.0f)

                            LabeledSliderRow(
                                label = "Model 权重",
                                valueText = String.format(Locale.US, "%.2f", safeModelStrength),
                                value = safeModelStrength,
                                valueRange = -2.0f..2.0f,
                                onValueChange = { newModel ->
                                    onUpdateStrength(index, newModel, safeClipStrength)
                                },
                            )

                            LabeledSliderRow(
                                label = if (isModelOnlyMode) "CLIP 权重（ModelOnly 忽略）" else "CLIP 权重",
                                valueText = String.format(Locale.US, "%.2f", safeClipStrength),
                                value = safeClipStrength,
                                valueRange = -2.0f..2.0f,
                                enabled = !isModelOnlyMode,
                                onValueChange = { newClip ->
                                    onUpdateStrength(index, safeModelStrength, newClip)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Img2ImgCard(
    inputImageLocalPath: String?,
    isImportingImage: Boolean,
    denoise: Float,
    batchSize: Int,
    hasBoundPromptImages: Boolean,
    onPickFromPromptGallery: () -> Unit,
    onPickFromSystemAlbum: () -> Unit,
    onClearImage: () -> Unit,
    onUpdateDenoise: (Float) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "图生图 (Img2Img)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (inputImageLocalPath != null) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "已启用参考图",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (isImportingImage) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "正在导入本地参考图像…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (inputImageLocalPath != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    AsyncImage(
                        model = File(inputImageLocalPath),
                        contentDescription = "图生图参考图预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                val safeDenoise = sanitizeSliderValue(denoise, 0.05f..1.0f)
                LabeledSliderRow(
                    label = "重绘幅度 (Denoise)",
                    valueText = String.format(Locale.US, "%.2f", safeDenoise),
                    value = safeDenoise,
                    valueRange = 0.05f..1.0f,
                    onValueChange = onUpdateDenoise,
                )

                if (batchSize > 1) {
                    ModeHintChip(text = "当前批量 $batchSize 张：批量 >1 张图生图自动接入 RepeatLatentBatch")
                }
            } else {
                Text(
                    text = "选择参考图后将自动切换为 LoadImage + VAEEncode 图生图管线（批量 >1 张图生图自动接入 RepeatLatentBatch）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = onPickFromPromptGallery) {
                    Icon(
                        imageVector = Icons.Rounded.Collections,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (hasBoundPromptImages) "从当前提示词图库选择" else "从提示词图库选择",
                    )
                }

                OutlinedButton(onClick = onPickFromSystemAlbum) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("从手机相册选择")
                }

                if (inputImageLocalPath != null) {
                    TextButton(
                        onClick = onClearImage,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("清除参考图")
                    }
                }
            }
        }
    }
}

@Composable
private fun SamplingParametersCard(
    state: StudioUiState,
    onUpdateSeed: (String) -> Unit,
    onSetRandomSeed: (Boolean) -> Unit,
    onRollConcreteSeed: () -> Unit,
    onUpdateSteps: (Int) -> Unit,
    onUpdateCfg: (Double) -> Unit,
    onUpdateSampler: (String) -> Unit,
    onUpdateScheduler: (String) -> Unit,
    onUpdateWidth: (Int) -> Unit,
    onUpdateHeight: (Int) -> Unit,
    onSwapDimensions: () -> Unit,
    onApplyAspectPreset: (AspectRatioPreset) -> Unit,
    onUpdateBatchSize: (Int) -> Unit,
    onUpdateWriteBackSeed: (Boolean) -> Unit,
    onUpdateMarkOutputNsfw: (Boolean) -> Unit,
) {
    var widthText by remember(state.width) { mutableStateOf(state.width.toString()) }
    var heightText by remember(state.height) { mutableStateOf(state.height.toString()) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "采样与画幅参数",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // Seed controls
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "随机种子 (Seed)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = state.isRandomSeed,
                            onClick = { onSetRandomSeed(!state.isRandomSeed) },
                            label = { Text("每次随机") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Casino,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                        TextButton(
                            onClick = onRollConcreteSeed,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("骰一个固定值", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                OutlinedTextField(
                    value = if (state.isRandomSeed) "" else state.seed,
                    onValueChange = {
                        if (state.isRandomSeed) onSetRandomSeed(false)
                        onUpdateSeed(it)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = AtelierPMonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    placeholder = {
                        Text(
                            text = if (state.isRandomSeed) {
                                "已开启随机模式（提交时自动生成 63-bit 种子）"
                            } else {
                                "输入整数 Seed（保留 64 位精度）"
                            },
                            style = AtelierPMonoTextStyle,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            // Steps
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val safeSteps = sanitizeSliderValue(state.steps.toFloat(), 1f..100f)
                LabeledSliderRow(
                    label = "采样步数 (Steps)",
                    valueText = "${state.steps}",
                    value = safeSteps,
                    valueRange = 1f..100f,
                    onValueChange = { if (it.isFinite()) onUpdateSteps(it.roundToInt()) },
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(8, 12, 20, 28, 40)) { presetSteps ->
                        FilterChip(
                            selected = state.steps == presetSteps,
                            onClick = { onUpdateSteps(presetSteps) },
                            label = { Text("$presetSteps 步") },
                        )
                    }
                }
            }

            // CFG
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val safeEffectiveCfg = state.effectiveCfg.takeIf { it.isFinite() }?.coerceIn(0.5, 30.0) ?: 7.0
                val safeCfgSlider = sanitizeSliderValue(safeEffectiveCfg.toFloat(), 1.0f..20.0f)
                LabeledSliderRow(
                    label = if (state.isCfgLocked) "CFG（已锁定）" else "引导系数 (CFG)",
                    valueText = String.format(Locale.US, "%.1f", safeEffectiveCfg),
                    value = safeCfgSlider,
                    valueRange = 1.0f..20.0f,
                    enabled = !state.isCfgLocked,
                    onValueChange = { if (it.isFinite()) onUpdateCfg((it * 2f).roundToInt() / 2.0) },
                )
                if (state.isCfgLocked) {
                    LockedCfgInfoChip()
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(1.0, 3.5, 5.0, 7.0, 9.0)) { presetCfg ->
                            FilterChip(
                                selected = state.cfg.isFinite() && kotlin.math.abs(state.cfg - presetCfg) < 0.05,
                                onClick = { onUpdateCfg(presetCfg) },
                                label = { Text(String.format(Locale.US, "%.1f", presetCfg)) },
                            )
                        }
                    }
                }
            }

            // Sampler & Scheduler
            ResourceDropdownField(
                label = "采样器 (Sampler)",
                value = state.sampler,
                options = state.resources.samplers,
                onValueChange = onUpdateSampler,
            )
            ResourceDropdownField(
                label = "调度器 (Scheduler)",
                value = state.scheduler,
                options = state.resources.schedulers,
                onValueChange = onUpdateScheduler,
            )

            // Dimensions + aspect ratio presets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "画幅分辨率",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }.take(4)
                            widthText = filtered
                            filtered.toIntOrNull()?.takeIf { it in 64..4096 }?.let(onUpdateWidth)
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text("宽 (Width)") },
                        singleLine = true,
                        isError = widthText.toIntOrNull()?.let { it !in 64..4096 } ?: true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    IconButton(onClick = onSwapDimensions) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "互换宽高",
                        )
                    }
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }.take(4)
                            heightText = filtered
                            filtered.toIntOrNull()?.takeIf { it in 64..4096 }?.let(onUpdateHeight)
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text("高 (Height)") },
                        singleLine = true,
                        isError = heightText.toIntOrNull()?.let { it !in 64..4096 } ?: true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(StudioViewModel.ASPECT_RATIO_PRESETS) { preset ->
                        val selected = state.width == preset.width && state.height == preset.height
                        FilterChip(
                            selected = selected,
                            onClick = { onApplyAspectPreset(preset) },
                            label = { Text("${preset.ratioLabel} (${preset.width}×${preset.height})") },
                        )
                    }
                }
            }

            // Batch size (1..8)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "批量张数 (Batch Size: ${state.batchSize})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items((1..8).toList()) { count ->
                        FilterChip(
                            selected = state.batchSize == count,
                            onClick = { onUpdateBatchSize(count) },
                            label = { Text("$count 张") },
                        )
                    }
                }
                Text(
                    text = "批量 >1 张图生图自动接入 RepeatLatentBatch",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Write-back seed switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "出图后回写 Seed 到当前提示词",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "生成成功后自动把实际使用的 64 位种子写回关联提示词记录",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.writeBackSeed,
                    onCheckedChange = onUpdateWriteBackSeed,
                )
            }

            // Output NSFW tagging switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "出图标记为 NSFW（开启 NSFW 隐藏开关时自动隐藏）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "勾选或含敏感关键词时，新入库图片自动打标并遵循全局 NSFW 隐藏规则",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.markOutputNsfw,
                    onCheckedChange = onUpdateMarkOutputNsfw,
                )
            }
        }
    }
}

@Composable
private fun StickyGenerateBar(
    state: StudioUiState,
    onGenerate: () -> Unit,
    onInterrupt: () -> Unit,
    onOpenServerSettings: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 4.dp,
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${StudioViewModel.modeDisplayName(state.mode)} · ${state.width}×${state.height}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            val safeCfg = state.effectiveCfg.takeIf { it.isFinite() }?.coerceIn(0.5, 30.0) ?: 7.0
                            append("${state.steps} 步 · CFG ")
                            append(String.format(Locale.US, "%.1f", safeCfg))
                            append(" · ×${state.batchSize}")
                            if (state.inputImageLocalPath != null) append(" · 图生图")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    state.activeServer == null -> {
                        Button(onClick = onOpenServerSettings) {
                            Text("配置服务器")
                        }
                    }
                    state.isJobActive -> {
                        OutlinedButton(
                            onClick = onInterrupt,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.StopCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("中断生成")
                        }
                    }
                    else -> {
                        Button(
                            onClick = onGenerate,
                            enabled = !state.isSubmitting,
                        ) {
                            if (state.isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("提交中…")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (state.inputImageLocalPath != null) "开始图生图" else "开始生成")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResourceDropdownField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    emptyOptionLabel: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryEditable),
            label = { Text(label) },
            placeholder = {
                Text(
                    text = emptyOptionLabel
                        ?: if (options.isNotEmpty()) "从服务端 ${options.size} 项中选择或输入" else "等待拉取或手动输入文件名",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            textStyle = AtelierPMonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
            singleLine = true,
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
        )

        val filtered = remember(value, options) {
            if (value.isBlank() || options.any { it.equals(value, ignoreCase = true) }) {
                options
            } else {
                val matches = options.filter { it.contains(value, ignoreCase = true) }
                matches.ifEmpty { options }
            }
        }

        if (filtered.isNotEmpty() || emptyOptionLabel != null) {
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 280.dp),
            ) {
                if (emptyOptionLabel != null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = emptyOptionLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                        onClick = {
                            onValueChange("")
                            expanded = false
                        },
                    )
                }
                filtered.take(120).forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option,
                                style = AtelierPMonoTextStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        onClick = {
                            onValueChange(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
) {
    val safeValue = sanitizeSliderValue(value, valueRange)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = valueText,
                style = AtelierPMonoTextStyle.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Slider(
            value = safeValue,
            onValueChange = { next ->
                if (next.isFinite()) {
                    onValueChange(next)
                }
            },
            valueRange = valueRange,
            enabled = enabled,
        )
    }
}

@Composable
private fun OptionalSliderToggle(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
        if (checked) {
            LabeledSliderRow(
                label = "强度值",
                valueText = valueText,
                value = value,
                valueRange = valueRange,
                onValueChange = onValueChange,
            )
        }
    }
}

@Composable
private fun LockedCfgInfoChip() {
    AssistChip(
        onClick = {},
        enabled = false,
        label = {
            Text(
                text = "Z-Image-Turbo 锁定 CFG = 1.0，使用 ConditioningZeroOut",
                style = MaterialTheme.typography.labelSmall,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            disabledContainerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
            disabledLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
            disabledLeadingIconContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        border = null,
    )
}

@Composable
private fun ModeHintChip(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptPickerSheet(
    prompts: List<PromptSummaryWithImages>,
    boundPromptId: String?,
    onDismiss: () -> Unit,
    onPrefillPrompt: (String) -> Unit,
    onBindPromptOnly: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(prompts, query) {
        val q = query.trim()
        if (q.isEmpty()) prompts
        else prompts.filter { item ->
            item.prompt.title.contains(q, ignoreCase = true) ||
                item.prompt.positivePrompt.contains(q, ignoreCase = true) ||
                item.prompt.baseModel.contains(q, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "选择本地提示词",
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("按标题、提示词或模型搜索…") },
                singleLine = true,
            )
            if (filtered.isEmpty()) {
                Text(
                    text = "未找到匹配的提示词条目。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { it.prompt.id }) { item ->
                        val isBound = item.prompt.id == boundPromptId
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                item.coverImage?.let { cover ->
                                    AsyncImage(
                                        model = File(cover.localPath),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(MaterialTheme.shapes.small),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.prompt.title.ifBlank { "未命名提示词" },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.prompt.positivePrompt.ifBlank { "（无正向提示词）" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    TextButton(
                                        onClick = { onPrefillPrompt(item.prompt.id) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text("载入参数")
                                    }
                                    if (!isBound) {
                                        TextButton(
                                            onClick = { onBindPromptOnly(item.prompt.id) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        ) {
                                            Text("仅关联")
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptImagePickerSheet(
    boundPromptTitle: String?,
    boundImages: List<PromptImage>,
    allPrompts: List<PromptSummaryWithImages>,
    onDismiss: () -> Unit,
    onSelectImage: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fallbackImages = remember(allPrompts) {
        allPrompts.flatMap { it.images }.distinctBy { it.localPath }
    }
    val displayImages = if (boundImages.isNotEmpty()) boundImages else fallbackImages

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (boundImages.isNotEmpty()) {
                    "当前提示词图库 · ${boundPromptTitle.orEmpty()}"
                } else {
                    "全部提示词图库"
                },
                style = MaterialTheme.typography.titleLarge,
            )
            if (boundImages.isEmpty() && boundPromptTitle != null) {
                Text(
                    text = "当前关联提示词「$boundPromptTitle」暂无图片，以下展示全部本地图库图片：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (displayImages.isEmpty()) {
                Text(
                    text = "本地提示词图库暂无图片，请点击「从手机相册选择」导入参考图。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(displayImages, key = { it.id }) { img ->
                        Surface(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onSelectImage(img.localPath) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            AsyncImage(
                                model = File(img.localPath),
                                contentDescription = "图库候选参考图",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddLoraDialog(
    availableLoras: List<String>,
    isModelOnlyMode: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, strengthModel: Float, strengthClip: Float) -> Unit,
) {
    var loraName by rememberSaveable { mutableStateOf("") }
    var strengthModel by rememberSaveable { mutableFloatStateOf(1.0f) }
    var strengthClip by rememberSaveable { mutableFloatStateOf(1.0f) }

    val safeModel = sanitizeSliderValue(strengthModel, -2.0f..2.0f)
    val safeClip = sanitizeSliderValue(strengthClip, -2.0f..2.0f)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加 LoRA") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ResourceDropdownField(
                    label = "LoRA 文件名",
                    value = loraName,
                    options = availableLoras,
                    onValueChange = { loraName = it },
                )
                LabeledSliderRow(
                    label = "Model 权重",
                    valueText = String.format(Locale.US, "%.2f", safeModel),
                    value = safeModel,
                    valueRange = -2.0f..2.0f,
                    onValueChange = { if (it.isFinite()) strengthModel = it },
                )
                LabeledSliderRow(
                    label = if (isModelOnlyMode) "CLIP 权重（ModelOnly 忽略）" else "CLIP 权重",
                    valueText = String.format(Locale.US, "%.2f", safeClip),
                    value = safeClip,
                    valueRange = -2.0f..2.0f,
                    enabled = !isModelOnlyMode,
                    onValueChange = { if (it.isFinite()) strengthClip = it },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(loraName, safeModel, safeClip) },
                enabled = loraName.isNotBlank(),
            ) {
                Text("添加")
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
private fun CustomTemplateEditorDialog(
    initialTemplate: WorkflowTemplate?,
    initialJsonFallback: String?,
    validateJson: suspend (String) -> TemplateValidationState,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (name: String, description: String, apiPromptJson: String, onError: (String) -> Unit) -> Unit,
) {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val successColor = if (isDarkTheme) StudioSuccessDark else StudioSuccessLight

    var name by rememberSaveable { mutableStateOf(initialTemplate?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(initialTemplate?.description.orEmpty()) }
    val seedJson = initialJsonFallback?.takeIf { it.isNotBlank() }
        ?: initialTemplate?.apiPromptJson.orEmpty()
    var fullJson by remember(seedJson) { mutableStateOf(seedJson) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showLargePreviewDialog by remember { mutableStateOf(false) }

    val isLargeJson = fullJson.length > SAFE_INLINE_JSON_EDITOR_CHARS
    var validation by remember(seedJson) {
        mutableStateOf<TemplateValidationState>(
            if (seedJson.isBlank()) TemplateValidationState.Empty else TemplateValidationState.Validating,
        )
    }

    LaunchedEffect(fullJson) {
        if (fullJson.isBlank()) {
            validation = TemplateValidationState.Empty
            return@LaunchedEffect
        }
        validation = TemplateValidationState.Validating
        if (fullJson != seedJson) {
            delay(150L)
        }
        validation = validateJson(fullJson)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (initialTemplate == null) "新建 API 工作流模板" else "编辑工作流模板",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        saveError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模板名称") },
                    placeholder = { Text("例如：我的高分辨率工作流") },
                    singleLine = true,
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("备注说明（可选）") },
                    singleLine = true,
                )

                TemplateValidationBanner(
                    validationState = validation,
                    successColor = successColor,
                )

                saveError?.let { err ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (isLargeJson) {
                    val formattedSize = remember(fullJson.length) {
                        formatWorkflowByteSize(fullJson.length)
                    }
                    val nodeCount = (validation as? TemplateValidationState.Valid)?.nodeCount
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = buildString {
                                        append("工作流体积较大（$formattedSize")
                                        if (nodeCount != null && nodeCount > 0) {
                                            append(" · $nodeCount 个节点")
                                        }
                                        append("），为保障流畅度已切换为摘要模式，保存将提交完整工作流")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { showLargePreviewDialog = true },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Visibility,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("查看 JSON 预览", style = MaterialTheme.typography.labelMedium)
                                }
                                TextButton(
                                    onClick = {
                                        fullJson = ""
                                        saveError = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text("清空重填", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                } else {
                    var jsonField by remember(seedJson) {
                        mutableStateOf(
                            TextFieldValue(
                                text = fullJson.take(SAFE_INLINE_JSON_EDITOR_CHARS),
                                selection = TextRange.Zero,
                            ),
                        )
                    }
                    LaunchedEffect(fullJson) {
                        if (fullJson.length <= SAFE_INLINE_JSON_EDITOR_CHARS && jsonField.text != fullJson) {
                            jsonField = TextFieldValue(
                                text = fullJson,
                                selection = TextRange.Zero,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = jsonField,
                        onValueChange = { updated ->
                            saveError = null
                            if (updated.text.length > SAFE_INLINE_JSON_EDITOR_CHARS) {
                                fullJson = updated.text
                            } else {
                                jsonField = updated
                                fullJson = updated.text
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 300.dp),
                        textStyle = AtelierPMonoTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                        label = { Text("API Format JSON") },
                        placeholder = {
                            Text(
                                text = "请在 ComfyUI 开启 Dev Mode 后使用 Save (API Format) 导出…",
                                style = AtelierPMonoTextStyle,
                            )
                        },
                        maxLines = 12,
                        isError = validation is TemplateValidationState.UiFormatError ||
                            validation is TemplateValidationState.InvalidJson,
                    )

                    Text(
                        text = "快捷插入占位符：",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StudioViewModel.TEMPLATE_PLACEHOLDERS.forEach { spec ->
                            SuggestionChip(
                                onClick = {
                                    val inserted = insertAtSelection(jsonField, spec.token)
                                    saveError = null
                                    if (inserted.text.length > SAFE_INLINE_JSON_EDITOR_CHARS) {
                                        fullJson = inserted.text
                                    } else {
                                        jsonField = inserted
                                        fullJson = inserted.text
                                    }
                                },
                                label = {
                                    Text(
                                        text = spec.token,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onDelete != null) {
                        TextButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("删除模板")
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) {
                            Text("取消")
                        }
                        Button(
                            onClick = {
                                onSave(name, description, fullJson) { err ->
                                    saveError = err
                                }
                            },
                            enabled = name.isNotBlank() && validation is TemplateValidationState.Valid,
                        ) {
                            Text("保存模板")
                        }
                    }
                }
            }
        }
    }

    if (showLargePreviewDialog && fullJson.isNotBlank()) {
        StudioWorkflowPreviewDialog(
            rawJson = fullJson,
            byteSize = fullJson.length,
            nodeCount = (validation as? TemplateValidationState.Valid)?.nodeCount,
            isOriginalPromptWorkflow = false,
            onDismiss = { showLargePreviewDialog = false },
        )
    }
}

private fun sanitizeSliderValue(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
): Float = (if (value.isFinite()) value else valueRange.start)
    .coerceIn(valueRange.start, valueRange.endInclusive)

private fun formatWorkflowByteSize(bytes: Int): String {
    val safeBytes = bytes.coerceAtLeast(0)
    return when {
        safeBytes >= 1_024 * 1_024 -> String.format(Locale.US, "%.2f MB", safeBytes / (1024.0 * 1024.0))
        safeBytes >= 1_024 -> String.format(Locale.US, "%.1f KB", safeBytes / 1024.0)
        else -> "$safeBytes B"
    }
}

private fun insertAtSelection(current: TextFieldValue, token: String): TextFieldValue {
    val start = current.selection.min.coerceIn(0, current.text.length)
    val end = current.selection.max.coerceIn(start, current.text.length)
    val newText = buildString(current.text.length + token.length) {
        append(current.text, 0, start)
        append(token)
        append(current.text, end, current.text.length)
    }
    val cursor = start + token.length
    return TextFieldValue(text = newText, selection = TextRange(cursor))
}
