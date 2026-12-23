package com.mokidor.atelierp.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mokidor.atelierp.domain.comfyui.ComfyDependencyComparator
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowBuilder
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DuplicateMatch
import com.mokidor.atelierp.domain.model.DuplicateResolutionAction
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.model.ServerResources
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.ParameterTextParser
import com.mokidor.atelierp.domain.parser.PngMetadataParser
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySyncGateway
import com.mokidor.atelierp.domain.repository.DiscoveryFilterStore
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.StoredImageFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * UI state exposed by [LibraryViewModel] for the offline prompt library screen.
 * Uses lightweight [PromptSummaryWithImages] so large workflow JSON payloads are never
 * loaded into the list memory.
 */
data class LibraryUiState(
    val searchQuery: String = "",
    val selectedTag: String? = null,
    val selectedBaseModel: String? = null,
    val sortOrder: PromptSortOrder = PromptSortOrder.UPDATED_DESC,
    val allTags: List<String> = emptyList(),
    val allBaseModels: List<String> = emptyList(),
    val prompts: List<PromptSummaryWithImages> = emptyList(),
    val totalCount: Int = 0,
    val hideNsfw: Boolean = true,
    val hiddenNsfwPromptCount: Int = 0,
    val isSelectionMode: Boolean = false,
    val selectedPromptIds: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val userMessage: String? = null,
) {
    val hasActiveFilters: Boolean
        get() = searchQuery.isNotBlank() || selectedTag != null || selectedBaseModel != null
}

/**
 * Live ComfyUI dependency inspection & sync state for the currently opened prompt in [PromptDetailScreen].
 */
data class PromptDependencyUiState(
    val promptId: String? = null,
    val isInspecting: Boolean = false,
    val isSyncing: Boolean = false,
    val summary: ModelSyncSummary? = null,
    val errorMessage: String? = null,
)

/**
 * Detail view wrapper preserving both the safe-mode-filtered [PromptWithImages]
 * and the count of NSFW images hidden while safe mode is active.
 */
data class PromptDetailViewData(
    val promptWithImages: PromptWithImages,
    val hiddenNsfwImageCount: Int = 0,
)

/**
 * Optional prefill payload when opening [PromptEditorScreen] from an external share or quick action.
 */
data class PromptEditorPrefill(
    val title: String = "",
    val positivePrompt: String = "",
    val negativePrompt: String = "",
    val tags: List<String> = emptyList(),
    val baseModel: String = "",
    val loras: List<LoraSpec> = emptyList(),
    val seed: String = "",
    val steps: Int? = null,
    val cfg: Double? = null,
    val sampler: String = "",
    val scheduler: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val sourceUrl: String = "",
    val notes: String = "",
    val pendingImageUris: List<String> = emptyList(),
    val workflowApiJson: String? = null,
    val workflowUiJson: String? = null,
    val resources: List<PromptResource> = emptyList(),
    val isNsfw: Boolean = false,
)

private data class FilterCriteria(
    val rawQuery: String,
    val debouncedQuery: String,
    val selectedTag: String?,
    val selectedBaseModel: String?,
    val sortOrder: PromptSortOrder,
)

private data class TransientState(
    val isBusy: Boolean = false,
    val userMessage: String? = null,
)

private data class SelectionState(
    val isSelectionMode: Boolean = false,
    val selectedPromptIds: Set<String> = emptySet(),
)

private data class LibrarySnapshot(
    val allPrompts: List<PromptSummaryWithImages>,
    val allTags: List<String>,
    val allBaseModels: List<String>,
    val loaded: Boolean,
)

private data class ImageImportOutcome(
    val importedCount: Int,
    val failedCount: Int,
    val capturedWorkflowFromPng: Boolean,
)

@OptIn(FlowPreview::class)
class LibraryViewModel(
    private val promptRepository: PromptRepository,
    private val localImageStore: LocalImageStore,
    private val serverRepository: ServerRepository? = null,
    private val comfyUiRepository: ComfyUiRepository? = null,
    private val discoveryFilterStore: DiscoveryFilterStore? = null,
    private val dependencySyncGateway: DependencySyncGateway? = null,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _selectedTag = MutableStateFlow<String?>(null)
    private val _selectedBaseModel = MutableStateFlow<String?>(null)
    private val _sortOrder = MutableStateFlow(PromptSortOrder.UPDATED_DESC)
    private val _transient = MutableStateFlow(TransientState())
    private val _selectionState = MutableStateFlow(SelectionState())
    private val _fallbackHideNsfw = MutableStateFlow(true)
    private val _dependencySyncState = MutableStateFlow(PromptDependencyUiState())
    val dependencySyncState: StateFlow<PromptDependencyUiState> = _dependencySyncState.asStateFlow()

    private val _navigateToPromptEvent = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 4,
    )
    val navigateToPromptEvent: SharedFlow<String> = _navigateToPromptEvent.asSharedFlow()

    private val latestAllPrompts = MutableStateFlow<List<PromptSummaryWithImages>>(emptyList())
    private var inspectDependenciesJob: Job? = null
    private val pendingStorageWarning = AtomicReference<String?>(null)

    init {
        viewModelScope.launch {
            promptRepository.storageWarnings
                .catch { /* ignore warning stream failure */ }
                .collect { warning ->
                    val trimmed = warning.trim()
                    if (trimmed.isNotEmpty()) {
                        pendingStorageWarning.set(trimmed)
                        _transient.update { current ->
                            val existing = current.userMessage?.trim().orEmpty()
                            val combined = when {
                                existing.isEmpty() || existing == trimmed -> trimmed
                                existing.contains(trimmed) -> existing
                                else -> "$existing；$trimmed"
                            }
                            current.copy(userMessage = combined)
                        }
                    }
                }
        }
    }

    val activeComfyServer: StateFlow<ComfyServerConfig?> = (
        serverRepository?.observeActiveServer() ?: flowOf(null)
        )
        .catch { emit(null) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null,
        )

    val hideNsfw: StateFlow<Boolean> = (
        discoveryFilterStore?.hideNsfw ?: _fallbackHideNsfw
        )
        .catch { emit(true) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = true,
        )

    private val debouncedQueryFlow: Flow<String> = _searchQuery.debounce { query ->
        if (query.isBlank()) 0L else SEARCH_DEBOUNCE_MS
    }

    private val filterCriteriaFlow: Flow<FilterCriteria> = combine(
        _searchQuery,
        debouncedQueryFlow,
        _selectedTag,
        _selectedBaseModel,
        _sortOrder,
    ) { rawQuery, debouncedQuery, tag, baseModel, sortOrder ->
        FilterCriteria(
            rawQuery = rawQuery,
            debouncedQuery = debouncedQuery,
            selectedTag = tag,
            selectedBaseModel = baseModel,
            sortOrder = sortOrder,
        )
    }

    private val librarySnapshotFlow: Flow<LibrarySnapshot> = combine(
        promptRepository.observePromptSummariesWithImages(
            query = "",
            tag = null,
            baseModel = null,
            sortOrder = PromptSortOrder.UPDATED_DESC,
        ),
        promptRepository.observeAllTags(),
        promptRepository.observeAllBaseModels(),
    ) { prompts, tags, baseModels ->
        latestAllPrompts.value = prompts
        LibrarySnapshot(
            allPrompts = prompts,
            allTags = tags,
            allBaseModels = baseModels,
            loaded = true,
        )
    }.catch { throwable ->
        _transient.update { it.copy(userMessage = UserErrorMapper.toUserMessage(throwable)) }
        emit(
            LibrarySnapshot(
                allPrompts = emptyList(),
                allTags = emptyList(),
                allBaseModels = emptyList(),
                loaded = true,
            ),
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        librarySnapshotFlow,
        filterCriteriaFlow,
        _transient,
        hideNsfw,
        _selectionState,
    ) { snapshot, criteria, transient, safeModeEnabled, selection ->
        val hiddenCount = if (safeModeEnabled) {
            snapshot.allPrompts.count { it.prompt.isNsfw }
        } else {
            0
        }

        val visibleSourcePrompts = if (safeModeEnabled) {
            snapshot.allPrompts
                .filterNot { it.prompt.isNsfw }
                .map { item ->
                    val safeImages = item.images.filterNot { img ->
                        NsfwContentDetector.isImageHiddenBySafeMode(
                            image = img,
                            parentPromptIsNsfw = item.prompt.isNsfw,
                            hideNsfw = true,
                        )
                    }
                    val safeCoverId = item.prompt.coverImageId?.takeIf { cid ->
                        safeImages.any { it.id == cid }
                    }
                    item.copy(
                        prompt = item.prompt.copy(coverImageId = safeCoverId),
                        images = safeImages,
                    )
                }
        } else {
            snapshot.allPrompts
        }

        val filteredAndSorted = applyFilterAndSort(
            items = visibleSourcePrompts,
            query = criteria.debouncedQuery,
            selectedTag = criteria.selectedTag,
            selectedBaseModel = criteria.selectedBaseModel,
            sortOrder = criteria.sortOrder,
        )

        val effectiveTags = if (!safeModeEnabled && snapshot.allTags.isNotEmpty()) {
            snapshot.allTags
        } else {
            visibleSourcePrompts
                .flatMap { it.prompt.tags }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }

        val effectiveModels = if (!safeModeEnabled && snapshot.allBaseModels.isNotEmpty()) {
            snapshot.allBaseModels
        } else {
            visibleSourcePrompts
                .map { it.prompt.baseModel.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }

        val validIds = visibleSourcePrompts.mapTo(HashSet()) { it.prompt.id }
        val activeSelectedIds = if (selection.isSelectionMode) {
            selection.selectedPromptIds.filterTo(LinkedHashSet()) { it in validIds }
        } else {
            emptySet()
        }

        LibraryUiState(
            searchQuery = criteria.rawQuery,
            selectedTag = criteria.selectedTag,
            selectedBaseModel = criteria.selectedBaseModel,
            sortOrder = criteria.sortOrder,
            allTags = effectiveTags,
            allBaseModels = effectiveModels,
            prompts = filteredAndSorted,
            totalCount = visibleSourcePrompts.size,
            hideNsfw = safeModeEnabled,
            hiddenNsfwPromptCount = hiddenCount,
            isSelectionMode = selection.isSelectionMode,
            selectedPromptIds = activeSelectedIds,
            isLoading = !snapshot.loaded,
            isBusy = transient.isBusy,
            userMessage = transient.userMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState(),
    )

    /**
     * Observes a single prompt with its images, automatically excluding NSFW images
     * whenever [hideNsfw] is enabled.
     */
    fun observePrompt(promptId: String): Flow<PromptWithImages?> =
        combine(
            promptRepository.observePromptWithImages(promptId),
            hideNsfw,
        ) { item, safeModeEnabled ->
            if (item == null) {
                null
            } else if (!safeModeEnabled) {
                item
            } else {
                val safeImages = item.images.filterNot { img ->
                    NsfwContentDetector.isImageHiddenBySafeMode(
                        image = img,
                        parentPromptIsNsfw = item.prompt.isNsfw,
                        hideNsfw = true,
                    )
                }
                val safeCoverId = item.prompt.coverImageId?.takeIf { cid ->
                    safeImages.any { it.id == cid }
                }
                item.copy(
                    prompt = item.prompt.copy(coverImageId = safeCoverId),
                    images = safeImages,
                )
            }
        }

    /**
     * Observes a single prompt for [PromptDetailScreen], exposing both the safe-mode-filtered
     * images and the count of hidden NSFW images.
     */
    fun observePromptDetail(promptId: String): Flow<PromptDetailViewData?> =
        combine(
            promptRepository.observePromptWithImages(promptId),
            hideNsfw,
        ) { item, safeModeEnabled ->
            if (item == null) {
                null
            } else if (!safeModeEnabled) {
                PromptDetailViewData(
                    promptWithImages = item,
                    hiddenNsfwImageCount = 0,
                )
            } else {
                val safeImages = item.images.filterNot { img ->
                    NsfwContentDetector.isImageHiddenBySafeMode(
                        image = img,
                        parentPromptIsNsfw = item.prompt.isNsfw,
                        hideNsfw = true,
                    )
                }
                val hiddenImages = (item.images.size - safeImages.size).coerceAtLeast(0)
                val safeCoverId = item.prompt.coverImageId?.takeIf { cid ->
                    safeImages.any { it.id == cid }
                }
                PromptDetailViewData(
                    promptWithImages = item.copy(
                        prompt = item.prompt.copy(coverImageId = safeCoverId),
                        images = safeImages,
                    ),
                    hiddenNsfwImageCount = hiddenImages,
                )
            }
        }

    suspend fun loadPrompt(promptId: String): PromptWithImages? =
        runCatching { promptRepository.getPromptWithImages(promptId) }.getOrNull()

    fun setHideNsfw(enabled: Boolean) {
        viewModelScope.launch {
            _fallbackHideNsfw.value = enabled
            runCatching { discoveryFilterStore?.setHideNsfw(enabled) }
            showMessage(
                if (enabled) "已开启全局 NSFW 隐藏开关" else "已关闭 NSFW 隐藏开关，显示全部内容",
            )
        }
    }

    fun toggleHideNsfw() {
        setHideNsfw(!hideNsfw.value)
    }

    fun setPromptNsfw(promptId: String, isNsfw: Boolean) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val existing = promptRepository.getPromptWithImages(promptId)?.prompt
                        ?: return@withContext false
                    promptRepository.upsertPrompt(
                        existing.copy(
                            isNsfw = isNsfw,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                    true
                }
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = when {
                            !updated -> "未找到该提示词"
                            isNsfw -> "已标记为 NSFW 条目"
                            else -> "已取消 NSFW 标记"
                        },
                    )
                }
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun onSelectTag(tag: String?) {
        _selectedTag.value = if (_selectedTag.value.equals(tag, ignoreCase = true)) {
            null
        } else {
            tag?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    fun onSelectBaseModel(baseModel: String?) {
        _selectedBaseModel.value = baseModel?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun onSortOrderChange(sortOrder: PromptSortOrder) {
        _sortOrder.value = sortOrder
    }

    fun clearTagAndModelFilters() {
        _selectedTag.value = null
        _selectedBaseModel.value = null
    }

    fun clearFilters() {
        _searchQuery.value = ""
        _selectedTag.value = null
        _selectedBaseModel.value = null
    }

    fun showMessage(message: String) {
        _transient.update { it.copy(userMessage = message) }
    }

    fun clearMessage() {
        pendingStorageWarning.set(null)
        _transient.update { it.copy(userMessage = null) }
    }

    private fun mergePendingStorageWarning(message: String): String {
        val warning = pendingStorageWarning.getAndSet(null)?.trim().orEmpty()
        if (warning.isEmpty() || message.contains(warning)) return message
        return "$message；$warning"
    }

    fun parsePngBytes(bytes: ByteArray): ParsedMetadata? = PngMetadataParser.parse(bytes)

    fun parseParameterText(rawText: String): ParsedMetadata = ParameterTextParser.parse(rawText)

    fun formatParameterBlock(prompt: PromptEntry): String =
        ParameterTextParser.formatParameterBlock(prompt)

    fun generateRandomSeed(): String = ComfyWorkflowBuilder.resolveSeed("")

    fun resolveResourceTargetDir(
        resource: PromptResource,
        availableDirs: List<String> = activeComfyServer.value?.capabilities?.colabDownloadDirs.orEmpty(),
    ): String {
        val typeHint = resource.type.trim()
        val subdirHint = resource.suggestedSubdir?.trim().orEmpty()
        if (availableDirs.isNotEmpty()) {
            if (typeHint.isNotEmpty()) {
                ModelDirMapper.matchAvailableDir(typeHint, availableDirs)?.let { return it }
            }
            if (subdirHint.isNotEmpty()) {
                ModelDirMapper.matchAvailableDir(subdirHint, availableDirs)?.let { return it }
                availableDirs.firstOrNull { dir ->
                    val leaf = dir.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                    dir.equals(subdirHint, ignoreCase = true) || leaf.equals(subdirHint, ignoreCase = true)
                }?.let { return it }
            }
        }
        if (subdirHint.isNotEmpty()) return subdirHint
        return ModelDirMapper.resolveTargetDir(typeHint, availableDirs)
    }

    fun pushWorkflowToComfySidebar(prompt: PromptEntry) {
        val server = activeComfyServer.value
        val repo = comfyUiRepository
        if (server == null || repo == null) {
            showMessage("请先在「设置」中配置并启用 ComfyUI 服务器")
            return
        }
        val workflowJson = prompt.workflowUiJson?.takeIf { it.isNotBlank() }
            ?: prompt.workflowApiJson?.takeIf { it.isNotBlank() }
        if (workflowJson == null) {
            showMessage("该提示词未包含可推送的工作流 JSON")
            return
        }

        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            val safeFilename = buildSafeWorkflowFilename(prompt.title, prompt.id)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    repo.uploadWorkflowToUserdata(
                        server = server,
                        filename = safeFilename,
                        contentJson = workflowJson,
                    )
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            }
            result.fold(
                onSuccess = {
                    val formatHint = if (!prompt.workflowUiJson.isNullOrBlank()) "UI" else "API"
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = "已推送 $formatHint 工作流「$safeFilename」到 ${server.alias} 侧边栏",
                        )
                    }
                },
                onFailure = { throwable ->
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = UserErrorMapper.toUserMessage(throwable),
                        )
                    }
                },
            )
        }
    }

    fun pushResourceRemoteDownload(resource: PromptResource) {
        val server = activeComfyServer.value
        val repo = comfyUiRepository
        if (server == null || repo == null) {
            showMessage("请先在「设置」中配置并启用 ComfyUI 服务器")
            return
        }
        if (!server.capabilities.supportsColabDownloader) {
            showMessage("当前服务器不支持远程下载扩展，请复制文件名或使用浏览器下载")
            return
        }
        val url = resource.downloadUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (url == null) {
            showMessage("该资源缺少下载链接，请复制文件名手动获取")
            return
        }

        val targetDir = resolveResourceTargetDir(resource, server.capabilities.colabDownloadDirs)
        val fileName = resource.fileName.trim().ifBlank { null }
        val displayLabel = fileName ?: resource.name.ifBlank { "模型文件" }

        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    repo.submitRemoteDownload(
                        server = server,
                        url = url,
                        targetDir = targetDir,
                        filename = fileName,
                    )
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            }
            result.fold(
                onSuccess = {
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = "已推送「$displayLabel」至 models/$targetDir 远程下载队列",
                        )
                    }
                    val activePromptId = _dependencySyncState.value.promptId
                    if (activePromptId != null && dependencySyncGateway != null) {
                        val refreshed = withContext(Dispatchers.IO) {
                            promptRepository.getPromptWithImages(activePromptId)?.prompt
                        }
                        if (refreshed != null) {
                            inspectPromptDependencies(refreshed)
                        }
                    }
                },
                onFailure = { throwable ->
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = UserErrorMapper.toUserMessage(throwable),
                        )
                    }
                },
            )
        }
    }

    fun enterSelectionMode(initialId: String? = null) {
        _selectionState.update { current ->
            val nextSelected = if (initialId != null) {
                if (current.isSelectionMode) current.selectedPromptIds + initialId else setOf(initialId)
            } else {
                current.selectedPromptIds
            }
            SelectionState(
                isSelectionMode = true,
                selectedPromptIds = nextSelected,
            )
        }
    }

    fun toggleSelection(promptId: String) {
        _selectionState.update { current ->
            if (!current.isSelectionMode) {
                SelectionState(
                    isSelectionMode = true,
                    selectedPromptIds = setOf(promptId),
                )
            } else {
                val updated = if (promptId in current.selectedPromptIds) {
                    current.selectedPromptIds - promptId
                } else {
                    current.selectedPromptIds + promptId
                }
                current.copy(selectedPromptIds = updated)
            }
        }
    }

    fun selectAllVisible() {
        val visibleIds = uiState.value.prompts.mapTo(LinkedHashSet()) { it.prompt.id }
        _selectionState.value = SelectionState(
            isSelectionMode = true,
            selectedPromptIds = visibleIds,
        )
    }

    fun clearSelection() {
        _selectionState.update { current ->
            current.copy(selectedPromptIds = emptySet())
        }
    }

    fun exitSelectionMode() {
        _selectionState.value = SelectionState(
            isSelectionMode = false,
            selectedPromptIds = emptySet(),
        )
    }

    fun deleteSelectedPrompts() {
        val idsToDelete = uiState.value.selectedPromptIds.toList()
        if (idsToDelete.isEmpty()) {
            exitSelectionMode()
            return
        }
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                val idSet = idsToDelete.toSet()
                withContext(Dispatchers.IO) {
                    val pathsToCheck = linkedSetOf<String>()
                    for (id in idsToDelete) {
                        promptRepository.getPromptWithImages(id)?.images?.forEach { image ->
                            pathsToCheck.add(image.localPath)
                        }
                    }
                    promptRepository.deletePrompts(idsToDelete)
                    for (path in pathsToCheck) {
                        val referencedElsewhere = latestAllPrompts.value.any { item ->
                            item.prompt.id !in idSet && item.images.any { it.localPath == path }
                        }
                        if (!referencedElsewhere) {
                            runCatching { localImageStore.deleteImage(path) }
                        }
                    }
                }
                if (_dependencySyncState.value.promptId in idSet) {
                    _dependencySyncState.value = PromptDependencyUiState()
                }
                exitSelectionMode()
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = "已批量删除 ${idsToDelete.size} 个提示词及关联本地图片",
                    )
                }
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    suspend fun checkDuplicateBeforeSave(
        entry: PromptEntry,
        excludeId: String? = null,
    ): DuplicateMatch? = withContext(Dispatchers.IO) {
        val normalizedCandidate = normalizeEntryForSave(
            entry = entry,
            overrideId = entry.id.trim(),
        )
        runCatching {
            promptRepository.findDuplicate(
                candidate = normalizedCandidate,
                excludeId = excludeId,
            )
        }.getOrNull()
    }

    fun resolveDuplicateSave(
        action: DuplicateResolutionAction,
        existingId: String,
        incoming: PromptEntry,
        newImageUriStrings: List<String> = emptyList(),
        onDone: (targetPromptId: String?) -> Unit = {},
    ) {
        when (action) {
            DuplicateResolutionAction.OPEN_EXISTING -> {
                onDone(existingId)
            }

            DuplicateResolutionAction.INSERT_AS_NEW -> {
                savePromptWithNewImages(
                    entry = incoming.copy(id = "", createdAt = 0L),
                    newImageUriStrings = newImageUriStrings,
                    onSaved = { newId -> onDone(newId) },
                )
            }

            DuplicateResolutionAction.DELETE_EXISTING -> {
                viewModelScope.launch {
                    _transient.update { it.copy(isBusy = true) }
                    try {
                        withContext(Dispatchers.IO) {
                            val existing = promptRepository.getPromptWithImages(existingId)
                            val pathsToCheck = existing?.images?.map { it.localPath }.orEmpty()
                            promptRepository.deletePrompt(existingId)
                            for (path in pathsToCheck) {
                                if (!isPathReferencedByOtherPrompts(path, excludedPromptId = existingId)) {
                                    runCatching { localImageStore.deleteImage(path) }
                                }
                            }
                        }
                        if (_dependencySyncState.value.promptId == existingId) {
                            _dependencySyncState.value = PromptDependencyUiState()
                        }
                        _transient.update {
                            it.copy(
                                isBusy = false,
                                userMessage = "已删除已有重复条目，可重新点击保存为新条目",
                            )
                        }
                        onDone(null)
                    } catch (throwable: Throwable) {
                        _transient.update {
                            it.copy(
                                isBusy = false,
                                userMessage = UserErrorMapper.toUserMessage(throwable),
                            )
                        }
                    }
                }
            }

            DuplicateResolutionAction.OVERWRITE_AND_ENRICH -> {
                viewModelScope.launch {
                    _transient.update { it.copy(isBusy = true) }
                    try {
                        val normalizedIncoming = normalizeEntryForSave(
                            entry = incoming,
                            overrideId = existingId,
                        )
                        val updatedEntry = withContext(Dispatchers.IO) {
                            promptRepository.overwritePromptEnrichingWorkflow(
                                existingId = existingId,
                                incoming = normalizedIncoming,
                            )
                        }

                        val importOutcome = if (newImageUriStrings.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                importPendingImagesAndBackfill(
                                    savedEntry = updatedEntry,
                                    newImageUriStrings = newImageUriStrings,
                                    propagateNsfw = updatedEntry.isNsfw,
                                )
                            }
                        } else {
                            ImageImportOutcome(0, 0, false)
                        }

                        val message = when {
                            importOutcome.importedCount > 0 && importOutcome.failedCount > 0 ->
                                "已覆盖更新并补全工作流与依赖，导入 ${importOutcome.importedCount} 张图片，${importOutcome.failedCount} 张失败"
                            importOutcome.importedCount > 0 ->
                                "已覆盖更新并补全工作流与依赖，新增 ${importOutcome.importedCount} 张图片"
                            importOutcome.failedCount > 0 ->
                                "已覆盖更新并补全工作流与依赖，但 ${importOutcome.failedCount} 张图片导入失败"
                            else ->
                                "已覆盖更新已有条目并补全工作流与依赖"
                        }
                        _transient.update {
                            it.copy(
                                isBusy = false,
                                userMessage = mergePendingStorageWarning(message),
                            )
                        }
                        onDone(updatedEntry.id)
                    } catch (throwable: Throwable) {
                        _transient.update {
                            it.copy(
                                isBusy = false,
                                userMessage = UserErrorMapper.toUserMessage(throwable),
                            )
                        }
                    }
                }
            }
        }
    }

    fun clearPromptWorkflow(promptId: String, clearResources: Boolean) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                val refreshedPrompt = withContext(Dispatchers.IO) {
                    promptRepository.clearPromptWorkflow(
                        promptId = promptId,
                        clearResources = clearResources,
                    )
                    promptRepository.getPromptWithImages(promptId)?.prompt
                }
                val message = if (clearResources) {
                    "已删除附带工作流并清空依赖清单"
                } else {
                    "已删除附带工作流，已保留依赖清单"
                }
                _transient.update { it.copy(isBusy = false, userMessage = message) }

                if (_dependencySyncState.value.promptId == promptId) {
                    if (refreshedPrompt != null && refreshedPrompt.resources.isNotEmpty()) {
                        inspectPromptDependencies(refreshedPrompt)
                    } else {
                        _dependencySyncState.value = PromptDependencyUiState(promptId = promptId)
                    }
                }
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    fun removePromptResource(promptId: String, resource: PromptResource) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                withContext(Dispatchers.IO) {
                    promptRepository.removePromptResource(
                        promptId = promptId,
                        resource = resource,
                    )
                }
                val label = resource.fileName.ifBlank { resource.name.ifBlank { "依赖项" } }
                _dependencySyncState.update { current ->
                    if (current.promptId != promptId || current.summary == null) {
                        current
                    } else {
                        val s = current.summary
                        current.copy(
                            summary = s.copy(
                                alreadyInstalled = s.alreadyInstalled.filterNot { matchesPromptResource(it, resource) },
                                alreadyQueued = s.alreadyQueued.filterNot { matchesPromptResource(it, resource) },
                                triggered = s.triggered.filterNot { matchesPromptResource(it, resource) },
                                failedToTrigger = s.failedToTrigger.filterNot { matchesPromptResource(it, resource) },
                                unresolved = s.unresolved.filterNot { matchesPromptResource(it, resource) },
                            ),
                        )
                    }
                }
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = "已移除依赖：$label",
                    )
                }
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    fun inspectPromptDependencies(prompt: PromptEntry) {
        inspectDependenciesJob?.cancel()
        val gateway = dependencySyncGateway
        if (gateway == null) {
            inspectDependenciesJob = viewModelScope.launch {
                val localSummary = withContext(Dispatchers.IO) {
                    val extracted = WorkflowDependencyExtractor.extract(
                        workflowApiJson = prompt.workflowApiJson,
                        workflowUiJson = prompt.workflowUiJson,
                    )
                    val merged = WorkflowDependencyExtractor.mergeWithExternalResources(
                        externalResources = prompt.resources,
                        workflowResources = extracted,
                    )
                    ComfyDependencyComparator.classify(
                        resources = merged,
                        serverResources = ServerResources(),
                    ).copy(
                        skippedReason = "未连接 ComfyUI 依赖检测服务，仅展示本地识别的依赖清单",
                    )
                }
                _dependencySyncState.value = PromptDependencyUiState(
                    promptId = prompt.id,
                    isInspecting = false,
                    isSyncing = false,
                    summary = localSummary,
                    errorMessage = null,
                )
            }
            return
        }

        inspectDependenciesJob = viewModelScope.launch {
            _dependencySyncState.update { current ->
                PromptDependencyUiState(
                    promptId = prompt.id,
                    isInspecting = true,
                    isSyncing = if (current.promptId == prompt.id) current.isSyncing else false,
                    summary = if (current.promptId == prompt.id) current.summary else null,
                    errorMessage = null,
                )
            }
            val server = activeComfyServer.value
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    gateway.inspectPromptDependencies(
                        prompt = prompt,
                        server = server,
                    )
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            }
            result.fold(
                onSuccess = { summary ->
                    _dependencySyncState.update { current ->
                        if (current.promptId == prompt.id) {
                            current.copy(
                                isInspecting = false,
                                summary = summary,
                                errorMessage = null,
                            )
                        } else {
                            current
                        }
                    }
                },
                onFailure = { throwable ->
                    val errMsg = UserErrorMapper.toUserMessage(throwable)
                    _dependencySyncState.update { current ->
                        if (current.promptId == prompt.id) {
                            current.copy(
                                isInspecting = false,
                                errorMessage = errMsg,
                            )
                        } else {
                            current
                        }
                    }
                },
            )
        }
    }

    fun syncAllMissingDependencies(promptId: String) {
        val gateway = dependencySyncGateway
        if (gateway == null) {
            showMessage("依赖同步服务未就绪，请先在「设置」中配置 ComfyUI 服务器")
            return
        }
        viewModelScope.launch {
            _dependencySyncState.update { current ->
                current.copy(
                    promptId = promptId,
                    isSyncing = true,
                    errorMessage = null,
                )
            }
            try {
                val summary = withContext(Dispatchers.IO) {
                    gateway.syncPromptDependencies(
                        promptId = promptId,
                        discoverySite = null,
                        forceTriggerDownloads = true,
                    )
                }
                val message = summary.toUserSummaryMessage(collectedWithWorkflow = false)
                _transient.update { it.copy(userMessage = message) }

                val refreshedPrompt = withContext(Dispatchers.IO) {
                    promptRepository.getPromptWithImages(promptId)?.prompt
                }
                val inspectedSummary = if (refreshedPrompt != null) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            gateway.inspectPromptDependencies(
                                prompt = refreshedPrompt,
                                server = activeComfyServer.value,
                            ).getOrNull()
                        }.getOrNull()
                    }
                } else {
                    null
                }
                val finalSummary = if (inspectedSummary != null) {
                    val failedResources = summary.failedToTrigger.map { it.resource }
                    if (failedResources.isNotEmpty()) {
                        val remainingTriggered = inspectedSummary.triggered.filterNot { item ->
                            failedResources.any { failed -> matchesPromptResource(item, failed) }
                        }
                        val preservedFailed = inspectedSummary.triggered.filter { item ->
                            failedResources.any { failed -> matchesPromptResource(item, failed) }
                        }.ifEmpty {
                            summary.failedToTrigger.filterNot { failedItem ->
                                inspectedSummary.alreadyInstalled.any { matchesPromptResource(it, failedItem.resource) } ||
                                    inspectedSummary.alreadyQueued.any { matchesPromptResource(it, failedItem.resource) } ||
                                    inspectedSummary.unresolved.any { matchesPromptResource(it, failedItem.resource) }
                            }
                        }
                        inspectedSummary.copy(
                            triggered = remainingTriggered,
                            failedToTrigger = preservedFailed,
                            skippedReason = inspectedSummary.skippedReason ?: summary.skippedReason,
                        )
                    } else {
                        inspectedSummary.copy(
                            skippedReason = inspectedSummary.skippedReason ?: summary.skippedReason,
                        )
                    }
                } else {
                    summary
                }
                _dependencySyncState.update { current ->
                    if (current.promptId == promptId) {
                        current.copy(
                            isSyncing = false,
                            isInspecting = false,
                            summary = finalSummary,
                            errorMessage = null,
                        )
                    } else {
                        current.copy(isSyncing = false)
                    }
                }
            } catch (throwable: Throwable) {
                val errMsg = UserErrorMapper.toUserMessage(throwable)
                _dependencySyncState.update { current ->
                    current.copy(
                        isSyncing = false,
                        errorMessage = if (current.promptId == promptId) errMsg else current.errorMessage,
                    )
                }
                _transient.update { it.copy(userMessage = errMsg) }
            }
        }
    }

    fun pushManualDependencyUrl(
        promptId: String,
        resource: PromptResource,
        manualUrl: String,
        targetSubdir: String,
    ) {
        val trimmedUrl = manualUrl.trim()
        if (trimmedUrl.isEmpty()) {
            showMessage("请输入有效的模型下载链接")
            return
        }
        val normalizedSubdir = ModelDirMapper.normalizeSubdir(targetSubdir)
            ?: targetSubdir.trim().ifBlank { ComfyDependencyComparator.resolveSubdir(resource) }
        val gateway = dependencySyncGateway
        if (gateway == null) {
            pushResourceRemoteDownload(
                resource.copy(
                    downloadUrl = trimmedUrl,
                    suggestedSubdir = normalizedSubdir,
                ),
            )
            return
        }

        viewModelScope.launch {
            _dependencySyncState.update { current ->
                current.copy(
                    promptId = promptId,
                    isSyncing = true,
                    errorMessage = null,
                )
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    gateway.pushManualDependencyDownload(
                        promptId = promptId,
                        resource = resource,
                        manualUrl = trimmedUrl,
                        targetSubdir = normalizedSubdir,
                    )
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            }
            result.fold(
                onSuccess = {
                    val label = resource.fileName.ifBlank { resource.name.ifBlank { "模型文件" } }
                    _transient.update {
                        it.copy(
                            userMessage = "已推送「$label」至 models/$normalizedSubdir 下载队列",
                        )
                    }
                    val refreshedPrompt = withContext(Dispatchers.IO) {
                        promptRepository.getPromptWithImages(promptId)?.prompt
                    }
                    val inspectedSummary = if (refreshedPrompt != null) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                gateway.inspectPromptDependencies(
                                    prompt = refreshedPrompt,
                                    server = activeComfyServer.value,
                                ).getOrNull()
                            }.getOrNull()
                        }
                    } else {
                        null
                    }
                    _dependencySyncState.update { current ->
                        if (current.promptId == promptId) {
                            current.copy(
                                isSyncing = false,
                                isInspecting = false,
                                summary = inspectedSummary ?: current.summary,
                            )
                        } else {
                            current.copy(isSyncing = false)
                        }
                    }
                },
                onFailure = { throwable ->
                    val errMsg = UserErrorMapper.toUserMessage(throwable)
                    _dependencySyncState.update { it.copy(isSyncing = false) }
                    _transient.update { it.copy(userMessage = errMsg) }
                },
            )
        }
    }

    fun savePromptWithNewImages(
        entry: PromptEntry,
        newImageUriStrings: List<String> = emptyList(),
        onSaved: (String) -> Unit = {},
    ) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                val targetId = entry.id.trim().ifBlank { UUID.randomUUID().toString() }
                val normalizedEntry = normalizeEntryForSave(
                    entry = entry,
                    overrideId = targetId,
                )

                val savedEntry = withContext(Dispatchers.IO) {
                    promptRepository.upsertPrompt(normalizedEntry)
                }

                val importOutcome = if (newImageUriStrings.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        importPendingImagesAndBackfill(
                            savedEntry = savedEntry,
                            newImageUriStrings = newImageUriStrings,
                            propagateNsfw = normalizedEntry.isNsfw,
                        )
                    }
                } else {
                    ImageImportOutcome(0, 0, false)
                }

                val message = when {
                    importOutcome.importedCount > 0 && importOutcome.failedCount > 0 ->
                        "已保存提示词，成功导入 ${importOutcome.importedCount} 张图片，${importOutcome.failedCount} 张失败"
                    importOutcome.importedCount > 0 && importOutcome.capturedWorkflowFromPng ->
                        "已保存提示词、导入 ${importOutcome.importedCount} 张图片并提取原图工作流"
                    importOutcome.importedCount > 0 ->
                        "已保存提示词并导入 ${importOutcome.importedCount} 张图片"
                    importOutcome.failedCount > 0 ->
                        "已保存提示词，但 ${importOutcome.failedCount} 张图片导入失败"
                    else -> "已保存提示词"
                }
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = mergePendingStorageWarning(message),
                    )
                }
                onSaved(savedEntry.id)
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    private fun normalizeEntryForSave(
        entry: PromptEntry,
        overrideId: String,
    ): PromptEntry {
        val now = System.currentTimeMillis()
        val normalizedTags = normalizeTags(entry.tags)
        val normalizedLoras = normalizeLoras(entry.loras)
        val normalizedResources = MetaResourceExtractor.mergeResources(entry.resources)
        val trimmedPositive = entry.positivePrompt.trim()
        val resolvedIsNsfw = entry.isNsfw || NsfwContentDetector.isPromptLikelyNsfw(
            positivePrompt = trimmedPositive,
            tags = normalizedTags,
        )
        val resolvedTitle = entry.title.trim().ifBlank {
            deriveTitleFromText(trimmedPositive) ?: "未命名提示词"
        }
        return entry.copy(
            id = overrideId,
            title = resolvedTitle,
            positivePrompt = trimmedPositive,
            negativePrompt = entry.negativePrompt.trim(),
            tags = normalizedTags,
            baseModel = entry.baseModel.trim(),
            loras = normalizedLoras,
            seed = entry.seed.trim(),
            sampler = entry.sampler.trim(),
            scheduler = entry.scheduler.trim(),
            sourceUrl = entry.sourceUrl.trim(),
            notes = entry.notes.trim(),
            createdAt = if (entry.createdAt > 0L) entry.createdAt else now,
            updatedAt = now,
            workflowApiJson = entry.workflowApiJson?.takeIf { it.isNotBlank() },
            workflowUiJson = entry.workflowUiJson?.takeIf { it.isNotBlank() },
            resources = normalizedResources,
            isNsfw = resolvedIsNsfw,
        )
    }

    private suspend fun importPendingImagesAndBackfill(
        savedEntry: PromptEntry,
        newImageUriStrings: List<String>,
        propagateNsfw: Boolean,
    ): ImageImportOutcome {
        var importedCount = 0
        var failedCount = 0
        var capturedWorkflowFromPng = false
        val importedFiles = mutableListOf<StoredImageFile>()

        for (uriString in newImageUriStrings) {
            val result = runCatching {
                val stored = localImageStore.copyFromUriString(uriString)
                val image = PromptImage(
                    id = UUID.randomUUID().toString(),
                    promptId = savedEntry.id,
                    localPath = stored.localPath,
                    width = stored.width,
                    height = stored.height,
                    fileSize = stored.fileSize,
                    isCover = false,
                    createdAt = System.currentTimeMillis(),
                    isNsfw = propagateNsfw,
                )
                promptRepository.addImageToPrompt(
                    promptId = savedEntry.id,
                    image = image,
                    setAsCoverIfFirst = true,
                )
                stored
            }
            result.onSuccess { stored ->
                importedCount++
                importedFiles.add(stored)
            }.onFailure {
                failedCount++
            }
        }

        if (importedFiles.isNotEmpty()) {
            capturedWorkflowFromPng = backfillWorkflowAndResourcesFromStoredPngs(
                prompt = savedEntry,
                storedFiles = importedFiles,
            )
        }
        return ImageImportOutcome(
            importedCount = importedCount,
            failedCount = failedCount,
            capturedWorkflowFromPng = capturedWorkflowFromPng,
        )
    }

    private fun matchesPromptResource(
        item: DependencyCheckItem,
        target: PromptResource,
    ): Boolean {
        val candidate = item.resource
        if (candidate == target) return true
        val targetFile = ComfyDependencyComparator.normalizeBasename(target.fileName)
        val candFile = ComfyDependencyComparator.normalizeBasename(candidate.fileName)
        if (targetFile.isNotEmpty() && candFile == targetFile) return true
        val targetName = target.name.trim()
        val candName = candidate.name.trim()
        return targetName.isNotEmpty() && candName.equals(targetName, ignoreCase = true)
    }

    fun clonePrompt(
        promptId: String,
        onCloned: (String) -> Unit = {},
    ) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                val cloned = withContext(Dispatchers.IO) {
                    promptRepository.clonePrompt(promptId)
                }
                if (cloned != null) {
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = "已克隆变体：${cloned.title}",
                        )
                    }
                    onCloned(cloned.id)
                } else {
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = "克隆失败：未找到原提示词",
                        )
                    }
                }
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    fun deletePrompt(
        promptId: String,
        onDeleted: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                withContext(Dispatchers.IO) {
                    val existing = promptRepository.getPromptWithImages(promptId)
                    val pathsToCheck = existing?.images?.map { it.localPath }.orEmpty()
                    promptRepository.deletePrompt(promptId)
                    for (path in pathsToCheck) {
                        if (!isPathReferencedByOtherPrompts(path, excludedPromptId = promptId)) {
                            runCatching { localImageStore.deleteImage(path) }
                        }
                    }
                }
                if (_dependencySyncState.value.promptId == promptId) {
                    _dependencySyncState.value = PromptDependencyUiState()
                }
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = "已删除提示词",
                    )
                }
                onDeleted()
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    fun addImagesToPrompt(
        promptId: String,
        uriStrings: List<String>,
        onCompleted: (Int) -> Unit = {},
    ) {
        if (uriStrings.isEmpty()) return
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                var importedCount = 0
                var lastError: Throwable? = null
                var capturedWorkflowFromPng = false
                var refreshedPromptForInspect: PromptEntry? = null
                withContext(Dispatchers.IO) {
                    val existingPrompt = promptRepository.getPromptWithImages(promptId)?.prompt
                    val propagateNsfw = existingPrompt?.isNsfw == true
                    val importedFiles = mutableListOf<StoredImageFile>()
                    for (uriString in uriStrings) {
                        val result = runCatching {
                            val stored = localImageStore.copyFromUriString(uriString)
                            val image = PromptImage(
                                id = UUID.randomUUID().toString(),
                                promptId = promptId,
                                localPath = stored.localPath,
                                width = stored.width,
                                height = stored.height,
                                fileSize = stored.fileSize,
                                isCover = false,
                                createdAt = System.currentTimeMillis(),
                                isNsfw = propagateNsfw,
                            )
                            promptRepository.addImageToPrompt(
                                promptId = promptId,
                                image = image,
                                setAsCoverIfFirst = true,
                            )
                            stored
                        }
                        result.onSuccess { stored ->
                            importedCount++
                            importedFiles.add(stored)
                        }.onFailure { err ->
                            lastError = err
                        }
                    }

                    if (importedFiles.isNotEmpty() && existingPrompt != null) {
                        capturedWorkflowFromPng = backfillWorkflowAndResourcesFromStoredPngs(
                            prompt = existingPrompt,
                            storedFiles = importedFiles,
                        )
                        if (capturedWorkflowFromPng) {
                            refreshedPromptForInspect = promptRepository.getPromptWithImages(promptId)?.prompt
                        }
                    }
                }
                val msg = when {
                    importedCount == uriStrings.size && capturedWorkflowFromPng ->
                        "已添加 $importedCount 张本地图片，并自动提取 PNG 工作流与资源"
                    importedCount == uriStrings.size -> "已添加 $importedCount 张本地图片"
                    importedCount > 0 ->
                        "已添加 $importedCount/${uriStrings.size} 张图片，部分图片读取失败"
                    lastError != null -> UserErrorMapper.toUserMessage(lastError!!)
                    else -> "未能导入所选图片"
                }
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = mergePendingStorageWarning(msg),
                    )
                }
                refreshedPromptForInspect?.let { updated ->
                    if (_dependencySyncState.value.promptId == promptId) {
                        inspectPromptDependencies(updated)
                    }
                }
                onCompleted(importedCount)
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    fun setCoverImage(promptId: String, imageId: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    promptRepository.setCoverImage(promptId, imageId)
                }
                _transient.update { it.copy(userMessage = "已设为封面图") }
            } catch (throwable: Throwable) {
                _transient.update { it.copy(userMessage = UserErrorMapper.toUserMessage(throwable)) }
            }
        }
    }

    fun deleteImage(
        image: PromptImage,
        onDeleted: () -> Unit = {},
    ) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    promptRepository.deleteImage(image.id)
                    if (!isPathReferencedByOtherImages(image.localPath, excludedImageId = image.id)) {
                        runCatching { localImageStore.deleteImage(image.localPath) }
                    }
                }
                _transient.update { it.copy(userMessage = "已删除图片") }
                onDeleted()
            } catch (throwable: Throwable) {
                _transient.update { it.copy(userMessage = UserErrorMapper.toUserMessage(throwable)) }
            }
        }
    }

    fun exportImageToSystemGallery(
        image: PromptImage,
        displayNameHint: String? = null,
    ) {
        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    localImageStore.exportToSystemGallery(
                        localPath = image.localPath,
                        displayName = displayNameHint,
                    )
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            }
            result.fold(
                onSuccess = {
                    _transient.update {
                        it.copy(isBusy = false, userMessage = "已保存到系统相册")
                    }
                },
                onFailure = { throwable ->
                    _transient.update {
                        it.copy(
                            isBusy = false,
                            userMessage = UserErrorMapper.toUserMessage(throwable),
                        )
                    }
                },
            )
        }
    }

    /**
     * Handles incoming Android `ACTION_SEND` / `ACTION_SEND_MULTIPLE` payloads.
     * - Copies any shared images into app-private storage.
     * - Inspects PNG metadata (`tEXt`/`iTXt`/`zTXt`) from imported images to auto-fill prompts,
     *   parameters, raw `workflowApiJson`/`workflowUiJson`, and `resources`.
     * - Detects URLs vs. parameter text blocks in [sharedText].
     * - Auto-detects NSFW status via [NsfwContentDetector.isPromptLikelyNsfw] and propagates it
     *   to imported images.
     */
    fun importSharedPayload(
        sharedText: String?,
        sharedImageUris: List<String>,
        onImportedPrompt: (String) -> Unit = {},
    ) {
        val trimmedText = sharedText?.trim().orEmpty()
        if (trimmedText.isEmpty() && sharedImageUris.isEmpty()) return

        viewModelScope.launch {
            _transient.update { it.copy(isBusy = true) }
            try {
                val (savedId, summaryMessage) = withContext(Dispatchers.IO) {
                    val storedFiles = mutableListOf<StoredImageFile>()
                    var lastImageError: Throwable? = null
                    for (uriStr in sharedImageUris) {
                        runCatching { localImageStore.copyFromUriString(uriStr) }
                            .onSuccess { storedFiles.add(it) }
                            .onFailure { lastImageError = it }
                    }
                    if (sharedImageUris.isNotEmpty() && storedFiles.isEmpty() && trimmedText.isEmpty()) {
                        val reason = lastImageError?.let(UserErrorMapper::toUserMessage)
                            ?: "未能读取分享的图片文件"
                        return@withContext null to "导入失败：$reason"
                    }

                    var pngMeta: ParsedMetadata? = null
                    var pngWorkflowApiJson: String? = null
                    var pngWorkflowUiJson: String? = null
                    val pngResources = mutableListOf<PromptResource>()

                    for (stored in storedFiles) {
                        val bytes = runCatching {
                            localImageStore.readImageBytes(stored.localPath)
                        }.getOrNull() ?: continue
                        val parsed = PngMetadataParser.parse(bytes) ?: continue
                        if (!parsed.isEmpty) {
                            if (pngMeta == null) pngMeta = parsed
                            if (pngWorkflowApiJson.isNullOrBlank() && !parsed.workflowApiJson.isNullOrBlank()) {
                                pngWorkflowApiJson = parsed.workflowApiJson
                            }
                            if (pngWorkflowUiJson.isNullOrBlank() && !parsed.workflowUiJson.isNullOrBlank()) {
                                pngWorkflowUiJson = parsed.workflowUiJson
                            }
                            if (parsed.resources.isNotEmpty()) {
                                pngResources.addAll(parsed.resources)
                            }
                        }
                    }

                    val extractedUrl = extractFirstUrl(trimmedText)
                    val isPureUrl = extractedUrl != null && trimmedText == extractedUrl
                    val textWithoutUrl = if (extractedUrl != null) {
                        trimmedText.replace(extractedUrl, "").trim()
                    } else {
                        trimmedText
                    }

                    val parsedTextMeta = if (textWithoutUrl.isNotEmpty()) {
                        ParameterTextParser.parse(textWithoutUrl)
                    } else {
                        null
                    }
                    val textHasStructuredParams = parsedTextMeta != null && (
                        parsedTextMeta.negativePrompt.isNotBlank() ||
                            parsedTextMeta.baseModel.isNotBlank() ||
                            parsedTextMeta.seed.isNotBlank() ||
                            parsedTextMeta.steps != null ||
                            parsedTextMeta.cfg != null ||
                            parsedTextMeta.sampler.isNotBlank() ||
                            parsedTextMeta.scheduler.isNotBlank() ||
                            parsedTextMeta.loras.isNotEmpty()
                        )

                    val mergedResources = MetaResourceExtractor.mergeResources(
                        pngResources + parsedTextMeta?.resources.orEmpty(),
                    )

                    val positivePrompt = pngMeta?.positivePrompt?.takeIf { it.isNotBlank() }
                        ?: parsedTextMeta?.positivePrompt?.takeIf { it.isNotBlank() }
                        ?: if (!isPureUrl) textWithoutUrl else ""

                    val negativePrompt = pngMeta?.negativePrompt?.takeIf { it.isNotBlank() }
                        ?: parsedTextMeta?.negativePrompt.orEmpty()

                    val baseModel = pngMeta?.baseModel?.takeIf { it.isNotBlank() }
                        ?: parsedTextMeta?.baseModel?.takeIf { it.isNotBlank() }
                        ?: mergedResources.firstOrNull {
                            it.type.equals("Checkpoint", ignoreCase = true) ||
                                it.type.equals("DiffusionModel", ignoreCase = true)
                        }?.let { it.fileName.ifBlank { it.name } }.orEmpty()

                    val loras = when {
                        !pngMeta?.loras.isNullOrEmpty() -> pngMeta!!.loras
                        !parsedTextMeta?.loras.isNullOrEmpty() -> parsedTextMeta!!.loras
                        else -> mergedResources
                            .filter { MetaResourceExtractor.isLoraType(it.type) }
                            .map { res ->
                                val w = res.weight ?: 1.0f
                                LoraSpec(
                                    name = res.fileName.ifBlank { res.name },
                                    strengthModel = w,
                                    strengthClip = w,
                                )
                            }
                    }

                    val seed = pngMeta?.seed?.takeIf { it.isNotBlank() }
                        ?: parsedTextMeta?.seed.orEmpty()

                    val steps = pngMeta?.steps ?: parsedTextMeta?.steps
                    val cfg = pngMeta?.cfg ?: parsedTextMeta?.cfg
                    val sampler = pngMeta?.sampler?.takeIf { it.isNotBlank() }
                        ?: parsedTextMeta?.sampler.orEmpty()
                    val scheduler = pngMeta?.scheduler?.takeIf { it.isNotBlank() }
                        ?: parsedTextMeta?.scheduler.orEmpty()
                    val width = pngMeta?.width
                        ?: parsedTextMeta?.width
                        ?: storedFiles.firstOrNull()?.width?.takeIf { it > 0 }
                    val height = pngMeta?.height
                        ?: parsedTextMeta?.height
                        ?: storedFiles.firstOrNull()?.height?.takeIf { it > 0 }

                    val workflowApiJson = pngWorkflowApiJson
                        ?: parsedTextMeta?.workflowApiJson?.takeIf { it.isNotBlank() }
                    val workflowUiJson = pngWorkflowUiJson
                        ?: parsedTextMeta?.workflowUiJson?.takeIf { it.isNotBlank() }

                    val notes = if (
                        pngMeta != null &&
                        textWithoutUrl.isNotBlank() &&
                        !textHasStructuredParams &&
                        textWithoutUrl != positivePrompt
                    ) {
                        textWithoutUrl
                    } else {
                        ""
                    }

                    val title = deriveTitleFromText(positivePrompt)
                        ?: deriveTitleFromText(textWithoutUrl)
                        ?: if (extractedUrl != null) "分享导入的灵感" else "分享导入的图片"

                    val initialTags = listOf("分享导入")
                    val detectedNsfw = NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = positivePrompt,
                        tags = initialTags,
                    )

                    val now = System.currentTimeMillis()
                    val newPromptId = UUID.randomUUID().toString()
                    val entry = PromptEntry(
                        id = newPromptId,
                        title = title,
                        positivePrompt = positivePrompt,
                        negativePrompt = negativePrompt,
                        tags = initialTags,
                        baseModel = baseModel,
                        loras = normalizeLoras(loras),
                        seed = seed,
                        steps = steps,
                        cfg = cfg,
                        sampler = sampler,
                        scheduler = scheduler,
                        width = width,
                        height = height,
                        sourceUrl = extractedUrl.orEmpty(),
                        notes = notes,
                        createdAt = now,
                        updatedAt = now,
                        workflowApiJson = workflowApiJson,
                        workflowUiJson = workflowUiJson,
                        resources = mergedResources,
                        isNsfw = detectedNsfw,
                    )

                    val saved = promptRepository.upsertPrompt(entry)
                    for (stored in storedFiles) {
                        val image = PromptImage(
                            id = UUID.randomUUID().toString(),
                            promptId = saved.id,
                            localPath = stored.localPath,
                            width = stored.width,
                            height = stored.height,
                            fileSize = stored.fileSize,
                            isCover = false,
                            createdAt = System.currentTimeMillis(),
                            isNsfw = detectedNsfw,
                        )
                        promptRepository.addImageToPrompt(
                            promptId = saved.id,
                            image = image,
                            setAsCoverIfFirst = true,
                        )
                    }

                    val hasWorkflow = !workflowApiJson.isNullOrBlank() || !workflowUiJson.isNullOrBlank()
                    val msg = buildString {
                        append("已从外部分享导入")
                        if (storedFiles.isNotEmpty()) append(" ${storedFiles.size} 张图片")
                        if (hasWorkflow) {
                            append("，并自动提取原图工作流")
                        } else if (pngMeta != null) {
                            append("，并自动解析 PNG 参数")
                        } else if (textHasStructuredParams) {
                            append("，并自动解析参数文本")
                        }
                    }
                    saved.id to msg
                }

                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = mergePendingStorageWarning(summaryMessage),
                    )
                }
                if (savedId != null) {
                    onImportedPrompt(savedId)
                    viewModelScope.launch {
                        withTimeoutOrNull(5_000L) {
                            _navigateToPromptEvent.subscriptionCount.first { it > 0 }
                        }
                        _navigateToPromptEvent.emit(savedId)
                    }
                }
            } catch (throwable: Throwable) {
                _transient.update {
                    it.copy(
                        isBusy = false,
                        userMessage = UserErrorMapper.toUserMessage(throwable),
                    )
                }
            }
        }
    }

    /**
     * Inspects newly stored local PNG images via [PngMetadataParser] and persists any
     * newly discovered `workflowApiJson`, `workflowUiJson`, or merged `resources` onto [prompt].
     * Returns `true` when workflow JSON was newly captured from PNG chunks.
     */
    private suspend fun backfillWorkflowAndResourcesFromStoredPngs(
        prompt: PromptEntry,
        storedFiles: List<StoredImageFile>,
    ): Boolean {
        var resolvedApi = prompt.workflowApiJson?.takeIf { it.isNotBlank() }
        var resolvedUi = prompt.workflowUiJson?.takeIf { it.isNotBlank() }
        val discoveredResources = mutableListOf<PromptResource>()
        var capturedNewWorkflow = false

        for (stored in storedFiles) {
            val bytes = runCatching { localImageStore.readImageBytes(stored.localPath) }
                .getOrNull() ?: continue
            val parsed = PngMetadataParser.parse(bytes) ?: continue

            if (resolvedApi.isNullOrBlank() && !parsed.workflowApiJson.isNullOrBlank()) {
                resolvedApi = parsed.workflowApiJson
                capturedNewWorkflow = true
            }
            if (resolvedUi.isNullOrBlank() && !parsed.workflowUiJson.isNullOrBlank()) {
                resolvedUi = parsed.workflowUiJson
                capturedNewWorkflow = true
            }
            if (parsed.resources.isNotEmpty()) {
                discoveredResources.addAll(parsed.resources)
            }
        }

        val mergedResources = if (discoveredResources.isNotEmpty()) {
            MetaResourceExtractor.mergeResources(prompt.resources + discoveredResources)
        } else {
            prompt.resources
        }

        val resourcesChanged = mergedResources != prompt.resources
        if (capturedNewWorkflow || resourcesChanged) {
            promptRepository.updateWorkflowAndResources(
                promptId = prompt.id,
                workflowApiJson = resolvedApi,
                workflowUiJson = resolvedUi,
                resources = mergedResources,
            )
        }
        return capturedNewWorkflow
    }

    private fun isPathReferencedByOtherPrompts(localPath: String, excludedPromptId: String): Boolean =
        latestAllPrompts.value.any { item ->
            item.prompt.id != excludedPromptId &&
                item.images.any { it.localPath == localPath }
        }

    private fun isPathReferencedByOtherImages(localPath: String, excludedImageId: String): Boolean =
        latestAllPrompts.value.any { item ->
            item.images.any { it.id != excludedImageId && it.localPath == localPath }
        }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 250L
        private val URL_REGEX = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
        private val UNSAFE_FILENAME_REGEX = Regex("""[^a-zA-Z0-9\u4e00-\u9fff._-]+""")

        fun createFactory(
            promptRepository: PromptRepository,
            localImageStore: LocalImageStore,
            serverRepository: ServerRepository? = null,
            comfyUiRepository: ComfyUiRepository? = null,
            discoveryFilterStore: DiscoveryFilterStore? = null,
            dependencySyncGateway: DependencySyncGateway? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
                    return LibraryViewModel(
                        promptRepository = promptRepository,
                        localImageStore = localImageStore,
                        serverRepository = serverRepository,
                        comfyUiRepository = comfyUiRepository,
                        discoveryFilterStore = discoveryFilterStore,
                        dependencySyncGateway = dependencySyncGateway,
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }

        internal fun buildSafeWorkflowFilename(title: String, promptId: String): String {
            val cleaned = title
                .trim()
                .replace(UNSAFE_FILENAME_REGEX, "_")
                .trim('_', '.')
                .take(48)
            val stem = cleaned.ifBlank {
                "atelierp_${promptId.take(8).ifBlank { "workflow" }}"
            }
            return if (stem.endsWith(".json", ignoreCase = true)) stem else "$stem.json"
        }

        internal fun applyFilterAndSort(
            items: List<PromptSummaryWithImages>,
            query: String,
            selectedTag: String?,
            selectedBaseModel: String?,
            sortOrder: PromptSortOrder,
        ): List<PromptSummaryWithImages> {
            val tokens = query
                .trim()
                .split(Regex("""\s+"""))
                .filter { it.isNotEmpty() }
                .map { it.lowercase() }

            val filtered = items.filter { item ->
                val prompt = item.prompt
                val tagMatches = selectedTag.isNullOrBlank() ||
                    prompt.tags.any { it.equals(selectedTag, ignoreCase = true) }
                if (!tagMatches) return@filter false

                val modelMatches = selectedBaseModel.isNullOrBlank() ||
                    prompt.baseModel.equals(selectedBaseModel, ignoreCase = true)
                if (!modelMatches) return@filter false

                if (tokens.isEmpty()) return@filter true

                val searchableFields = buildList {
                    add(prompt.title)
                    add(prompt.positivePrompt)
                    add(prompt.negativePrompt)
                    add(prompt.baseModel)
                    add(prompt.notes)
                    addAll(prompt.tags)
                    prompt.loras.forEach { add(it.name) }
                }.map { it.lowercase() }

                tokens.all { token ->
                    searchableFields.any { field -> field.contains(token) }
                }
            }

            return when (sortOrder) {
                PromptSortOrder.UPDATED_DESC ->
                    filtered.sortedByDescending { it.prompt.updatedAt }
                PromptSortOrder.CREATED_DESC ->
                    filtered.sortedByDescending { it.prompt.createdAt }
                PromptSortOrder.IMAGE_COUNT_DESC ->
                    filtered.sortedWith(
                        compareByDescending<PromptSummaryWithImages> { it.imageCount }
                            .thenByDescending { it.prompt.updatedAt },
                    )
                PromptSortOrder.TITLE_ASC ->
                    filtered.sortedWith(
                        compareBy<PromptSummaryWithImages> { it.prompt.title.lowercase() }
                            .thenByDescending { it.prompt.updatedAt },
                    )
            }
        }

        internal fun normalizeTags(rawTags: List<String>): List<String> {
            val seen = LinkedHashSet<String>()
            val result = mutableListOf<String>()
            for (tag in rawTags) {
                val cleaned = tag.trim().removePrefix("#").trim()
                if (cleaned.isEmpty()) continue
                if (seen.add(cleaned.lowercase())) {
                    result.add(cleaned)
                }
            }
            return result
        }

        internal fun normalizeLoras(rawLoras: List<LoraSpec>): List<LoraSpec> {
            val seen = LinkedHashMap<String, LoraSpec>()
            for (lora in rawLoras) {
                val cleanedName = lora.name.trim()
                if (cleanedName.isEmpty()) continue
                seen[cleanedName.lowercase()] = lora.copy(name = cleanedName)
            }
            return seen.values.toList()
        }

        internal fun deriveTitleFromText(text: String): String? {
            val singleLine = text
                .replace("\r\n", " ")
                .replace('\n', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (singleLine.isEmpty()) return null
            val firstSegment = singleLine.substringBefore(',').trim().ifEmpty { singleLine }
            return if (firstSegment.length > 28) {
                firstSegment.take(28).trimEnd() + "…"
            } else {
                firstSegment
            }
        }

        internal fun extractFirstUrl(text: String): String? =
            URL_REGEX.find(text)?.value?.trimEnd('.', ',', ';', ')', ']', '>', '。', '，')
    }
}
