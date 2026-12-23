package com.mokidor.atelierp.ui.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mokidor.atelierp.domain.comfyui.ComfyDependencyComparator
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowBuilder
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowPatcher
import com.mokidor.atelierp.domain.comfyui.LoraFuzzyMatcher
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
import com.mokidor.atelierp.domain.model.GenerationJobState
import com.mokidor.atelierp.domain.model.GenerationJobStatus
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.QueueStatus
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerResources
import com.mokidor.atelierp.domain.model.SystemStats
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySyncGateway
import com.mokidor.atelierp.domain.repository.DiscoveryFilterStore
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class AspectRatioPreset(
    val ratioLabel: String,
    val width: Int,
    val height: Int,
)

data class TemplatePlaceholderSpec(
    val token: String,
    val label: String,
    val isNumeric: Boolean,
)

sealed interface TemplateValidationState {
    data object Empty : TemplateValidationState
    data object Validating : TemplateValidationState
    data class Valid(val nodeCount: Int? = null) : TemplateValidationState
    data class UiFormatError(val message: String) : TemplateValidationState
    data class InvalidJson(val message: String) : TemplateValidationState
}

data class ServerConsoleState(
    val isVisible: Boolean = false,
    val systemStats: SystemStats? = null,
    val queueStatus: QueueStatus? = null,
    val isLoadingConsole: Boolean = false,
    val isRunningAction: Boolean = false,
    val consoleError: String? = null,
    val consoleMessage: String? = null,
    val remoteDownloadDirs: List<String> = emptyList(),
    val remoteDownloadTasks: List<RemoteDownloadTask> = emptyList(),
    val isLoadingRemoteDownloads: Boolean = false,
    val isSubmittingRemoteDownload: Boolean = false,
    val remoteDownloadError: String? = null,
    val remoteDownloadMessage: String? = null,
    val remoteWorkflows: List<ComfyRemoteWorkflowInfo> = emptyList(),
    val workflowSearchQuery: String = "",
    val isLoadingWorkflows: Boolean = false,
    val deletingWorkflowName: String? = null,
)

data class StudioUiState(
    val servers: List<ComfyServerConfig> = emptyList(),
    val activeServer: ComfyServerConfig? = null,
    val resources: ServerResources = ServerResources(),
    val isLoadingResources: Boolean = false,
    val resourceError: String? = null,

    val boundPromptId: String? = null,
    val boundPromptTitle: String? = null,
    val boundPromptIsNsfw: Boolean = false,
    val boundPromptImages: List<PromptImage> = emptyList(),
    val availablePrompts: List<PromptSummaryWithImages> = emptyList(),

    val mode: GenerationMode = GenerationMode.Z_IMAGE_TURBO,
    val unetName: String = "",
    val checkpointName: String = "",
    val clipName1: String = "",
    val clipName2: String = "",
    val genericUseDualClip: Boolean = false,
    val clipType: String = "sd3",
    val vaeName: String = "",
    val clipSkip: Int = -1,
    val shiftEnabled: Boolean = false,
    val shiftValue: Float = ComfyWorkflowBuilder.DEFAULT_Z_IMAGE_SHIFT,
    val guidanceEnabled: Boolean = false,
    val guidanceValue: Float = ComfyWorkflowBuilder.DEFAULT_FLUX_GUIDANCE,
    val genericUseNegativePrompt: Boolean = true,

    val positivePrompt: String = "",
    val negativePrompt: String = "",

    val templates: List<WorkflowTemplate> = emptyList(),
    val selectedTemplateId: String? = null,
    val customTemplateJson: String = "",
    val customTemplateByteSize: Int = 0,
    val templateValidation: TemplateValidationState = TemplateValidationState.Empty,
    val hasOriginalPromptWorkflow: Boolean = false,
    val patchOriginalWorkflow: Boolean = true,

    val loras: List<LoraSpec> = emptyList(),
    val matchedLoraCount: Int = 0,
    val totalPromptLoraCount: Int = 0,
    val missingLoraResources: List<PromptResource> = emptyList(),
    val isPushingMissingLoras: Boolean = false,

    val dependencySummary: ModelSyncSummary? = null,
    val isInspectingDependencies: Boolean = false,
    val isSyncingDependencies: Boolean = false,

    val inputImageLocalPath: String? = null,
    val isImportingImage: Boolean = false,
    val denoise: Float = 0.75f,

    val seed: String = "",
    val isRandomSeed: Boolean = true,
    val steps: Int = 20,
    val cfg: Double = 7.0,
    val sampler: String = "euler",
    val scheduler: String = "normal",
    val width: Int = 1024,
    val height: Int = 1024,
    val batchSize: Int = 1,
    val writeBackSeed: Boolean = false,
    val markOutputNsfw: Boolean = false,
    val hideNsfw: Boolean = true,

    val jobState: GenerationJobState = GenerationJobState(),
    val isSubmitting: Boolean = false,
    val workbenchError: String? = null,
    val statusNotice: String? = null,

    val console: ServerConsoleState = ServerConsoleState(),
) {
    val availableClips: List<String>
        get() = (resources.textEncoders + resources.clips).distinct()

    val effectiveCfg: Double
        get() = if (mode == GenerationMode.Z_IMAGE_TURBO) {
            ComfyWorkflowBuilder.Z_IMAGE_TURBO_LOCKED_CFG
        } else {
            cfg.takeIf { it.isFinite() }?.coerceIn(0.5, 30.0) ?: 7.0
        }

    val isCfgLocked: Boolean
        get() = mode == GenerationMode.Z_IMAGE_TURBO

    val usesNegativePrompt: Boolean
        get() = when (mode) {
            GenerationMode.Z_IMAGE_TURBO -> false
            GenerationMode.FLUX_KREA -> false
            GenerationMode.ANIME_SDXL_CHECKPOINT -> true
            GenerationMode.GENERIC_DIT -> genericUseNegativePrompt
            GenerationMode.CUSTOM_TEMPLATE -> true
        }

    val isJobActive: Boolean
        get() = jobState.status in ACTIVE_JOB_STATUSES

    companion object {
        private val ACTIVE_JOB_STATUSES = setOf(
            GenerationJobStatus.UPLOADING,
            GenerationJobStatus.QUEUED,
            GenerationJobStatus.RUNNING,
            GenerationJobStatus.DOWNLOADING,
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModel(
    private val serverRepository: ServerRepository,
    private val comfyUiRepository: ComfyUiRepository,
    private val promptRepository: PromptRepository,
    private val templateRepository: WorkflowTemplateRepository,
    private val localImageStore: LocalImageStore,
    private val generationGateway: StudioGenerationGateway,
    private val discoveryFilterStore: DiscoveryFilterStore? = null,
    private val dependencySyncGateway: DependencySyncGateway? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val boundPromptIdFlow = MutableStateFlow<String?>(null)
    private var boundPromptEntry: PromptEntry? = null
    private var lastResourceServerSignature: String? = null
    private var resourceFetchJob: Job? = null
    private var consoleAutoRefreshJob: Job? = null
    private var dependencyInspectJob: Job? = null
    private var dependencySyncJob: Job? = null
    private var remoteWorkflowsJob: Job? = null
    private var prefillJob: Job? = null
    private var templateValidationJob: Job? = null

    init {
        observeServers()
        observeActiveServer()
        observePrompts()
        observeBoundPrompt()
        observeTemplates()
        observeActiveJob()
        observeHideNsfw()
    }

    private fun observeHideNsfw() {
        val store = discoveryFilterStore ?: return
        viewModelScope.launch {
            store.hideNsfw
                .catch { emit(true) }
                .collect { hide ->
                    _uiState.update { it.copy(hideNsfw = hide) }
                }
        }
    }

    private fun observeServers() {
        viewModelScope.launch {
            serverRepository.observeServers()
                .catch { err ->
                    _uiState.update {
                        it.copy(workbenchError = "读取服务器配置失败：${UserErrorMapper.toUserMessage(err)}")
                    }
                }
                .collect { servers ->
                    _uiState.update { it.copy(servers = servers) }
                }
        }
    }

    private fun observeActiveServer() {
        viewModelScope.launch {
            serverRepository.observeActiveServer()
                .catch { err ->
                    _uiState.update {
                        it.copy(workbenchError = "读取当前服务器失败：${UserErrorMapper.toUserMessage(err)}")
                    }
                }
                .collect { server ->
                    val signature = server?.let { "${it.id}|${it.baseUrl}|${it.authType}" }
                    val serverChanged = signature != lastResourceServerSignature
                    lastResourceServerSignature = signature

                    _uiState.update { state ->
                        val updatedConsole = if (serverChanged) {
                            ServerConsoleState(
                                isVisible = state.console.isVisible && server != null,
                                remoteDownloadDirs = server?.capabilities?.colabDownloadDirs.orEmpty(),
                            )
                        } else {
                            val dirs = state.console.remoteDownloadDirs.ifEmpty {
                                server?.capabilities?.colabDownloadDirs.orEmpty()
                            }
                            state.console.copy(remoteDownloadDirs = dirs)
                        }
                        state.copy(
                            activeServer = server,
                            resources = if (server == null) ServerResources() else state.resources,
                            resourceError = if (server == null) null else state.resourceError,
                            console = updatedConsole,
                        )
                    }

                    if (server != null && serverChanged) {
                        refreshResources()
                        if (_uiState.value.console.isVisible) {
                            refreshConsole()
                            refreshRemoteWorkflows()
                            if (server.capabilities.supportsColabDownloader) {
                                refreshRemoteDownloads()
                            }
                        }
                    } else if (server == null) {
                        resourceFetchJob?.cancel()
                        consoleAutoRefreshJob?.cancel()
                        remoteWorkflowsJob?.cancel()
                        if (boundPromptEntry?.let(::promptHasInspectableDependencies) == true) {
                            inspectBoundPromptDependencies()
                        }
                    }
                }
        }
    }

    private fun observePrompts() {
        viewModelScope.launch {
            promptRepository.observePromptSummariesWithImages()
                .catch { err ->
                    _uiState.update {
                        it.copy(workbenchError = "加载提示词列表失败：${UserErrorMapper.toUserMessage(err)}")
                    }
                }
                .collect { prompts ->
                    _uiState.update { it.copy(availablePrompts = prompts) }
                }
        }
    }

    private fun observeBoundPrompt() {
        viewModelScope.launch {
            boundPromptIdFlow
                .flatMapLatest { promptId ->
                    if (promptId == null) {
                        flowOf(null)
                    } else {
                        promptRepository.observePromptWithImages(promptId)
                            .catch { err ->
                                _uiState.update {
                                    it.copy(
                                        workbenchError = "读取关联提示词失败：${UserErrorMapper.toUserMessage(err)}",
                                    )
                                }
                            }
                    }
                }
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            workbenchError = "监听关联提示词异常：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                }
                .collect { promptWithImages ->
                    val previousEntry = boundPromptEntry
                    val updatedEntry = if (boundPromptIdFlow.value == null) null else promptWithImages?.prompt
                    val depsChanged = updatedEntry != null && (
                        previousEntry == null ||
                            previousEntry.id != updatedEntry.id ||
                            previousEntry.workflowApiJson != updatedEntry.workflowApiJson ||
                            previousEntry.workflowUiJson != updatedEntry.workflowUiJson ||
                            previousEntry.resources != updatedEntry.resources
                        )
                    boundPromptEntry = updatedEntry

                    _uiState.update { state ->
                        if (updatedEntry == null || promptWithImages == null) {
                            state.copy(
                                boundPromptId = null,
                                boundPromptTitle = null,
                                boundPromptIsNsfw = false,
                                boundPromptImages = emptyList(),
                                hasOriginalPromptWorkflow = false,
                                matchedLoraCount = 0,
                                totalPromptLoraCount = 0,
                                missingLoraResources = emptyList(),
                                dependencySummary = null,
                                isInspectingDependencies = false,
                                isSyncingDependencies = false,
                            )
                        } else {
                            val base = state.copy(
                                boundPromptId = updatedEntry.id,
                                boundPromptTitle = updatedEntry.title,
                                boundPromptIsNsfw = updatedEntry.isNsfw,
                                boundPromptImages = promptWithImages.images,
                                hasOriginalPromptWorkflow = !updatedEntry.workflowApiJson.isNullOrBlank(),
                            )
                            val resourcesChanged = previousEntry == null ||
                                previousEntry.id != updatedEntry.id ||
                                previousEntry.resources != updatedEntry.resources ||
                                previousEntry.loras != updatedEntry.loras
                            if (resourcesChanged && base.resources.loras.isNotEmpty()) {
                                applyLoraMatching(
                                    state = base,
                                    prompt = updatedEntry,
                                    overwriteActiveLoras = false,
                                )
                            } else {
                                base
                            }
                        }
                    }

                    if (updatedEntry == null) {
                        dependencyInspectJob?.cancel()
                        dependencySyncJob?.cancel()
                    } else if (depsChanged) {
                        inspectBoundPromptDependencies()
                    }
                }
        }
    }

    private fun observeTemplates() {
        viewModelScope.launch {
            templateRepository.observeTemplates()
                .catch { err ->
                    _uiState.update {
                        it.copy(workbenchError = "加载工作流模板失败：${UserErrorMapper.toUserMessage(err)}")
                    }
                }
                .collect { templates ->
                    var pendingValidationJson: String? = null
                    _uiState.update { state ->
                        pendingValidationJson = null
                        val currentSelected = state.selectedTemplateId?.let { id ->
                            templates.firstOrNull { it.id == id }
                        }
                        when {
                            currentSelected != null -> state.copy(templates = templates)
                            state.selectedTemplateId != null -> state.copy(
                                templates = templates,
                                selectedTemplateId = null,
                            )
                            state.customTemplateJson.isBlank() && templates.isNotEmpty() -> {
                                val first = templates.first()
                                pendingValidationJson = first.apiPromptJson
                                state.copy(
                                    templates = templates,
                                    selectedTemplateId = first.id,
                                    customTemplateJson = first.apiPromptJson,
                                    customTemplateByteSize = first.apiPromptJson.length,
                                    templateValidation = if (first.apiPromptJson.isBlank()) {
                                        TemplateValidationState.Empty
                                    } else {
                                        TemplateValidationState.Validating
                                    },
                                )
                            }
                            else -> state.copy(templates = templates)
                        }
                    }
                    pendingValidationJson?.let { json ->
                        scheduleTemplateValidation(json = json, debounceMs = 0L)
                    }
                }
        }
    }

    private fun observeActiveJob() {
        viewModelScope.launch {
            generationGateway.activeJobState.collect { jobState ->
                _uiState.update { it.copy(jobState = jobState) }
            }
        }
    }

    fun selectServer(serverId: String) {
        viewModelScope.launch {
            runCatching { serverRepository.setActiveServer(serverId) }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(workbenchError = UserErrorMapper.toUserMessage(err))
                    }
                }
        }
    }

    fun refreshResources() {
        val server = _uiState.value.activeServer ?: return
        resourceFetchJob?.cancel()
        resourceFetchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingResources = true, resourceError = null) }
            val result = comfyUiRepository.fetchResources(server)
            result.fold(
                onSuccess = { resources ->
                    _uiState.update { state ->
                        val withDefaults = applyAutoDefaultsFromResources(
                            state.copy(
                                resources = resources,
                                isLoadingResources = false,
                                resourceError = null,
                            ),
                        )
                        val bound = boundPromptEntry
                        if (bound != null && resources.loras.isNotEmpty()) {
                            applyLoraMatching(
                                state = withDefaults,
                                prompt = bound,
                                overwriteActiveLoras = true,
                            )
                        } else {
                            withDefaults
                        }
                    }
                    if (boundPromptEntry?.let(::promptHasInspectableDependencies) == true) {
                        inspectBoundPromptDependencies()
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingResources = false,
                            resourceError = UserErrorMapper.toUserMessage(err),
                        )
                    }
                    if (boundPromptEntry?.let(::promptHasInspectableDependencies) == true) {
                        inspectBoundPromptDependencies()
                    }
                },
            )
        }
    }

    fun prefillFromPrompt(promptId: String, img2imgLocalPath: String? = null) {
        prefillJob?.cancel()
        prefillJob = viewModelScope.launch {
            val loaded = runCatching {
                withContext(Dispatchers.IO) {
                    promptRepository.getPromptWithImages(promptId)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(workbenchError = UserErrorMapper.toUserMessage(err))
                }
            }.getOrNull() ?: return@launch

            val entry = loaded.prompt
            val originalWorkflow = entry.workflowApiJson?.trim().orEmpty()
            val hasOriginalWorkflow = originalWorkflow.isNotEmpty()

            val validatedWorkflow: Pair<TemplateValidationState, Int>? = if (hasOriginalWorkflow) {
                withContext(Dispatchers.Default) {
                    validateTemplateJsonInternal(originalWorkflow) to utf8ByteLength(originalWorkflow)
                }
            } else {
                null
            }

            val sanitizedEntryLoras = entry.loras.map { it.sanitized() }
            val promptChanged = boundPromptEntry?.id != entry.id
            templateValidationJob?.cancel()
            boundPromptEntry = entry

            _uiState.update { state ->
                val trimmedSeed = entry.seed.trim()
                val hasFixedSeed = trimmedSeed.isNotEmpty() &&
                    trimmedSeed != "-1" &&
                    !trimmedSeed.equals("random", ignoreCase = true)

                val inferred = inferModeAndModel(
                    baseModel = entry.baseModel.trim(),
                    currentState = state,
                )

                val targetMode = if (hasOriginalWorkflow) {
                    GenerationMode.CUSTOM_TEMPLATE
                } else {
                    inferred.mode
                }

                val notice = when {
                    hasOriginalWorkflow && img2imgLocalPath != null ->
                        "已从「${entry.title}」载入原图工作流、参数与图生图参考图"
                    hasOriginalWorkflow ->
                        "已从「${entry.title}」自动载入原图 ComfyUI 工作流与参数"
                    img2imgLocalPath != null ->
                        "已从「${entry.title}」载入参数与图生图参考图"
                    else ->
                        "已从「${entry.title}」载入提示词与参数"
                }

                val safeCfg = entry.cfg
                    ?.takeIf { it.isFinite() }
                    ?.coerceIn(0.5, 30.0)
                    ?: state.cfg.sanitizeIn(0.5, 30.0, 7.0)

                val updated = state.copy(
                    boundPromptId = entry.id,
                    boundPromptTitle = entry.title,
                    boundPromptIsNsfw = entry.isNsfw,
                    boundPromptImages = loaded.images,
                    mode = targetMode,
                    unetName = inferred.unetName,
                    checkpointName = inferred.checkpointName,
                    positivePrompt = entry.positivePrompt,
                    negativePrompt = entry.negativePrompt,
                    selectedTemplateId = if (hasOriginalWorkflow) null else state.selectedTemplateId,
                    customTemplateJson = if (hasOriginalWorkflow) originalWorkflow else state.customTemplateJson,
                    customTemplateByteSize = validatedWorkflow?.second ?: state.customTemplateByteSize,
                    templateValidation = validatedWorkflow?.first ?: state.templateValidation,
                    hasOriginalPromptWorkflow = hasOriginalWorkflow,
                    patchOriginalWorkflow = if (hasOriginalWorkflow && promptChanged) true else state.patchOriginalWorkflow,
                    loras = sanitizedEntryLoras,
                    dependencySummary = if (promptChanged || !promptHasInspectableDependencies(entry)) {
                        null
                    } else {
                        state.dependencySummary
                    },
                    seed = if (hasFixedSeed) trimmedSeed else "",
                    isRandomSeed = if (hasOriginalWorkflow) true else !hasFixedSeed,
                    steps = entry.steps?.coerceIn(1, 150) ?: state.steps,
                    cfg = safeCfg,
                    sampler = entry.sampler.trim().ifBlank { state.sampler },
                    scheduler = entry.scheduler.trim().ifBlank { state.scheduler },
                    width = entry.width?.coerceIn(64, 4096) ?: state.width,
                    height = entry.height?.coerceIn(64, 4096) ?: state.height,
                    inputImageLocalPath = img2imgLocalPath,
                    markOutputNsfw = entry.isNsfw || NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = entry.positivePrompt,
                        tags = entry.tags,
                    ),
                    workbenchError = null,
                    statusNotice = notice,
                )
                val withDefaults = applyAutoDefaultsFromResources(updated)
                applyLoraMatching(
                    state = withDefaults,
                    prompt = entry,
                    overwriteActiveLoras = true,
                )
            }

            boundPromptIdFlow.value = entry.id
            inspectBoundPromptDependencies()
        }
    }

    fun bindPromptOnly(promptId: String) {
        viewModelScope.launch {
            val loaded = runCatching {
                withContext(Dispatchers.IO) {
                    promptRepository.getPromptWithImages(promptId)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(workbenchError = UserErrorMapper.toUserMessage(err))
                }
            }.getOrNull() ?: return@launch

            val promptChanged = boundPromptEntry?.id != loaded.prompt.id
            boundPromptEntry = loaded.prompt
            _uiState.update { state ->
                val base = state.copy(
                    boundPromptId = loaded.prompt.id,
                    boundPromptTitle = loaded.prompt.title,
                    boundPromptIsNsfw = loaded.prompt.isNsfw,
                    boundPromptImages = loaded.images,
                    dependencySummary = if (promptChanged || !promptHasInspectableDependencies(loaded.prompt)) {
                        null
                    } else {
                        state.dependencySummary
                    },
                    statusNotice = "生成结果将保存到「${loaded.prompt.title}」",
                )
                applyLoraMatching(
                    state = base,
                    prompt = loaded.prompt,
                    overwriteActiveLoras = false,
                )
            }
            boundPromptIdFlow.value = loaded.prompt.id
            inspectBoundPromptDependencies()
        }
    }

    fun unbindPrompt() {
        dependencyInspectJob?.cancel()
        dependencySyncJob?.cancel()
        boundPromptEntry = null
        boundPromptIdFlow.value = null
        _uiState.update {
            it.copy(
                boundPromptId = null,
                boundPromptTitle = null,
                boundPromptIsNsfw = false,
                boundPromptImages = emptyList(),
                hasOriginalPromptWorkflow = false,
                matchedLoraCount = 0,
                totalPromptLoraCount = 0,
                missingLoraResources = emptyList(),
                dependencySummary = null,
                isInspectingDependencies = false,
                isSyncingDependencies = false,
            )
        }
    }

    fun inspectBoundPromptDependencies() {
        val prompt = boundPromptEntry
        if (prompt == null || !promptHasInspectableDependencies(prompt)) {
            dependencyInspectJob?.cancel()
            _uiState.update {
                it.copy(
                    dependencySummary = null,
                    isInspectingDependencies = false,
                )
            }
            return
        }

        val targetPromptId = prompt.id
        val server = _uiState.value.activeServer
        dependencyInspectJob?.cancel()
        dependencyInspectJob = viewModelScope.launch {
            _uiState.update { it.copy(isInspectingDependencies = true) }

            val summary = if (dependencySyncGateway != null) {
                val result = runCatching {
                    dependencySyncGateway.inspectPromptDependencies(prompt = prompt, server = server)
                }.getOrElse { Result.failure(it) }

                result.fold(
                    onSuccess = { it },
                    onFailure = { err ->
                        buildFallbackDependencySummary(
                            prompt = prompt,
                            serverResources = _uiState.value.resources,
                            activeTasks = _uiState.value.console.remoteDownloadTasks,
                            skippedReason = UserErrorMapper.toUserMessage(err),
                        )
                    },
                )
            } else {
                val activeTasks = if (server != null && server.capabilities.supportsColabDownloader) {
                    comfyUiRepository.listRemoteDownloadTasks(server)
                        .getOrNull()
                        ?: _uiState.value.console.remoteDownloadTasks
                } else {
                    _uiState.value.console.remoteDownloadTasks
                }
                buildFallbackDependencySummary(
                    prompt = prompt,
                    serverResources = _uiState.value.resources,
                    activeTasks = activeTasks,
                    skippedReason = if (server == null) "未配置 ComfyUI 服务器，暂无法核验已安装状态" else null,
                )
            }

            if (boundPromptEntry?.id != targetPromptId) return@launch

            _uiState.update {
                it.copy(
                    dependencySummary = summary?.takeIf { s -> s.totalCount > 0 },
                    isInspectingDependencies = false,
                )
            }
        }
    }

    fun syncAllMissingDependencies() {
        val prompt = boundPromptEntry
        val promptId = prompt?.id ?: _uiState.value.boundPromptId
        if (prompt == null || promptId.isNullOrBlank()) {
            _uiState.update { it.copy(statusNotice = "当前未关联提示词或工作流，暂无可检测的依赖。") }
            return
        }
        if (_uiState.value.isSyncingDependencies) return

        dependencySyncJob?.cancel()
        dependencySyncJob = viewModelScope.launch {
            _uiState.update { it.copy(isSyncingDependencies = true, workbenchError = null) }

            if (dependencySyncGateway != null) {
                val result = runCatching {
                    dependencySyncGateway.syncPromptDependencies(
                        promptId = promptId,
                        discoverySite = null,
                        forceTriggerDownloads = true,
                    )
                }
                result.fold(
                    onSuccess = { summary ->
                        val message = summary.toUserSummaryMessage(collectedWithWorkflow = false)
                        _uiState.update { state ->
                            state.copy(
                                isSyncingDependencies = false,
                                dependencySummary = summary.takeIf { it.totalCount > 0 } ?: state.dependencySummary,
                                statusNotice = message,
                            )
                        }
                        if (boundPromptIdFlow.value == promptId) {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    promptRepository.getPromptWithImages(promptId)?.prompt
                                }
                            }.getOrNull()
                                ?.let { refreshed -> boundPromptEntry = refreshed }
                        }
                        if (_uiState.value.activeServer?.capabilities?.supportsColabDownloader == true) {
                            refreshRemoteDownloads(silent = true)
                        }
                        if (summary.failedToTrigger.isEmpty()) {
                            inspectBoundPromptDependencies()
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isSyncingDependencies = false,
                                workbenchError = "工作流依赖检测与同步失败：${UserErrorMapper.toUserMessage(err)}",
                            )
                        }
                    },
                )
                return@launch
            }

            // Fallback path when DependencySyncGateway is not wired
            val server = _uiState.value.activeServer
            if (server == null) {
                _uiState.update {
                    it.copy(
                        isSyncingDependencies = false,
                        statusNotice = "未配置 ComfyUI 服务器，请先配置服务器后再检测下载。",
                    )
                }
                return@launch
            }

            val latestResources = comfyUiRepository.fetchResources(server)
                .getOrNull()
                ?: _uiState.value.resources
            val activeTasks = if (server.capabilities.supportsColabDownloader) {
                comfyUiRepository.listRemoteDownloadTasks(server)
                    .getOrNull()
                    ?: _uiState.value.console.remoteDownloadTasks
            } else {
                emptyList()
            }
            val classified = buildFallbackDependencySummary(
                prompt = prompt,
                serverResources = latestResources,
                activeTasks = activeTasks,
            )
            if (classified == null || classified.totalCount == 0) {
                _uiState.update {
                    it.copy(
                        isSyncingDependencies = false,
                        dependencySummary = null,
                        statusNotice = "未检测到需要下载的模型或编码器依赖",
                    )
                }
                return@launch
            }

            if (!server.capabilities.supportsColabDownloader) {
                val summary = classified.copy(skippedReason = "当前 ComfyUI 服务器未检测到远程下载扩展")
                _uiState.update {
                    it.copy(
                        isSyncingDependencies = false,
                        dependencySummary = summary,
                        statusNotice = summary.toUserSummaryMessage(collectedWithWorkflow = false),
                    )
                }
                return@launch
            }

            val availableDirs = _uiState.value.console.remoteDownloadDirs.ifEmpty {
                server.capabilities.colabDownloadDirs
            }
            val pushedItems = mutableListOf<DependencyCheckItem>()
            val failedItems = mutableListOf<DependencyCheckItem>()
            val stillUnresolved = classified.unresolved.toMutableList()
            var firstSubmitError: String? = null
            for (item in classified.triggered) {
                val url = item.resource.downloadUrl?.trim().orEmpty()
                if (url.isEmpty()) {
                    stillUnresolved.add(item.copy(status = DependencyInstallStatus.UNRESOLVED))
                    continue
                }
                val targetDir = ModelDirMapper.resolveTargetDir(item.subdir, availableDirs)
                val fileName = item.resource.fileName.trim().ifBlank { null }
                val submit = comfyUiRepository.submitRemoteDownload(
                    server = server,
                    url = url,
                    targetDir = targetDir,
                    filename = fileName,
                )
                submit.fold(
                    onSuccess = { task ->
                        pushedItems.add(
                            item.copy(
                                status = DependencyInstallStatus.QUEUED,
                                activeTaskId = task.id,
                            ),
                        )
                    },
                    onFailure = { err ->
                        if (firstSubmitError == null) {
                            firstSubmitError = UserErrorMapper.toUserMessage(err)
                        }
                        failedItems.add(item.copy(status = DependencyInstallStatus.MISSING_WITH_URL))
                    },
                )
            }

            val failureReason = if (failedItems.isNotEmpty()) {
                val firstErrorMsg = firstSubmitError?.takeIf { it.isNotBlank() } ?: "请检查服务器日志"
                "${failedItems.size} 个缺失依赖提交下载失败（$firstErrorMsg）"
            } else {
                null
            }
            val finalSummary = ModelSyncSummary(
                alreadyInstalled = classified.alreadyInstalled,
                alreadyQueued = classified.alreadyQueued,
                triggered = pushedItems,
                unresolved = stillUnresolved,
                skippedReason = failureReason,
                failedToTrigger = failedItems,
            )
            _uiState.update {
                it.copy(
                    isSyncingDependencies = false,
                    dependencySummary = finalSummary,
                    statusNotice = finalSummary.toUserSummaryMessage(collectedWithWorkflow = false),
                )
            }
            if (pushedItems.isNotEmpty()) {
                refreshRemoteDownloads(silent = true)
            }
            if (failedItems.isEmpty()) {
                inspectBoundPromptDependencies()
            }
        }
    }

    fun pushManualDependencyDownload(
        resource: PromptResource,
        manualUrl: String,
        targetSubdir: String,
    ) {
        val trimmedUrl = manualUrl.trim()
        if (trimmedUrl.isEmpty() ||
            (!trimmedUrl.startsWith("http://", ignoreCase = true) && !trimmedUrl.startsWith("https://", ignoreCase = true))
        ) {
            _uiState.update { it.copy(workbenchError = "请输入以 http:// 或 https:// 开头的有效模型下载链接。") }
            return
        }
        val server = _uiState.value.activeServer
        if (server == null) {
            _uiState.update { it.copy(workbenchError = "请先配置并选择一个 ComfyUI 服务器。") }
            return
        }
        if (!server.capabilities.supportsColabDownloader) {
            _uiState.update { it.copy(workbenchError = "当前 ComfyUI 服务器未检测到远程下载扩展，无法推送后台下载。") }
            return
        }

        val resolvedSubdir = ModelDirMapper.normalizeSubdir(targetSubdir)
            ?: targetSubdir.trim().removePrefix("models/").trim('/')
                .ifBlank { ComfyDependencyComparator.resolveSubdir(resource) }
        val promptId = boundPromptEntry?.id ?: _uiState.value.boundPromptId

        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingDependencies = true, workbenchError = null) }
            val result = if (dependencySyncGateway != null && !promptId.isNullOrBlank()) {
                runCatching {
                    dependencySyncGateway.pushManualDependencyDownload(
                        promptId = promptId,
                        resource = resource,
                        manualUrl = trimmedUrl,
                        targetSubdir = resolvedSubdir,
                    )
                }.getOrElse { Result.failure(it) }
            } else {
                val availableDirs = _uiState.value.console.remoteDownloadDirs.ifEmpty {
                    server.capabilities.colabDownloadDirs
                }
                val targetDir = ModelDirMapper.resolveTargetDir(resolvedSubdir, availableDirs)
                val fileName = resource.fileName.trim().ifBlank {
                    resource.name.trim().takeIf { it.contains('.') }
                }
                comfyUiRepository.submitRemoteDownload(
                    server = server,
                    url = trimmedUrl,
                    targetDir = targetDir,
                    filename = fileName,
                )
            }

            result.fold(
                onSuccess = { task ->
                    val displayName = resource.fileName.trim()
                        .ifBlank { resource.name.trim() }
                        .ifBlank { task.filename }
                    _uiState.update {
                        it.copy(
                            isSyncingDependencies = false,
                            statusNotice = "已推送「$displayName」到 models/$resolvedSubdir 后台下载",
                        )
                    }
                    if (!promptId.isNullOrBlank() && boundPromptIdFlow.value == promptId) {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                promptRepository.getPromptWithImages(promptId)?.prompt
                            }
                        }.getOrNull()
                            ?.let { refreshed -> boundPromptEntry = refreshed }
                    }
                    refreshRemoteDownloads(silent = true)
                    inspectBoundPromptDependencies()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSyncingDependencies = false,
                            workbenchError = "手动推送下载失败：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                },
            )
        }
    }

    private fun promptHasInspectableDependencies(prompt: PromptEntry): Boolean =
        !prompt.workflowApiJson.isNullOrBlank() ||
            !prompt.workflowUiJson.isNullOrBlank() ||
            prompt.resources.isNotEmpty()

    private suspend fun buildFallbackDependencySummary(
        prompt: PromptEntry,
        serverResources: ServerResources,
        activeTasks: List<RemoteDownloadTask>,
        skippedReason: String? = null,
    ): ModelSyncSummary? = withContext(Dispatchers.Default) {
        val extracted = WorkflowDependencyExtractor.extract(
            workflowApiJson = prompt.workflowApiJson,
            workflowUiJson = prompt.workflowUiJson,
        )
        val merged = WorkflowDependencyExtractor.mergeWithExternalResources(
            externalResources = prompt.resources,
            workflowResources = extracted,
        )
        if (merged.isEmpty()) return@withContext null
        val classified = ComfyDependencyComparator.classify(
            resources = merged,
            serverResources = serverResources,
            activeTasks = activeTasks,
        )
        if (!skippedReason.isNullOrBlank() && classified.skippedReason.isNullOrBlank()) {
            classified.copy(skippedReason = skippedReason)
        } else {
            classified
        }
    }

    fun setPatchOriginalWorkflow(enabled: Boolean) {
        _uiState.update { it.copy(patchOriginalWorkflow = enabled) }
    }

    fun pushMissingLorasDownload() {
        val state = _uiState.value
        val server = state.activeServer
        if (server == null) {
            _uiState.update { it.copy(workbenchError = "请先配置并选择一个 ComfyUI 服务器。") }
            return
        }
        if (!server.capabilities.supportsColabDownloader) {
            _uiState.update {
                it.copy(statusNotice = "当前服务器未启用远程下载扩展，请复制文件名或打开外部链接下载。")
            }
            return
        }
        val downloadable = state.missingLoraResources.filter { !it.downloadUrl.isNullOrBlank() }
        if (downloadable.isEmpty()) {
            _uiState.update {
                it.copy(statusNotice = "缺失的 LoRA 暂未提供可直接下载的链接。")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isPushingMissingLoras = true, workbenchError = null) }
            val availableDirs = state.console.remoteDownloadDirs.ifEmpty {
                server.capabilities.colabDownloadDirs
            }
            var successCount = 0
            var failCount = 0
            var lastError: String? = null

            for (res in downloadable) {
                val url = res.downloadUrl?.trim().orEmpty()
                if (url.isEmpty()) continue
                val dirType = res.type.ifBlank { res.suggestedSubdir.orEmpty() }.ifBlank { "LORA" }
                val targetDir = ModelDirMapper.resolveTargetDir(dirType, availableDirs)
                val filename = res.fileName.trim().ifBlank { null }
                val submitResult = comfyUiRepository.submitRemoteDownload(
                    server = server,
                    url = url,
                    targetDir = targetDir,
                    filename = filename,
                )
                submitResult.fold(
                    onSuccess = { successCount++ },
                    onFailure = { err ->
                        failCount++
                        lastError = UserErrorMapper.toUserMessage(err)
                    },
                )
            }

            _uiState.update { current ->
                when {
                    successCount > 0 && failCount == 0 -> current.copy(
                        isPushingMissingLoras = false,
                        statusNotice = "已推送 $successCount 个缺失 LoRA 到服务器后台下载（完成后点击刷新即可自动匹配）",
                    )
                    successCount > 0 && failCount > 0 -> current.copy(
                        isPushingMissingLoras = false,
                        statusNotice = "已推送 $successCount 个 LoRA，另有 $failCount 个提交失败",
                        workbenchError = lastError,
                    )
                    else -> current.copy(
                        isPushingMissingLoras = false,
                        workbenchError = lastError ?: "未能推送任何缺失 LoRA 下载任务。",
                    )
                }
            }

            if (successCount > 0) {
                refreshRemoteDownloads(silent = true)
            }
        }
    }

    fun showStatusNotice(message: String) {
        _uiState.update { it.copy(statusNotice = message) }
    }

    fun selectMode(mode: GenerationMode) {
        var pendingValidationJson: String? = null
        _uiState.update { state ->
            pendingValidationJson = null
            val next = state.copy(mode = mode, workbenchError = null)
            val withTemplate = if (
                mode == GenerationMode.CUSTOM_TEMPLATE &&
                next.selectedTemplateId == null &&
                next.customTemplateJson.isBlank() &&
                next.templates.isNotEmpty()
            ) {
                val first = next.templates.first()
                pendingValidationJson = first.apiPromptJson
                next.copy(
                    selectedTemplateId = first.id,
                    customTemplateJson = first.apiPromptJson,
                    customTemplateByteSize = first.apiPromptJson.length,
                    templateValidation = if (first.apiPromptJson.isBlank()) {
                        TemplateValidationState.Empty
                    } else {
                        TemplateValidationState.Validating
                    },
                )
            } else {
                next
            }
            applyAutoDefaultsFromResources(withTemplate)
        }
        pendingValidationJson?.let { json ->
            scheduleTemplateValidation(json = json, debounceMs = 0L)
        }
    }

    fun updateUnetName(value: String) = _uiState.update { it.copy(unetName = value) }
    fun updateCheckpointName(value: String) = _uiState.update { it.copy(checkpointName = value) }
    fun updateClipName1(value: String) = _uiState.update { it.copy(clipName1 = value) }
    fun updateClipName2(value: String) = _uiState.update { it.copy(clipName2 = value) }
    fun updateGenericUseDualClip(enabled: Boolean) {
        _uiState.update { state ->
            applyAutoDefaultsFromResources(state.copy(genericUseDualClip = enabled))
        }
    }

    fun updateClipType(value: String) = _uiState.update { it.copy(clipType = value) }
    fun updateVaeName(value: String) = _uiState.update { it.copy(vaeName = value) }
    fun updateClipSkip(clipSkip: Int) {
        val clamped = clipSkip.coerceIn(-4, -1)
        _uiState.update { it.copy(clipSkip = clamped) }
    }

    fun updateShiftEnabled(enabled: Boolean) = _uiState.update { it.copy(shiftEnabled = enabled) }
    fun updateShiftValue(value: Float) {
        val safe = value.takeIf { it.isFinite() }?.coerceIn(0.5f, 10.0f) ?: return
        _uiState.update { it.copy(shiftValue = safe) }
    }

    fun updateGuidanceEnabled(enabled: Boolean) = _uiState.update { it.copy(guidanceEnabled = enabled) }
    fun updateGuidanceValue(value: Float) {
        val safe = value.takeIf { it.isFinite() }?.coerceIn(0.0f, 10.0f) ?: return
        _uiState.update { it.copy(guidanceValue = safe) }
    }

    fun updateGenericUseNegativePrompt(enabled: Boolean) =
        _uiState.update { it.copy(genericUseNegativePrompt = enabled) }

    fun updatePositivePrompt(value: String) = _uiState.update { it.copy(positivePrompt = value) }
    fun updateNegativePrompt(value: String) = _uiState.update { it.copy(negativePrompt = value) }

    fun selectTemplate(templateId: String) {
        val template = _uiState.value.templates.firstOrNull { it.id == templateId } ?: return
        templateValidationJob?.cancel()
        _uiState.update {
            it.copy(
                selectedTemplateId = template.id,
                customTemplateJson = template.apiPromptJson,
                customTemplateByteSize = template.apiPromptJson.length,
                templateValidation = if (template.apiPromptJson.isBlank()) {
                    TemplateValidationState.Empty
                } else {
                    TemplateValidationState.Validating
                },
                hasOriginalPromptWorkflow = false,
                workbenchError = null,
            )
        }
        scheduleTemplateValidation(json = template.apiPromptJson, debounceMs = 0L)
    }

    fun updateCustomTemplateJson(json: String) {
        templateValidationJob?.cancel()
        if (json.isBlank()) {
            _uiState.update {
                it.copy(
                    customTemplateJson = json,
                    customTemplateByteSize = 0,
                    templateValidation = TemplateValidationState.Empty,
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                customTemplateJson = json,
                customTemplateByteSize = json.length,
                templateValidation = TemplateValidationState.Validating,
            )
        }
        scheduleTemplateValidation(json = json, debounceMs = TEMPLATE_VALIDATION_DEBOUNCE_MS)
    }

    private fun scheduleTemplateValidation(json: String, debounceMs: Long) {
        templateValidationJob?.cancel()
        if (json.isBlank()) {
            _uiState.update { current ->
                if (current.customTemplateJson == json) {
                    current.copy(
                        customTemplateByteSize = 0,
                        templateValidation = TemplateValidationState.Empty,
                    )
                } else {
                    current
                }
            }
            return
        }
        templateValidationJob = viewModelScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            val (validation, byteSize) = withContext(Dispatchers.Default) {
                validateTemplateJsonInternal(json) to utf8ByteLength(json)
            }
            _uiState.update { current ->
                if (current.customTemplateJson == json) {
                    current.copy(
                        customTemplateByteSize = byteSize,
                        templateValidation = validation,
                    )
                } else {
                    current
                }
            }
        }
    }

    suspend fun validateTemplateJson(rawJson: String): TemplateValidationState =
        withContext(Dispatchers.Default) {
            validateTemplateJsonInternal(rawJson)
        }

    private fun validateTemplateJsonInternal(rawJson: String): TemplateValidationState {
        if (rawJson.isBlank()) return TemplateValidationState.Empty
        val result = validateWorkflowOrTemplate(rawJson)
        return result.fold(
            onSuccess = { nodeCount -> TemplateValidationState.Valid(nodeCount = nodeCount) },
            onFailure = { err ->
                when (err) {
                    is AppError.UiWorkflowFormatError -> TemplateValidationState.UiFormatError(err.userMessage)
                    else -> TemplateValidationState.InvalidJson(UserErrorMapper.toUserMessage(err))
                }
            },
        )
    }

    private fun validateWorkflowOrTemplate(rawJson: String): Result<Int?> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(AppError.InvalidWorkflowJson(details = "工作流 JSON 内容为空"))
        }
        if (!containsKnownTemplatePlaceholder(trimmed)) {
            return ComfyWorkflowPatcher.validateWorkflowGraph(trimmed).map { it }
        }
        return runCatching {
            val dummyRequest = GenerationRequest(
                serverId = "validation",
                mode = GenerationMode.CUSTOM_TEMPLATE,
                positivePrompt = "test",
                negativePrompt = "",
                seed = "1",
                customTemplateJson = trimmed,
            )
            ComfyWorkflowBuilder.build(dummyRequest).promptGraph.size
        }
    }

    private fun containsKnownTemplatePlaceholder(rawJson: String): Boolean =
        KNOWN_TEMPLATE_PLACEHOLDERS.any { rawJson.contains(it) }

    private fun applyLoraMatching(
        state: StudioUiState,
        prompt: PromptEntry,
        overwriteActiveLoras: Boolean,
    ): StudioUiState {
        val matchResult = LoraFuzzyMatcher.match(prompt, state.resources.loras)
        val totalCount = matchResult.matchedLoras.size + matchResult.missingResources.size
        val nextLoras = when {
            !overwriteActiveLoras -> state.loras
            state.resources.loras.isEmpty() -> prompt.loras
            else -> matchResult.matchedLoras
        }.map { it.sanitized() }
        return state.copy(
            loras = nextLoras,
            matchedLoraCount = if (state.resources.loras.isEmpty()) 0 else matchResult.matchedLoras.size,
            totalPromptLoraCount = totalCount,
            missingLoraResources = matchResult.missingResources,
        )
    }

    fun saveCustomTemplate(
        name: String,
        description: String,
        json: String,
        editingId: String? = null,
        onResult: (Result<WorkflowTemplate>) -> Unit = {},
    ) = saveWorkflowTemplate(
        existingId = editingId,
        name = name,
        description = description,
        apiPromptJson = json,
        onResult = onResult,
    )

    fun saveWorkflowTemplate(
        existingId: String?,
        name: String,
        description: String,
        apiPromptJson: String,
        onResult: (Result<WorkflowTemplate>) -> Unit = {},
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            onResult(Result.failure(AppError.Unknown(userMessage = "请输入模板名称")))
            return
        }
        val trimmedJson = apiPromptJson.trim()

        viewModelScope.launch {
            val (validationResult, byteSize) = withContext(Dispatchers.Default) {
                validateWorkflowOrTemplate(trimmedJson) to utf8ByteLength(trimmedJson)
            }
            val validationError = validationResult.exceptionOrNull()
            if (validationError != null) {
                onResult(Result.failure(validationError))
                return@launch
            }
            val validatedNodeCount = validationResult.getOrNull()

            val duplicate = runCatching {
                withContext(Dispatchers.IO) {
                    templateRepository.findDuplicateByContent(
                        apiPromptJson = trimmedJson,
                        excludeId = existingId,
                    )
                }
            }.getOrNull()
            if (duplicate != null) {
                val duplicateMessage = "已存在相同内容的本地模板：「${duplicate.name}」，禁止重复保存"
                _uiState.update { it.copy(workbenchError = duplicateMessage) }
                onResult(Result.failure(AppError.Unknown(userMessage = duplicateMessage)))
                return@launch
            }

            val now = System.currentTimeMillis()
            val existing = existingId?.let { id -> _uiState.value.templates.firstOrNull { it.id == id } }
            val template = WorkflowTemplate(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = trimmedName,
                description = description.trim(),
                apiPromptJson = trimmedJson,
                createdAt = existing?.createdAt?.takeIf { it > 0L } ?: now,
                updatedAt = now,
            )
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    templateRepository.saveTemplate(template)
                }
            }
            result.onSuccess { saved ->
                templateValidationJob?.cancel()
                _uiState.update {
                    it.copy(
                        selectedTemplateId = saved.id,
                        customTemplateJson = saved.apiPromptJson,
                        customTemplateByteSize = byteSize,
                        templateValidation = TemplateValidationState.Valid(nodeCount = validatedNodeCount),
                        workbenchError = null,
                        statusNotice = "已保存模板「${saved.name}」",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(workbenchError = UserErrorMapper.toUserMessage(err)) }
            }
            onResult(result)
        }
    }

    fun deleteWorkflowTemplate(templateId: String) {
        val targetName = _uiState.value.templates.firstOrNull { it.id == templateId }?.name
        viewModelScope.launch {
            runCatching { templateRepository.deleteTemplate(templateId) }
                .onSuccess {
                    val message = if (!targetName.isNullOrBlank()) {
                        "已删除本地模板「$targetName」"
                    } else {
                        "已删除工作流模板"
                    }
                    _uiState.update { state ->
                        val updatedConsole = if (state.console.isVisible) {
                            state.console.copy(
                                consoleError = null,
                                consoleMessage = message,
                            )
                        } else {
                            state.console
                        }
                        if (state.selectedTemplateId == templateId) {
                            templateValidationJob?.cancel()
                            state.copy(
                                selectedTemplateId = null,
                                customTemplateJson = "",
                                customTemplateByteSize = 0,
                                templateValidation = TemplateValidationState.Empty,
                                statusNotice = message,
                                console = updatedConsole,
                            )
                        } else {
                            state.copy(
                                statusNotice = message,
                                console = updatedConsole,
                            )
                        }
                    }
                }
                .onFailure { err ->
                    val errMsg = UserErrorMapper.toUserMessage(err)
                    _uiState.update { state ->
                        state.copy(
                            workbenchError = errMsg,
                            console = if (state.console.isVisible) {
                                state.console.copy(consoleError = errMsg)
                            } else {
                                state.console
                            },
                        )
                    }
                }
        }
    }

    fun addLora(
        name: String,
        strengthModel: Float = 1.0f,
        strengthClip: Float = 1.0f,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val safeModel = strengthModel.sanitizeIn(-2.0f, 2.0f, 1.0f)
        val safeClip = strengthClip.sanitizeIn(-2.0f, 2.0f, 1.0f)
        _uiState.update { state ->
            state.copy(
                loras = state.loras + LoraSpec(
                    name = trimmed,
                    strengthModel = safeModel,
                    strengthClip = safeClip,
                ),
            )
        }
    }

    fun updateLoraStrength(index: Int, strengthModel: Float, strengthClip: Float) {
        _uiState.update { state ->
            if (index !in state.loras.indices) return@update state
            val updated = state.loras.toMutableList()
            val current = updated[index]
            updated[index] = current.copy(
                strengthModel = strengthModel.takeIf { it.isFinite() }?.coerceIn(-2.0f, 2.0f)
                    ?: current.strengthModel.sanitizeIn(-2.0f, 2.0f, 1.0f),
                strengthClip = strengthClip.takeIf { it.isFinite() }?.coerceIn(-2.0f, 2.0f)
                    ?: current.strengthClip.sanitizeIn(-2.0f, 2.0f, 1.0f),
            )
            state.copy(loras = updated)
        }
    }

    fun removeLora(index: Int) {
        _uiState.update { state ->
            if (index !in state.loras.indices) return@update state
            state.copy(loras = state.loras.filterIndexed { i, _ -> i != index })
        }
    }

    fun selectReferenceImagePath(localPath: String?) {
        _uiState.update { it.copy(inputImageLocalPath = localPath, workbenchError = null) }
    }

    fun importReferenceImageFromUri(uriString: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingImage = true, workbenchError = null) }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    localImageStore.copyFromUriString(uriString)
                }
            }
            result.fold(
                onSuccess = { stored ->
                    _uiState.update {
                        it.copy(
                            inputImageLocalPath = stored.localPath,
                            isImportingImage = false,
                            statusNotice = "已载入图生图参考图",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isImportingImage = false,
                            workbenchError = "无法导入所选图片：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                },
            )
        }
    }

    fun clearReferenceImage() {
        _uiState.update { it.copy(inputImageLocalPath = null) }
    }

    fun updateDenoise(value: Float) {
        val safe = value.takeIf { it.isFinite() }?.coerceIn(0.05f, 1.0f) ?: return
        _uiState.update { it.copy(denoise = safe) }
    }

    fun updateSeed(value: String) {
        val cleaned = value.filter { it.isDigit() || it == '-' }.take(20)
        _uiState.update { it.copy(seed = cleaned) }
    }

    fun setRandomSeedEnabled(enabled: Boolean) {
        _uiState.update { it.copy(isRandomSeed = enabled) }
    }

    fun rollConcreteSeed() {
        val rolled = ComfyWorkflowBuilder.resolveSeed("")
        _uiState.update { it.copy(seed = rolled, isRandomSeed = false) }
    }

    fun applySeedFromLastJob() {
        val actual = _uiState.value.jobState.actualSeed.trim()
        if (actual.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    seed = actual,
                    isRandomSeed = false,
                    statusNotice = "已填入上次生成种子：$actual",
                )
            }
        }
    }

    fun updateSteps(steps: Int) {
        _uiState.update { it.copy(steps = steps.coerceIn(1, 150)) }
    }

    fun updateCfg(cfg: Double) {
        if (_uiState.value.mode == GenerationMode.Z_IMAGE_TURBO) return
        val safe = cfg.takeIf { it.isFinite() }?.coerceIn(0.5, 30.0) ?: return
        _uiState.update { it.copy(cfg = safe) }
    }

    fun updateSampler(value: String) = _uiState.update { it.copy(sampler = value) }
    fun updateScheduler(value: String) = _uiState.update { it.copy(scheduler = value) }

    fun updateWidth(width: Int) {
        _uiState.update { it.copy(width = width.coerceIn(64, 4096)) }
    }

    fun updateHeight(height: Int) {
        _uiState.update { it.copy(height = height.coerceIn(64, 4096)) }
    }

    fun swapDimensions() {
        _uiState.update { it.copy(width = it.height, height = it.width) }
    }

    fun applyAspectRatioPreset(preset: AspectRatioPreset) {
        _uiState.update { it.copy(width = preset.width, height = preset.height) }
    }

    fun updateBatchSize(batchSize: Int) {
        _uiState.update { it.copy(batchSize = batchSize.coerceIn(1, 8)) }
    }

    fun updateWriteBackSeed(enabled: Boolean) {
        _uiState.update { it.copy(writeBackSeed = enabled) }
    }

    fun setMarkOutputNsfw(enabled: Boolean) {
        _uiState.update { it.copy(markOutputNsfw = enabled) }
    }

    fun submitGeneration() {
        val state = _uiState.value
        if (state.isSubmitting) return
        val server = state.activeServer
        if (server == null) {
            _uiState.update { it.copy(workbenchError = "请先配置并启用一个 ComfyUI 服务器。") }
            return
        }

        val resolvedMarkNsfw = state.markOutputNsfw || NsfwContentDetector.isPromptLikelyNsfw(
            positivePrompt = state.positivePrompt,
            tags = boundPromptEntry?.tags.orEmpty(),
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    workbenchError = null,
                    markOutputNsfw = resolvedMarkNsfw,
                )
            }

            val validationError = validateRequestState(state)
            if (validationError != null) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        workbenchError = validationError,
                    )
                }
                return@launch
            }

            val targetPromptId = state.boundPromptId ?: run {
                val now = System.currentTimeMillis()
                val autoEntry = PromptEntry(
                    id = UUID.randomUUID().toString(),
                    title = buildAutoPromptTitle(state.positivePrompt, state.mode),
                    positivePrompt = state.positivePrompt,
                    negativePrompt = if (state.usesNegativePrompt) state.negativePrompt else "",
                    baseModel = activeBaseModelName(state),
                    loras = state.loras.filter { it.name.isNotBlank() }.map { it.sanitized() },
                    seed = if (state.isRandomSeed) "" else state.seed.trim(),
                    steps = state.steps,
                    cfg = state.effectiveCfg,
                    sampler = state.sampler.trim().ifBlank { "euler" },
                    scheduler = state.scheduler.trim().ifBlank { "normal" },
                    width = state.width,
                    height = state.height,
                    createdAt = now,
                    updatedAt = now,
                    isNsfw = resolvedMarkNsfw,
                )
                val savedResult = runCatching { promptRepository.upsertPrompt(autoEntry) }
                val saveError = savedResult.exceptionOrNull()
                if (saveError != null) {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            workbenchError = "无法创建关联提示词条目：${UserErrorMapper.toUserMessage(saveError)}",
                        )
                    }
                    return@launch
                }
                val saved = savedResult.getOrThrow()
                boundPromptEntry = saved
                boundPromptIdFlow.value = saved.id
                _uiState.update {
                    it.copy(
                        boundPromptId = saved.id,
                        boundPromptTitle = saved.title,
                        boundPromptIsNsfw = saved.isNsfw,
                    )
                }
                saved.id
            }

            val request = buildGenerationRequest(
                state = state.copy(markOutputNsfw = resolvedMarkNsfw),
                serverId = server.id,
                promptId = targetPromptId,
            )

            val result = generationGateway.submitGeneration(request)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            workbenchError = null,
                            statusNotice = "已提交生成任务到 ${server.alias}",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            workbenchError = UserErrorMapper.toUserMessage(err),
                        )
                    }
                },
            )
        }
    }

    fun interruptActiveJob() {
        viewModelScope.launch {
            generationGateway.interruptActiveJob().fold(
                onSuccess = {
                    _uiState.update { it.copy(statusNotice = "已发送中断请求") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(workbenchError = UserErrorMapper.toUserMessage(err)) }
                },
            )
        }
    }

    fun openConsole() {
        val server = _uiState.value.activeServer ?: return
        _uiState.update {
            it.copy(
                console = it.console.copy(
                    isVisible = true,
                    consoleError = null,
                    consoleMessage = null,
                    remoteDownloadDirs = it.console.remoteDownloadDirs.ifEmpty {
                        server.capabilities.colabDownloadDirs
                    },
                ),
            )
        }
        refreshConsole()
        refreshRemoteWorkflows()
        if (server.capabilities.supportsColabDownloader) {
            refreshRemoteDownloads()
            startConsoleAutoRefreshLoop()
        }
    }

    fun closeConsole() {
        consoleAutoRefreshJob?.cancel()
        consoleAutoRefreshJob = null
        remoteWorkflowsJob?.cancel()
        remoteWorkflowsJob = null
        _uiState.update {
            it.copy(console = it.console.copy(isVisible = false))
        }
    }

    fun refreshRemoteWorkflows(silent: Boolean = false) {
        val server = _uiState.value.activeServer ?: return
        remoteWorkflowsJob?.cancel()
        remoteWorkflowsJob = viewModelScope.launch {
            if (!silent) {
                _uiState.update {
                    it.copy(
                        console = it.console.copy(
                            isLoadingWorkflows = true,
                            consoleError = null,
                        ),
                    )
                }
            }
            val result = comfyUiRepository.listRemoteWorkflows(server)
            result.fold(
                onSuccess = { workflows ->
                    val sorted = workflows.sortedWith(
                        compareByDescending<ComfyRemoteWorkflowInfo> {
                            it.modifiedAtEpochSec?.takeIf { ts -> ts.isFinite() } ?: Double.NEGATIVE_INFINITY
                        }.thenBy { it.name.lowercase() },
                    )
                    _uiState.update { state ->
                        state.copy(
                            console = state.console.copy(
                                isLoadingWorkflows = false,
                                remoteWorkflows = sorted,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            console = state.console.copy(
                                isLoadingWorkflows = false,
                                consoleError = if (silent) {
                                    state.console.consoleError
                                } else {
                                    "拉取远端工作流列表失败：${UserErrorMapper.toUserMessage(err)}"
                                },
                            ),
                        )
                    }
                },
            )
        }
    }

    fun updateWorkflowSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(console = state.console.copy(workflowSearchQuery = query))
        }
    }

    fun deleteRemoteWorkflow(fileName: String) {
        val server = _uiState.value.activeServer ?: return
        val target = fileName.trim()
            .replace('\\', '/')
            .trimStart('/')
            .removePrefix("workflows/")
            .trimStart('/')
        if (target.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    console = state.console.copy(
                        deletingWorkflowName = target,
                        consoleError = null,
                        consoleMessage = null,
                    ),
                )
            }
            val result = comfyUiRepository.deleteRemoteWorkflow(server, target)
            result.fold(
                onSuccess = {
                    val displayName = target.substringAfterLast('/')
                    _uiState.update { state ->
                        state.copy(
                            console = state.console.copy(
                                deletingWorkflowName = null,
                                remoteWorkflows = state.console.remoteWorkflows.filterNot { info ->
                                    val normalizedPath = info.path
                                        .trim()
                                        .replace('\\', '/')
                                        .trimStart('/')
                                        .removePrefix("workflows/")
                                        .trimStart('/')
                                    normalizedPath == target || info.path == target || info.name == target
                                },
                                consoleMessage = "已从 ComfyUI 删除远端工作流「$displayName」",
                            ),
                        )
                    }
                    refreshRemoteWorkflows(silent = true)
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            console = state.console.copy(
                                deletingWorkflowName = null,
                                consoleError = "删除远端工作流失败：${UserErrorMapper.toUserMessage(err)}",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun refreshConsole() {
        val server = _uiState.value.activeServer ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    console = it.console.copy(
                        isLoadingConsole = true,
                        consoleError = null,
                    ),
                )
            }
            val statsDeferred = async { comfyUiRepository.fetchSystemStats(server) }
            val queueDeferred = async { comfyUiRepository.fetchQueueStatus(server) }
            val statsResult = statsDeferred.await()
            val queueResult = queueDeferred.await()

            val firstFailure = statsResult.exceptionOrNull() ?: queueResult.exceptionOrNull()
            _uiState.update { state ->
                state.copy(
                    console = state.console.copy(
                        isLoadingConsole = false,
                        systemStats = statsResult.getOrNull() ?: state.console.systemStats,
                        queueStatus = queueResult.getOrNull() ?: state.console.queueStatus,
                        consoleError = firstFailure?.let { UserErrorMapper.toUserMessage(it) },
                    ),
                )
            }
        }
    }

    fun freeVram() {
        val server = _uiState.value.activeServer ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    console = it.console.copy(
                        isRunningAction = true,
                        consoleError = null,
                        consoleMessage = null,
                    ),
                )
            }
            val result = comfyUiRepository.freeVram(
                server = server,
                unloadModels = true,
                freeMemory = true,
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            console = it.console.copy(
                                isRunningAction = false,
                                consoleMessage = "已请求释放显存并卸载模型缓存",
                            ),
                        )
                    }
                    refreshConsole()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            console = it.console.copy(
                                isRunningAction = false,
                                consoleError = UserErrorMapper.toUserMessage(err),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun interruptServer() {
        val server = _uiState.value.activeServer ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    console = it.console.copy(
                        isRunningAction = true,
                        consoleError = null,
                        consoleMessage = null,
                    ),
                )
            }
            val result = comfyUiRepository.interrupt(server)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            console = it.console.copy(
                                isRunningAction = false,
                                consoleMessage = "已向 ComfyUI 发送中断当前任务指令",
                            ),
                        )
                    }
                    refreshConsole()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            console = it.console.copy(
                                isRunningAction = false,
                                consoleError = UserErrorMapper.toUserMessage(err),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun refreshRemoteDownloads(silent: Boolean = false) {
        val server = _uiState.value.activeServer ?: return
        if (!server.capabilities.supportsColabDownloader) return

        viewModelScope.launch {
            if (!silent) {
                _uiState.update {
                    it.copy(
                        console = it.console.copy(
                            isLoadingRemoteDownloads = true,
                            remoteDownloadError = null,
                        ),
                    )
                }
            }
            val dirsDeferred = async { comfyUiRepository.listColabDownloaderDirs(server) }
            val tasksDeferred = async { comfyUiRepository.listRemoteDownloadTasks(server) }
            val dirsResult = dirsDeferred.await()
            val tasksResult = tasksDeferred.await()

            val failure = tasksResult.exceptionOrNull() ?: dirsResult.exceptionOrNull()
            _uiState.update { state ->
                val resolvedDirs = dirsResult.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?: state.console.remoteDownloadDirs.ifEmpty {
                        server.capabilities.colabDownloadDirs
                    }
                state.copy(
                    console = state.console.copy(
                        isLoadingRemoteDownloads = false,
                        remoteDownloadDirs = resolvedDirs,
                        remoteDownloadTasks = tasksResult.getOrNull() ?: state.console.remoteDownloadTasks,
                        remoteDownloadError = if (silent && failure != null) {
                            state.console.remoteDownloadError
                        } else {
                            failure?.let { UserErrorMapper.toUserMessage(it) }
                        },
                    ),
                )
            }
        }
    }

    fun submitRemoteDownload(url: String, targetDir: String, filename: String?) {
        val server = _uiState.value.activeServer ?: return
        if (!server.capabilities.supportsColabDownloader) return

        val trimmedUrl = url.trim()
        val trimmedDir = targetDir.trim()
        if (trimmedUrl.isEmpty() || trimmedDir.isEmpty()) {
            _uiState.update {
                it.copy(
                    console = it.console.copy(
                        remoteDownloadError = "请输入下载链接并选择目标目录。",
                    ),
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    console = it.console.copy(
                        isSubmittingRemoteDownload = true,
                        remoteDownloadError = null,
                        remoteDownloadMessage = null,
                    ),
                )
            }
            val result = comfyUiRepository.submitRemoteDownload(
                server = server,
                url = trimmedUrl,
                targetDir = trimmedDir,
                filename = filename?.trim()?.ifBlank { null },
            )
            result.fold(
                onSuccess = { task ->
                    _uiState.update { state ->
                        val updatedTasks = listOf(task) +
                            state.console.remoteDownloadTasks.filterNot { existing ->
                                if (task.id.isNotBlank()) {
                                    existing.id == task.id
                                } else {
                                    existing.url == task.url && existing.targetDir == task.targetDir
                                }
                            }
                        state.copy(
                            console = state.console.copy(
                                isSubmittingRemoteDownload = false,
                                remoteDownloadTasks = updatedTasks,
                                remoteDownloadMessage = "已提交远程下载任务（目标：$trimmedDir）",
                            ),
                        )
                    }
                    refreshRemoteDownloads(silent = true)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            console = it.console.copy(
                                isSubmittingRemoteDownload = false,
                                remoteDownloadError = UserErrorMapper.toUserMessage(err),
                            ),
                        )
                    }
                },
            )
        }
    }

    fun dismissWorkbenchError() = _uiState.update { it.copy(workbenchError = null) }
    fun dismissResourceError() = _uiState.update { it.copy(resourceError = null) }
    fun dismissStatusNotice() = _uiState.update { it.copy(statusNotice = null) }
    fun dismissConsoleFeedback() {
        _uiState.update {
            it.copy(
                console = it.console.copy(
                    consoleError = null,
                    consoleMessage = null,
                    remoteDownloadError = null,
                    remoteDownloadMessage = null,
                ),
            )
        }
    }

    private fun startConsoleAutoRefreshLoop() {
        consoleAutoRefreshJob?.cancel()
        consoleAutoRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(4_000L)
                val current = _uiState.value
                val server = current.activeServer
                if (!current.console.isVisible || server == null || !server.capabilities.supportsColabDownloader) {
                    break
                }
                refreshRemoteDownloads(silent = true)
            }
        }
    }

    private suspend fun validateRequestState(state: StudioUiState): String? {
        if (state.width < 64 || state.height < 64) {
            return "图像宽高不能小于 64 px。"
        }
        if (state.steps < 1) {
            return "采样步数必须大于等于 1。"
        }
        return when (state.mode) {
            GenerationMode.Z_IMAGE_TURBO -> when {
                state.unetName.isBlank() -> "请选择 Z-Image-Turbo 的 UNET 模型。"
                state.clipName1.isBlank() -> "请选择 Text Encoder / CLIP 模型。"
                state.vaeName.isBlank() -> "请选择 VAE 模型。"
                else -> null
            }
            GenerationMode.FLUX_KREA -> when {
                state.unetName.isBlank() -> "请选择 FLUX Krea 的 UNET 模型。"
                state.clipName1.isBlank() || state.clipName2.isBlank() ->
                    "FLUX Krea 需要同时选择 Dual CLIP 1 与 CLIP 2。"
                state.vaeName.isBlank() -> "请选择 VAE 模型。"
                else -> null
            }
            GenerationMode.ANIME_SDXL_CHECKPOINT -> when {
                state.checkpointName.isBlank() -> "请选择 Checkpoint 主模型。"
                else -> null
            }
            GenerationMode.GENERIC_DIT -> when {
                state.unetName.isBlank() -> "请选择 DiT UNET 模型。"
                state.clipName1.isBlank() -> "请选择 CLIP 1 模型。"
                state.genericUseDualClip && state.clipName2.isBlank() -> "双 CLIP 模式下请选择 CLIP 2 模型。"
                state.vaeName.isBlank() -> "请选择 VAE 模型。"
                else -> null
            }
            GenerationMode.CUSTOM_TEMPLATE -> {
                if (state.customTemplateJson.isBlank()) {
                    "请先选择或编写自定义 API 工作流模板 JSON。"
                } else {
                    val result = withContext(Dispatchers.Default) {
                        validateWorkflowOrTemplate(state.customTemplateJson)
                    }
                    result.exceptionOrNull()?.let { UserErrorMapper.toUserMessage(it) }
                }
            }
        }
    }

    private fun buildGenerationRequest(
        state: StudioUiState,
        serverId: String,
        promptId: String,
    ): GenerationRequest {
        val safeShift = state.shiftValue.sanitizeIn(0.5f, 10.0f, ComfyWorkflowBuilder.DEFAULT_Z_IMAGE_SHIFT)
        val safeGuidance = state.guidanceValue.sanitizeIn(0.0f, 10.0f, ComfyWorkflowBuilder.DEFAULT_FLUX_GUIDANCE)
        val effectiveShift: Float? = when (state.mode) {
            GenerationMode.Z_IMAGE_TURBO -> safeShift
            GenerationMode.FLUX_KREA, GenerationMode.GENERIC_DIT ->
                if (state.shiftEnabled) safeShift else null
            else -> null
        }
        val effectiveGuidance: Float? = when (state.mode) {
            GenerationMode.FLUX_KREA -> safeGuidance
            GenerationMode.GENERIC_DIT -> if (state.guidanceEnabled) safeGuidance else null
            else -> null
        }
        val effectiveClipType = when (state.mode) {
            GenerationMode.Z_IMAGE_TURBO -> "lumina2"
            GenerationMode.FLUX_KREA -> "flux"
            else -> state.clipType.trim().ifBlank { "sd3" }
        }
        return GenerationRequest(
            promptId = promptId,
            serverId = serverId,
            mode = state.mode,
            positivePrompt = state.positivePrompt,
            negativePrompt = if (state.usesNegativePrompt) state.negativePrompt else "",
            useNegativePrompt = state.usesNegativePrompt,
            unetName = state.unetName.trim(),
            checkpointName = state.checkpointName.trim(),
            clipName1 = state.clipName1.trim(),
            clipName2 = state.clipName2.trim(),
            useDualClip = when (state.mode) {
                GenerationMode.FLUX_KREA -> true
                GenerationMode.GENERIC_DIT -> state.genericUseDualClip
                else -> false
            },
            clipType = effectiveClipType,
            vaeName = state.vaeName.trim(),
            clipSkip = state.clipSkip,
            loras = state.loras.filter { it.name.isNotBlank() }.map { it.sanitized() },
            seed = if (state.isRandomSeed) "" else state.seed.trim(),
            steps = state.steps.coerceAtLeast(1),
            cfg = state.effectiveCfg,
            sampler = state.sampler.trim().ifBlank { "euler" },
            scheduler = state.scheduler.trim().ifBlank { "normal" },
            width = state.width.coerceIn(64, 4096),
            height = state.height.coerceIn(64, 4096),
            batchSize = state.batchSize.coerceIn(1, 8),
            shift = effectiveShift,
            guidance = effectiveGuidance,
            inputImageLocalPath = state.inputImageLocalPath,
            denoise = state.denoise.sanitizeIn(0.05f, 1.0f, 0.75f),
            customTemplateId = if (state.mode == GenerationMode.CUSTOM_TEMPLATE) state.selectedTemplateId else null,
            customTemplateJson = if (state.mode == GenerationMode.CUSTOM_TEMPLATE) state.customTemplateJson else null,
            writeBackSeed = state.writeBackSeed,
            patchOriginalWorkflow = state.patchOriginalWorkflow,
            markOutputNsfw = state.markOutputNsfw || NsfwContentDetector.isPromptLikelyNsfw(
                positivePrompt = state.positivePrompt,
                tags = boundPromptEntry?.tags.orEmpty(),
            ),
        )
    }

    private fun applyAutoDefaultsFromResources(state: StudioUiState): StudioUiState {
        val res = state.resources
        val clips = state.availableClips

        val unet = state.unetName.ifBlank {
            when (state.mode) {
                GenerationMode.Z_IMAGE_TURBO -> pickMatching(
                    res.diffusionModels,
                    listOf("z_image", "z-image", "zimage", "turbo"),
                )
                GenerationMode.FLUX_KREA -> pickMatching(
                    res.diffusionModels,
                    listOf("flux", "krea"),
                )
                else -> res.diffusionModels.firstOrNull().orEmpty()
            }
        }
        val ckpt = state.checkpointName.ifBlank { res.checkpoints.firstOrNull().orEmpty() }
        val clip1 = state.clipName1.ifBlank {
            when (state.mode) {
                GenerationMode.Z_IMAGE_TURBO -> pickMatching(clips, listOf("qwen", "lumina", "gemma"))
                GenerationMode.FLUX_KREA -> pickMatching(clips, listOf("t5", "clip_l"))
                else -> clips.firstOrNull().orEmpty()
            }
        }
        val needsDualClip = state.mode == GenerationMode.FLUX_KREA ||
            (state.mode == GenerationMode.GENERIC_DIT && state.genericUseDualClip)
        val clip2 = if (needsDualClip && state.clipName2.isBlank()) {
            val remaining = clips.filterNot { it == clip1 }
            when (state.mode) {
                GenerationMode.FLUX_KREA -> pickMatching(remaining, listOf("clip_l", "t5"))
                    .ifBlank { clips.firstOrNull().orEmpty() }
                else -> remaining.firstOrNull() ?: clips.firstOrNull().orEmpty()
            }
        } else {
            state.clipName2
        }
        val vae = if (state.vaeName.isBlank() && state.mode != GenerationMode.ANIME_SDXL_CHECKPOINT) {
            pickMatching(res.vaes, listOf("ae", "flux", "sd3"))
        } else {
            state.vaeName
        }
        val sampler = state.sampler.ifBlank {
            pickMatching(res.samplers, listOf("euler"))
        }
        val scheduler = state.scheduler.ifBlank {
            pickMatching(res.schedulers, listOf("normal", "simple"))
        }
        val clipType = if (state.clipType.isBlank() && res.clipTypes.isNotEmpty()) {
            pickMatching(res.clipTypes, listOf("sd3", "flux", "lumina2"))
        } else {
            state.clipType
        }

        return state.copy(
            unetName = unet,
            checkpointName = ckpt,
            clipName1 = clip1,
            clipName2 = clip2,
            vaeName = vae,
            sampler = sampler,
            scheduler = scheduler,
            clipType = clipType,
        )
    }

    private data class InferredModelTarget(
        val mode: GenerationMode,
        val unetName: String,
        val checkpointName: String,
    )

    private fun inferModeAndModel(
        baseModel: String,
        currentState: StudioUiState,
    ): InferredModelTarget {
        if (baseModel.isBlank()) {
            return InferredModelTarget(
                mode = currentState.mode,
                unetName = currentState.unetName,
                checkpointName = currentState.checkpointName,
            )
        }
        val lower = baseModel.lowercase()
        val matchedCkpt = currentState.resources.checkpoints.firstOrNull {
            it.equals(baseModel, ignoreCase = true) || it.contains(baseModel, ignoreCase = true)
        }
        val matchedUnet = currentState.resources.diffusionModels.firstOrNull {
            it.equals(baseModel, ignoreCase = true) || it.contains(baseModel, ignoreCase = true)
        }

        return when {
            lower.contains("z_image") || lower.contains("z-image") || lower.contains("zimage") -> {
                InferredModelTarget(
                    mode = GenerationMode.Z_IMAGE_TURBO,
                    unetName = matchedUnet ?: baseModel,
                    checkpointName = currentState.checkpointName,
                )
            }
            lower.contains("flux") || lower.contains("krea") -> {
                InferredModelTarget(
                    mode = GenerationMode.FLUX_KREA,
                    unetName = matchedUnet ?: baseModel,
                    checkpointName = currentState.checkpointName,
                )
            }
            matchedCkpt != null -> {
                InferredModelTarget(
                    mode = GenerationMode.ANIME_SDXL_CHECKPOINT,
                    unetName = currentState.unetName,
                    checkpointName = matchedCkpt,
                )
            }
            matchedUnet != null -> {
                val targetMode = if (currentState.mode in setOf(
                        GenerationMode.Z_IMAGE_TURBO,
                        GenerationMode.FLUX_KREA,
                        GenerationMode.GENERIC_DIT,
                    )
                ) {
                    currentState.mode
                } else {
                    GenerationMode.GENERIC_DIT
                }
                InferredModelTarget(
                    mode = targetMode,
                    unetName = matchedUnet,
                    checkpointName = currentState.checkpointName,
                )
            }
            lower.contains("qwen") || lower.contains("wan") || lower.contains("chroma") || lower.contains("moss") -> {
                InferredModelTarget(
                    mode = GenerationMode.GENERIC_DIT,
                    unetName = baseModel,
                    checkpointName = currentState.checkpointName,
                )
            }
            lower.contains("sdxl") || lower.contains("pony") || lower.contains("illustrious") ||
                lower.contains("noob") || lower.contains("anime") -> {
                InferredModelTarget(
                    mode = GenerationMode.ANIME_SDXL_CHECKPOINT,
                    unetName = currentState.unetName,
                    checkpointName = baseModel,
                )
            }
            currentState.mode == GenerationMode.ANIME_SDXL_CHECKPOINT -> {
                InferredModelTarget(
                    mode = currentState.mode,
                    unetName = currentState.unetName,
                    checkpointName = baseModel,
                )
            }
            else -> {
                InferredModelTarget(
                    mode = currentState.mode,
                    unetName = baseModel,
                    checkpointName = currentState.checkpointName,
                )
            }
        }
    }

    private fun pickMatching(candidates: List<String>, keywords: List<String>): String {
        if (candidates.isEmpty()) return ""
        for (keyword in keywords) {
            val match = candidates.firstOrNull { it.contains(keyword, ignoreCase = true) }
            if (match != null) return match
        }
        return candidates.first()
    }

    private fun activeBaseModelName(state: StudioUiState): String = when (state.mode) {
        GenerationMode.ANIME_SDXL_CHECKPOINT -> state.checkpointName.trim()
        GenerationMode.CUSTOM_TEMPLATE -> state.templates
            .firstOrNull { it.id == state.selectedTemplateId }
            ?.name
            .orEmpty()
        else -> state.unetName.trim()
    }

    private fun buildAutoPromptTitle(positivePrompt: String, mode: GenerationMode): String {
        val cleaned = positivePrompt
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isNotEmpty()) {
            return if (cleaned.length > 28) "${cleaned.take(28)}…" else cleaned
        }
        return "工作台生成 · ${modeDisplayName(mode)}"
    }

    companion object {
        private const val TEMPLATE_VALIDATION_DEBOUNCE_MS = 220L

        private val KNOWN_TEMPLATE_PLACEHOLDERS: List<String> = listOf(
            ComfyWorkflowBuilder.PLACEHOLDER_POSITIVE,
            ComfyWorkflowBuilder.PLACEHOLDER_NEGATIVE,
            ComfyWorkflowBuilder.PLACEHOLDER_SEED,
            ComfyWorkflowBuilder.PLACEHOLDER_WIDTH,
            ComfyWorkflowBuilder.PLACEHOLDER_HEIGHT,
            ComfyWorkflowBuilder.PLACEHOLDER_STEPS,
            ComfyWorkflowBuilder.PLACEHOLDER_CFG,
            ComfyWorkflowBuilder.PLACEHOLDER_BATCH_SIZE,
            ComfyWorkflowBuilder.PLACEHOLDER_SAMPLER,
            ComfyWorkflowBuilder.PLACEHOLDER_SCHEDULER,
            ComfyWorkflowBuilder.PLACEHOLDER_IMAGE,
            ComfyWorkflowBuilder.PLACEHOLDER_DENOISE,
        )

        val ASPECT_RATIO_PRESETS: List<AspectRatioPreset> = listOf(
            AspectRatioPreset("1:1", 1024, 1024),
            AspectRatioPreset("3:4", 896, 1152),
            AspectRatioPreset("4:3", 1152, 896),
            AspectRatioPreset("2:3", 832, 1216),
            AspectRatioPreset("3:2", 1216, 832),
            AspectRatioPreset("9:16", 768, 1344),
            AspectRatioPreset("16:9", 1344, 768),
        )

        val TEMPLATE_PLACEHOLDERS: List<TemplatePlaceholderSpec> = listOf(
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_POSITIVE, "正向提示词", false),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_NEGATIVE, "反向提示词", false),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_SEED, "种子", true),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_WIDTH, "宽度", true),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_HEIGHT, "高度", true),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_STEPS, "步数", true),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_CFG, "CFG", true),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_BATCH_SIZE, "批量", true),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_SAMPLER, "采样器", false),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_SCHEDULER, "调度器", false),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_IMAGE, "参考图", false),
            TemplatePlaceholderSpec(ComfyWorkflowBuilder.PLACEHOLDER_DENOISE, "重绘幅度", true),
        )

        fun modeDisplayName(mode: GenerationMode): String = when (mode) {
            GenerationMode.Z_IMAGE_TURBO -> "Z-Image-Turbo"
            GenerationMode.FLUX_KREA -> "FLUX Krea"
            GenerationMode.ANIME_SDXL_CHECKPOINT -> "Anime / SDXL"
            GenerationMode.GENERIC_DIT -> "通用 DiT"
            GenerationMode.CUSTOM_TEMPLATE -> "自定义模板"
        }

        fun modeSubtitle(mode: GenerationMode): String = when (mode) {
            GenerationMode.Z_IMAGE_TURBO -> "UNET + lumina2 CLIP + AuraFlow Shift + 锁定 CFG 1.0"
            GenerationMode.FLUX_KREA -> "UNET + DualCLIP(flux) + FluxGuidance + ConditioningZeroOut"
            GenerationMode.ANIME_SDXL_CHECKPOINT -> "Checkpoint + 可选外部 VAE + CLIP Skip + 完整正反向"
            GenerationMode.GENERIC_DIT -> "Moss / Qwen-Image / Wan / Chroma · 动态 clipType"
            GenerationMode.CUSTOM_TEMPLATE -> "本地 API Format 工作流模板 + 12 占位符替换"
        }

        fun factory(
            serverRepository: ServerRepository,
            comfyUiRepository: ComfyUiRepository,
            promptRepository: PromptRepository,
            templateRepository: WorkflowTemplateRepository,
            localImageStore: LocalImageStore,
            generationGateway: StudioGenerationGateway,
            discoveryFilterStore: DiscoveryFilterStore? = null,
            dependencySyncGateway: DependencySyncGateway? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(StudioViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return StudioViewModel(
                    serverRepository = serverRepository,
                    comfyUiRepository = comfyUiRepository,
                    promptRepository = promptRepository,
                    templateRepository = templateRepository,
                    localImageStore = localImageStore,
                    generationGateway = generationGateway,
                    discoveryFilterStore = discoveryFilterStore,
                    dependencySyncGateway = dependencySyncGateway,
                ) as T
            }
        }
    }
}

private fun Double.sanitizeIn(min: Double, max: Double, fallback: Double): Double =
    takeIf { it.isFinite() }?.coerceIn(min, max) ?: fallback

private fun Float.sanitizeIn(min: Float, max: Float, fallback: Float): Float =
    takeIf { it.isFinite() }?.coerceIn(min, max) ?: fallback

private fun LoraSpec.sanitized(): LoraSpec = copy(
    strengthModel = strengthModel.sanitizeIn(-2.0f, 2.0f, 1.0f),
    strengthClip = strengthClip.sanitizeIn(-2.0f, 2.0f, 1.0f),
)

private fun utf8ByteLength(text: String): Int {
    var count = 0
    var i = 0
    val len = text.length
    while (i < len) {
        val code = text[i].code
        when {
            code <= 0x7F -> count += 1
            code <= 0x7FF -> count += 2
            Character.isHighSurrogate(text[i]) && i + 1 < len && Character.isLowSurrogate(text[i + 1]) -> {
                count += 4
                i++
            }
            else -> count += 3
        }
        i++
    }
    return count
}
