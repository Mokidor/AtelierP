package com.mokidor.atelierp.ui.discover

import androidx.lifecycle.ViewModel
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowBuilder
import com.mokidor.atelierp.domain.comfyui.DiscoveryUrlBuilder
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelFile
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.PngMetadataParser
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DiscoveryFilterStore
import com.mokidor.atelierp.domain.repository.DiscoveryRepository
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class DiscoverUiState(
    val sites: List<DiscoverySiteConfig> = emptyList(),
    val hiddenNsfwSiteCount: Int = 0,
    val activeSite: DiscoverySiteConfig? = null,
    val activeComfyServer: ComfyServerConfig? = null,
    val tab: DiscoveryTab = DiscoveryTab.IMAGES,
    val period: DiscoveryPeriod = DiscoveryPeriod.WEEK,
    val sort: DiscoverySort = DiscoverySort.MOST_REACTIONS,
    val baseModel: String = "",
    val modelType: String = "",
    val query: String = "",
    val contentFilters: DiscoveryContentFilters = DiscoveryContentFilters(),
    val hideNsfw: Boolean = false,
    val blurNsfw: Boolean = true,
    val images: List<DiscoveryImageItem> = emptyList(),
    val models: List<DiscoveryModelItem> = emptyList(),
    val nextCursor: String? = null,
    val nextPageUrl: String? = null,
    val totalScannedCount: Int = 0,
    val totalScannedPages: Int = 0,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val actionMessage: String? = null,
    val actionProgressMessage: String? = null,
    val lastCollectedPromptId: String? = null,
    val isPerformingAction: Boolean = false,
    val selectedImage: DiscoveryImageItem? = null,
    val selectedModel: DiscoveryModelItem? = null,
) {
    val isPeriodIgnoredBySearch: Boolean
        get() = tab != DiscoveryTab.IMAGES && query.isNotBlank()

    val hasMore: Boolean
        get() = !nextCursor.isNullOrBlank() || !nextPageUrl.isNullOrBlank()

    val isFilterActive: Boolean
        get() = contentFilters.isActive

    val allSitesHiddenBySafeMode: Boolean
        get() = hideNsfw && sites.isEmpty() && hiddenNsfwSiteCount > 0

    val displayedImages: List<DiscoveryImageItem>
        get() {
            val q = query.trim()
            if (tab != DiscoveryTab.IMAGES || q.isEmpty()) return images
            return images.filter { item ->
                item.username.contains(q, ignoreCase = true) ||
                    item.meta?.positivePrompt?.contains(q, ignoreCase = true) == true ||
                    item.meta?.baseModel?.contains(q, ignoreCase = true) == true ||
                    item.resources.any { res ->
                        res.name.contains(q, ignoreCase = true) ||
                            res.fileName.contains(q, ignoreCase = true)
                    } ||
                    item.id.contains(q, ignoreCase = true)
            }
        }

    val matchedCount: Int
        get() = if (tab == DiscoveryTab.IMAGES) displayedImages.size else models.size
}

class DiscoverViewModel(
    private val discoverySiteRepository: DiscoverySiteRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val promptRepository: PromptRepository,
    private val localImageStore: LocalImageStore,
    private val serverRepository: ServerRepository,
    private val comfyUiRepository: ComfyUiRepository,
    private val workflowTemplateRepository: WorkflowTemplateRepository,
    private val discoveryFilterStore: DiscoveryFilterStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private val localHideNsfw = MutableStateFlow(false)
    private val seenIds = HashSet<Long>()
    private var fetchJob: Job? = null
    private var searchDebounceJob: Job? = null

    init {
        observeContentFilters()
        observeSitesAndSafeMode()
        observeActiveComfyServer()
    }

    private fun observeContentFilters() {
        val store = discoveryFilterStore ?: return
        viewModelScope.launch {
            store.filters.collect { persisted ->
                if (persisted == _uiState.value.contentFilters) return@collect
                _uiState.update { it.copy(contentFilters = persisted) }
                if (_uiState.value.activeSite != null) {
                    resetAndLoadFirstPage()
                }
            }
        }
    }

    private fun observeSitesAndSafeMode() {
        val hideNsfwFlow = discoveryFilterStore?.hideNsfw ?: localHideNsfw
        viewModelScope.launch {
            combine(
                discoverySiteRepository.observeSites(),
                discoverySiteRepository.observeActiveSite(),
                hideNsfwFlow,
            ) { allSites, rawActiveSite, hideNsfw ->
                Triple(allSites, rawActiveSite, hideNsfw)
            }.collect { (allSites, rawActiveSite, hideNsfw) ->
                val visibleSites = if (hideNsfw) {
                    allSites.filterNot { NsfwContentDetector.isSiteHiddenBySafeMode(it, true) }
                } else {
                    allSites
                }
                val hiddenCount = (allSites.size - visibleSites.size).coerceAtLeast(0)

                val resolvedActive = when {
                    rawActiveSite != null && !NsfwContentDetector.isSiteHiddenBySafeMode(rawActiveSite, hideNsfw) ->
                        visibleSites.firstOrNull { it.id == rawActiveSite.id } ?: rawActiveSite
                    rawActiveSite != null && NsfwContentDetector.isSiteHiddenBySafeMode(rawActiveSite, hideNsfw) ->
                        visibleSites.firstOrNull()
                    else -> null
                }

                val prevState = _uiState.value
                val prevSite = prevState.activeSite
                val siteSwitched = prevSite?.id != resolvedActive?.id
                val configChanged = prevSite != null && resolvedActive != null && prevSite.id == resolvedActive.id && (
                    prevSite.baseUrl != resolvedActive.baseUrl ||
                        prevSite.nsfwEnabled != resolvedActive.nsfwEnabled ||
                        prevSite.isNsfwSite != resolvedActive.isNsfwSite
                    )
                val hideNsfwChanged = prevState.hideNsfw != hideNsfw
                val blurChanged = prevSite != null && resolvedActive != null &&
                    prevSite.id == resolvedActive.id && prevSite.blurNsfw != resolvedActive.blurNsfw

                val shouldReload = resolvedActive != null && (siteSwitched || configChanged || hideNsfwChanged)

                _uiState.update { current ->
                    current.copy(
                        sites = visibleSites,
                        hiddenNsfwSiteCount = hiddenCount,
                        activeSite = resolvedActive,
                        hideNsfw = hideNsfw,
                        blurNsfw = when {
                            resolvedActive == null -> true
                            siteSwitched -> resolvedActive.blurNsfw
                            blurChanged -> resolvedActive.blurNsfw
                            else -> current.blurNsfw
                        },
                        images = if (resolvedActive == null) emptyList() else current.images,
                        models = if (resolvedActive == null) emptyList() else current.models,
                        nextCursor = if (resolvedActive == null) null else current.nextCursor,
                        nextPageUrl = if (resolvedActive == null) null else current.nextPageUrl,
                        totalScannedCount = if (resolvedActive == null) 0 else current.totalScannedCount,
                        totalScannedPages = if (resolvedActive == null) 0 else current.totalScannedPages,
                        errorMessage = if (resolvedActive == null) null else current.errorMessage,
                        selectedImage = if (resolvedActive == null || hideNsfwChanged) null else current.selectedImage,
                        selectedModel = if (resolvedActive == null || hideNsfwChanged) null else current.selectedModel,
                    )
                }

                if (resolvedActive == null) {
                    fetchJob?.cancel()
                    seenIds.clear()
                } else if (shouldReload) {
                    resetAndLoadFirstPage()
                }
            }
        }
    }

    private fun observeActiveComfyServer() {
        viewModelScope.launch {
            serverRepository.observeActiveServer().collect { server ->
                _uiState.update { it.copy(activeComfyServer = server) }
            }
        }
    }

    fun selectSite(siteId: String) {
        viewModelScope.launch {
            runCatching { discoverySiteRepository.setActiveSite(siteId) }
                .onFailure { err ->
                    _uiState.update { it.copy(actionMessage = UserErrorMapper.toUserMessage(err)) }
                }
        }
    }

    fun selectTab(tab: DiscoveryTab) {
        val current = _uiState.value
        if (current.tab == tab) return
        val normalizedSort = normalizeSortForTab(tab, current.sort)
        _uiState.update {
            it.copy(
                tab = tab,
                sort = normalizedSort,
                errorMessage = null,
                selectedImage = null,
                selectedModel = null,
            )
        }
        resetAndLoadFirstPage()
    }

    fun selectPeriod(period: DiscoveryPeriod) {
        val current = _uiState.value
        if (current.period == period) return
        _uiState.update { it.copy(period = period) }
        if (!current.isPeriodIgnoredBySearch) {
            resetAndLoadFirstPage()
        }
    }

    fun selectSort(sort: DiscoverySort) {
        val current = _uiState.value
        val validSort = normalizeSortForTab(current.tab, sort)
        if (current.sort == validSort) return
        _uiState.update { it.copy(sort = validSort) }
        resetAndLoadFirstPage()
    }

    fun selectBaseModel(baseModel: String) {
        val trimmed = baseModel.trim()
        if (_uiState.value.baseModel == trimmed) return
        _uiState.update { it.copy(baseModel = trimmed) }
        if (_uiState.value.tab != DiscoveryTab.IMAGES) {
            resetAndLoadFirstPage()
        }
    }

    fun selectModelType(modelType: String) {
        val trimmed = modelType.trim()
        if (_uiState.value.modelType == trimmed) return
        _uiState.update { it.copy(modelType = trimmed) }
        if (_uiState.value.tab == DiscoveryTab.MODELS) {
            resetAndLoadFirstPage()
        }
    }

    fun setMediaFilter(mediaFilter: MediaFilter) {
        val current = _uiState.value.contentFilters
        if (current.mediaFilter == mediaFilter) return
        applyContentFilters(current.copy(mediaFilter = mediaFilter))
    }

    fun toggleOnlyWithWorkflow() {
        val current = _uiState.value.contentFilters
        applyContentFilters(current.copy(onlyWithWorkflow = !current.onlyWithWorkflow))
    }

    fun toggleOnlyWithPrompt() {
        val current = _uiState.value.contentFilters
        applyContentFilters(current.copy(onlyWithPrompt = !current.onlyWithPrompt))
    }

    fun toggleOnlyWithLora() {
        val current = _uiState.value.contentFilters
        applyContentFilters(current.copy(onlyWithLora = !current.onlyWithLora))
    }

    fun clearContentFilters() {
        if (!_uiState.value.contentFilters.isActive) return
        val cleared = DiscoveryContentFilters()
        _uiState.update { it.copy(contentFilters = cleared) }
        viewModelScope.launch {
            runCatching { discoveryFilterStore?.resetFilters() }
        }
        resetAndLoadFirstPage()
    }

    private fun applyContentFilters(next: DiscoveryContentFilters) {
        _uiState.update { it.copy(contentFilters = next) }
        viewModelScope.launch {
            runCatching { discoveryFilterStore?.updateFilters(next) }
        }
        resetAndLoadFirstPage()
    }

    fun setHideNsfw(enabled: Boolean) {
        localHideNsfw.value = enabled
        viewModelScope.launch {
            runCatching { discoveryFilterStore?.setHideNsfw(enabled) }
        }
    }

    fun toggleHideNsfw() {
        setHideNsfw(!_uiState.value.hideNsfw)
    }

    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query) }
        searchDebounceJob?.cancel()
        if (_uiState.value.tab != DiscoveryTab.IMAGES) {
            searchDebounceJob = viewModelScope.launch {
                delay(450L)
                resetAndLoadFirstPage()
            }
        }
    }

    fun submitSearch() {
        searchDebounceJob?.cancel()
        if (_uiState.value.tab != DiscoveryTab.IMAGES) {
            resetAndLoadFirstPage()
        }
    }

    fun clearSearch() {
        searchDebounceJob?.cancel()
        val wasBlank = _uiState.value.query.isBlank()
        _uiState.update { it.copy(query = "") }
        if (!wasBlank && _uiState.value.tab != DiscoveryTab.IMAGES) {
            resetAndLoadFirstPage()
        }
    }

    fun toggleBlurNsfw() {
        _uiState.update { it.copy(blurNsfw = !it.blurNsfw) }
    }

    fun openImageDetail(item: DiscoveryImageItem) {
        _uiState.update { it.copy(selectedImage = item) }
    }

    fun dismissImageDetail() {
        _uiState.update { it.copy(selectedImage = null) }
    }

    fun openModelDetail(item: DiscoveryModelItem) {
        _uiState.update { it.copy(selectedModel = item) }
    }

    fun dismissModelDetail() {
        _uiState.update { it.copy(selectedModel = null) }
    }

    fun consumeActionMessage() {
        _uiState.update { it.copy(actionMessage = null, lastCollectedPromptId = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun refresh() {
        resetAndLoadFirstPage()
    }

    fun loadFirstPage() {
        resetAndLoadFirstPage()
    }

    private fun resetAndLoadFirstPage() {
        val state = _uiState.value
        val site = state.activeSite ?: return

        fetchJob?.cancel()
        seenIds.clear()

        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    images = emptyList(),
                    models = emptyList(),
                    nextCursor = null,
                    nextPageUrl = null,
                    totalScannedCount = 0,
                    totalScannedPages = 0,
                    isLoading = true,
                    isLoadingMore = false,
                    errorMessage = null,
                )
            }

            val query = buildQuery(state, site, cursor = null)
            when (state.tab) {
                DiscoveryTab.IMAGES -> {
                    discoveryRepository.fetchImages(site, query)
                        .onSuccess { page ->
                            val filteredItems = page.items
                                .let { list -> if (state.hideNsfw) list.filterNot { it.isNsfw } else list }
                                .distinctBy { item -> item.id }
                            recordSeenIds(page.items.map { it.id })
                            _uiState.update {
                                it.copy(
                                    images = filteredItems,
                                    nextCursor = page.nextCursor,
                                    nextPageUrl = page.nextPageUrl,
                                    totalScannedCount = page.scannedCount,
                                    totalScannedPages = page.scannedPages,
                                    isLoading = false,
                                    errorMessage = null,
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = UserErrorMapper.toUserMessage(err),
                                )
                            }
                        }
                }
                DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> {
                    discoveryRepository.fetchModels(site, query)
                        .onSuccess { page ->
                            val filteredItems = page.items
                                .let { list ->
                                    if (state.hideNsfw) {
                                        list.filterNot { it.nsfw || it.selectedPreview?.isNsfw == true }
                                    } else {
                                        list
                                    }
                                }
                                .distinctBy { item -> item.id }
                            recordSeenIds(page.items.map { it.id })
                            _uiState.update {
                                it.copy(
                                    models = filteredItems,
                                    nextCursor = page.nextCursor,
                                    nextPageUrl = page.nextPageUrl,
                                    totalScannedCount = page.scannedCount,
                                    totalScannedPages = page.scannedPages,
                                    isLoading = false,
                                    errorMessage = null,
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = UserErrorMapper.toUserMessage(err),
                                )
                            }
                        }
                }
            }
        }
    }

    fun loadMore() {
        val state = _uiState.value
        val site = state.activeSite ?: return
        if (state.isLoading || state.isLoadingMore || !state.hasMore) return

        val cursor = resolveCursor(state.nextCursor, state.nextPageUrl)
        if (cursor.isNullOrBlank()) {
            _uiState.update { it.copy(nextCursor = null, nextPageUrl = null) }
            return
        }

        fetchJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true, errorMessage = null) }
            val query = buildQuery(state, site, cursor = cursor)
            when (state.tab) {
                DiscoveryTab.IMAGES -> {
                    discoveryRepository.fetchImages(site, query)
                        .onSuccess { page ->
                            val safeBatch = if (state.hideNsfw) {
                                page.items.filterNot { it.isNsfw }
                            } else {
                                page.items
                            }
                            recordSeenIds(page.items.map { it.id })
                            _uiState.update { current ->
                                val merged = (current.images + safeBatch).distinctBy { it.id }
                                current.copy(
                                    images = merged,
                                    nextCursor = page.nextCursor,
                                    nextPageUrl = page.nextPageUrl,
                                    totalScannedCount = current.totalScannedCount + page.scannedCount,
                                    totalScannedPages = current.totalScannedPages + page.scannedPages,
                                    isLoadingMore = false,
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isLoadingMore = false,
                                    actionMessage = UserErrorMapper.toUserMessage(err),
                                )
                            }
                        }
                }
                DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> {
                    discoveryRepository.fetchModels(site, query)
                        .onSuccess { page ->
                            val safeBatch = if (state.hideNsfw) {
                                page.items.filterNot { it.nsfw || it.selectedPreview?.isNsfw == true }
                            } else {
                                page.items
                            }
                            recordSeenIds(page.items.map { it.id })
                            _uiState.update { current ->
                                val merged = (current.models + safeBatch).distinctBy { it.id }
                                current.copy(
                                    models = merged,
                                    nextCursor = page.nextCursor,
                                    nextPageUrl = page.nextPageUrl,
                                    totalScannedCount = current.totalScannedCount + page.scannedCount,
                                    totalScannedPages = current.totalScannedPages + page.scannedPages,
                                    isLoadingMore = false,
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isLoadingMore = false,
                                    actionMessage = UserErrorMapper.toUserMessage(err),
                                )
                            }
                        }
                }
            }
        }
    }

    private fun recordSeenIds(ids: Iterable<String>) {
        ids.forEach { raw ->
            raw.trim().toLongOrNull()?.let(seenIds::add)
        }
    }

    fun collectImage(
        item: DiscoveryImageItem,
        thenGenerate: Boolean = false,
        onCollected: (promptId: String, thenGenerate: Boolean) -> Unit = { _, _ -> },
    ) {
        val site = _uiState.value.activeSite
        if (site == null) {
            _uiState.update { it.copy(actionMessage = "未选择发现榜站点") }
            return
        }
        if (_uiState.value.isPerformingAction) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPerformingAction = true,
                    actionProgressMessage = "正在补拉工作流并反查 LoRA/底模资源...",
                )
            }
            try {
                // Step 1: postId fallback when workflow API JSON is missing from list response
                var workingMeta = item.meta
                val resourceCandidates = mutableListOf<PromptResource>()
                resourceCandidates.addAll(item.resources)
                item.meta?.resources?.let(resourceCandidates::addAll)

                val needsPostFallback = (
                    !item.hasWorkflow ||
                        workingMeta?.workflowApiJson.isNullOrBlank()
                    ) && !item.postId.isNullOrBlank()

                if (needsPostFallback) {
                    _uiState.update {
                        it.copy(actionProgressMessage = "正在补拉工作流并反查 LoRA/底模资源...")
                    }
                    val postItem = runCatching {
                        discoveryRepository.fetchImageByPostId(
                            site = site,
                            postId = item.postId!!,
                            targetImageId = item.id,
                        ).getOrNull()
                    }.getOrNull()

                    if (postItem != null) {
                        workingMeta = mergeMetadata(primary = workingMeta, fallback = postItem.meta)
                        resourceCandidates.addAll(postItem.resources)
                        postItem.meta?.resources?.let(resourceCandidates::addAll)
                    }
                }

                // Step 2: Download original image bytes & PNG binary chunk fallback
                val isVideo = item.isVideo || DiscoveryUrlBuilder.isVideoUrl(item.url)
                var downloadedBytes: ByteArray? = null
                var pngMeta: ParsedMetadata? = null

                if (!isVideo && item.url.isNotBlank()) {
                    _uiState.update {
                        it.copy(actionProgressMessage = "正在下载原图并解析 PNG 工作流元数据...")
                    }
                    val mediaResult = discoveryRepository.downloadMediaBytes(site, item.url)
                    if (mediaResult.isFailure) {
                        val err = mediaResult.exceptionOrNull()
                        _uiState.update {
                            it.copy(
                                isPerformingAction = false,
                                actionProgressMessage = null,
                                actionMessage = "下载原图失败：${
                                    err?.let { t -> UserErrorMapper.toUserMessage(t) } ?: "未知错误"
                                }",
                            )
                        }
                        return@launch
                    }
                    downloadedBytes = mediaResult.getOrNull()
                    if (downloadedBytes != null && PngMetadataParser.isPng(downloadedBytes)) {
                        pngMeta = runCatching { PngMetadataParser.parse(downloadedBytes) }.getOrNull()
                    }
                }

                val mergedMeta = mergeMetadata(primary = workingMeta, fallback = pngMeta)
                pngMeta?.resources?.let(resourceCandidates::addAll)
                mergedMeta.loras.forEach { lora ->
                    if (lora.name.isNotBlank()) {
                        resourceCandidates.add(
                            PromptResource(
                                name = lora.name,
                                type = "LORA",
                                weight = lora.strengthModel,
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                            ),
                        )
                    }
                }

                val dedupedResources = MetaResourceExtractor.mergeResources(resourceCandidates)

                // Step 3: Auto-resolve download URLs & filenames against active configured site
                val enrichedResources = if (dedupedResources.isNotEmpty()) {
                    _uiState.update {
                        it.copy(actionProgressMessage = "正在补拉工作流并反查 LoRA/底模资源...")
                    }
                    val resolved = runCatching {
                        discoveryRepository.enrichResources(site, dedupedResources)
                    }.getOrDefault(dedupedResources)
                    MetaResourceExtractor.mergeResources(resolved)
                } else {
                    emptyList()
                }

                // Step 4: Backfill baseModel & loras onto PromptEntry and save
                val finalBaseModel = resolveBackfilledBaseModel(
                    currentBaseModel = mergedMeta.baseModel,
                    resources = enrichedResources,
                )
                val finalLoras = resolveBackfilledLoras(
                    existingLoras = mergedMeta.loras,
                    resources = enrichedResources,
                )
                val workflowApiJson = mergedMeta.workflowApiJson?.takeIf { it.isNotBlank() }
                val workflowUiJson = mergedMeta.workflowUiJson?.takeIf { it.isNotBlank() }
                val hasCapturedWorkflow = workflowApiJson != null || workflowUiJson != null

                val now = System.currentTimeMillis()
                val promptId = UUID.randomUUID().toString()
                val sourceUrl = item.sourcePageUrl.ifBlank {
                    runCatching { DiscoveryUrlBuilder.buildImagePageUrl(site.baseUrl, item.id) }
                        .getOrDefault(item.url)
                }

                val notesLines = buildList {
                    if (item.username.isNotBlank()) add("创作者：${item.username}")
                    if (item.nsfwLevel.isNotBlank()) add("分级：${item.nsfwLevel}")
                    if (hasCapturedWorkflow) {
                        val nodeHint = mergedMeta.workflowNodeCount
                            .takeIf { it > 0 }
                            ?.let { "（$it 节点）" }
                            .orEmpty()
                        add("已自动捕获原 ComfyUI 工作流$nodeHint")
                    }
                    if (isVideo) add("来源为视频预览，仅收录元数据与页面链接。")
                }

                val tags = buildList {
                    add("发现榜")
                    if (hasCapturedWorkflow) add("含工作流")
                    if (finalBaseModel.isNotBlank()) add(finalBaseModel)
                }.distinct()

                val entryIsNsfw = item.isNsfw ||
                    site.isNsfwSite ||
                    NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = mergedMeta.positivePrompt,
                        tags = tags,
                        explicitFlag = item.isNsfw,
                    )

                val entry = PromptEntry(
                    id = promptId,
                    title = buildImageTitle(item, mergedMeta),
                    positivePrompt = mergedMeta.positivePrompt,
                    negativePrompt = mergedMeta.negativePrompt,
                    tags = tags,
                    baseModel = finalBaseModel,
                    loras = finalLoras,
                    seed = mergedMeta.seed,
                    steps = mergedMeta.steps,
                    cfg = mergedMeta.cfg,
                    sampler = mergedMeta.sampler,
                    scheduler = mergedMeta.scheduler,
                    width = mergedMeta.width ?: item.width.takeIf { it > 0 },
                    height = mergedMeta.height ?: item.height.takeIf { it > 0 },
                    sourceUrl = sourceUrl,
                    notes = notesLines.joinToString("\n"),
                    createdAt = now,
                    updatedAt = now,
                    workflowApiJson = workflowApiJson,
                    workflowUiJson = workflowUiJson,
                    resources = enrichedResources,
                    isNsfw = entryIsNsfw,
                )

                val savedEntry = promptRepository.upsertPrompt(entry)

                if (downloadedBytes != null) {
                    val ext = detectImageExtension(item.url, downloadedBytes)
                    val stored = localImageStore.importImageBytes(downloadedBytes, extension = ext)
                    val imageId = UUID.randomUUID().toString()
                    val promptImage = PromptImage(
                        id = imageId,
                        promptId = savedEntry.id,
                        localPath = stored.localPath,
                        sourceRef = "discover:${site.id}:image:${item.id}",
                        width = stored.width.takeIf { it > 0 } ?: item.width,
                        height = stored.height.takeIf { it > 0 } ?: item.height,
                        fileSize = stored.fileSize,
                        isCover = true,
                        createdAt = now,
                        isNsfw = entryIsNsfw,
                    )
                    val savedImage = promptRepository.addImageToPrompt(
                        promptId = savedEntry.id,
                        image = promptImage,
                        setAsCoverIfFirst = true,
                    )
                    promptRepository.setCoverImage(savedEntry.id, savedImage.id)
                }

                val capturedSummary = buildList {
                    if (!isVideo && downloadedBytes != null) add("原图")
                    if (finalLoras.isNotEmpty()) add("${finalLoras.size} 个 LoRA")
                    if (hasCapturedWorkflow) add("原工作流")
                }.joinToString(" + ")

                val message = when {
                    thenGenerate && hasCapturedWorkflow -> "已收录（$capturedSummary），正在用原工作流前往生图工作台"
                    thenGenerate -> "已收录提示词与资源，正在前往生图工作台"
                    isVideo -> "已收录视频条目提示词与资源到提示词库"
                    capturedSummary.isNotBlank() -> "已收录（$capturedSummary）到提示词库"
                    else -> "已收录原图与完整参数到提示词库"
                }

                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = message,
                        lastCollectedPromptId = if (thenGenerate) null else savedEntry.id,
                        selectedImage = if (thenGenerate) null else it.selectedImage,
                    )
                }
                onCollected(savedEntry.id, thenGenerate)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = UserErrorMapper.toUserMessage(e),
                    )
                }
            }
        }
    }

    fun collectModelSamplePrompt(
        model: DiscoveryModelItem,
        version: DiscoveryModelVersion,
        preview: DiscoveryImageItem?,
        onCollected: (promptId: String) -> Unit = {},
    ) {
        val site = _uiState.value.activeSite
        if (site == null) {
            _uiState.update { it.copy(actionMessage = "未选择发现榜站点") }
            return
        }
        if (_uiState.value.isPerformingAction) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPerformingAction = true,
                    actionProgressMessage = "正在收录示例提示词与关联资源...",
                )
            }
            try {
                val isPreviewVideo = preview != null &&
                    (preview.isVideo || DiscoveryUrlBuilder.isVideoUrl(preview.url))
                var downloadedBytes: ByteArray? = null
                var pngMeta: ParsedMetadata? = null

                if (preview != null && !isPreviewVideo && preview.url.isNotBlank()) {
                    val mediaRes = discoveryRepository.downloadMediaBytes(site, preview.url)
                    downloadedBytes = mediaRes.getOrNull()
                    if (downloadedBytes != null && PngMetadataParser.isPng(downloadedBytes)) {
                        pngMeta = runCatching { PngMetadataParser.parse(downloadedBytes) }.getOrNull()
                    }
                }

                val mergedMeta = mergeMetadata(primary = preview?.meta, fallback = pngMeta)
                val cleanTriggers = version.trainedWords
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()

                val combinedPositive = buildString {
                    val basePos = mergedMeta.positivePrompt.trim()
                    val missingTriggers = cleanTriggers.filter { tw ->
                        !basePos.contains(tw, ignoreCase = true)
                    }
                    when {
                        basePos.isEmpty() -> append(cleanTriggers.joinToString(", "))
                        missingTriggers.isNotEmpty() -> {
                            append(missingTriggers.joinToString(", "))
                            append(", ")
                            append(basePos)
                        }
                        else -> append(basePos)
                    }
                }

                val primaryFile = version.files.firstOrNull { it.primary }
                    ?: version.files.firstOrNull()
                val modelSelfResource = PromptResource(
                    name = model.name.ifBlank { version.name },
                    fileName = primaryFile?.name.orEmpty(),
                    type = MetaResourceExtractor.normalizeResourceType(model.type),
                    weight = if (MetaResourceExtractor.isLoraType(model.type)) 1.0f else null,
                    modelVersionId = version.id.takeIf { it.isNotBlank() },
                    downloadUrl = primaryFile?.downloadUrl?.takeIf { it.isNotBlank() }
                        ?: version.downloadUrl.takeIf { it.isNotBlank() },
                    suggestedSubdir = ModelDirMapper.defaultDirForModelType(model.type),
                )

                val allResources = MetaResourceExtractor.mergeResources(
                    buildList {
                        add(modelSelfResource)
                        preview?.resources?.let(::addAll)
                        addAll(mergedMeta.resources)
                    },
                )

                val loras = resolveBackfilledLoras(
                    existingLoras = mergedMeta.loras,
                    resources = allResources,
                )

                val now = System.currentTimeMillis()
                val promptId = UUID.randomUUID().toString()
                val sourceUrl = model.sourcePageUrl.ifBlank {
                    runCatching { DiscoveryUrlBuilder.buildModelPageUrl(site.baseUrl, model.id) }
                        .getOrDefault("")
                }

                val notes = buildList {
                    add("模型：${model.name}（${model.type}）")
                    if (version.name.isNotBlank()) add("版本：${version.name}")
                    if (model.creatorName.isNotBlank()) add("创作者：${model.creatorName}")
                    if (cleanTriggers.isNotEmpty()) {
                        add("触发词：${cleanTriggers.joinToString(", ")}")
                    }
                    if (isPreviewVideo) {
                        add("所选预览为视频，仅收录示例提示词与参数。")
                    }
                }.joinToString("\n")

                val resolvedBaseModel = resolveBackfilledBaseModel(
                    currentBaseModel = mergedMeta.baseModel.ifBlank { version.baseModel },
                    resources = allResources,
                )
                val tags = buildList {
                    add("发现榜")
                    if (model.type.isNotBlank()) add(model.type)
                    if (resolvedBaseModel.isNotBlank()) add(resolvedBaseModel)
                    addAll(model.tags.take(4))
                }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

                val entryIsNsfw = model.nsfw ||
                    (preview?.isNsfw == true) ||
                    site.isNsfwSite ||
                    NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = combinedPositive,
                        tags = tags,
                        explicitFlag = model.nsfw || (preview?.isNsfw == true),
                    )

                val entry = PromptEntry(
                    id = promptId,
                    title = listOf(model.name, version.name)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .take(64)
                        .ifBlank { "模型示例 #${model.id}" },
                    positivePrompt = combinedPositive,
                    negativePrompt = mergedMeta.negativePrompt,
                    tags = tags,
                    baseModel = resolvedBaseModel,
                    loras = loras,
                    seed = mergedMeta.seed,
                    steps = mergedMeta.steps,
                    cfg = mergedMeta.cfg,
                    sampler = mergedMeta.sampler,
                    scheduler = mergedMeta.scheduler,
                    width = mergedMeta.width ?: preview?.width?.takeIf { it > 0 },
                    height = mergedMeta.height ?: preview?.height?.takeIf { it > 0 },
                    sourceUrl = sourceUrl,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    workflowApiJson = mergedMeta.workflowApiJson?.takeIf { it.isNotBlank() },
                    workflowUiJson = mergedMeta.workflowUiJson?.takeIf { it.isNotBlank() },
                    resources = allResources,
                    isNsfw = entryIsNsfw,
                )

                val savedEntry = promptRepository.upsertPrompt(entry)

                if (downloadedBytes != null && preview != null) {
                    val ext = detectImageExtension(preview.url, downloadedBytes)
                    val stored = localImageStore.importImageBytes(downloadedBytes, extension = ext)
                    val promptImage = PromptImage(
                        id = UUID.randomUUID().toString(),
                        promptId = savedEntry.id,
                        localPath = stored.localPath,
                        sourceRef = "discover:${site.id}:model:${model.id}:v:${version.id}:img:${preview.id}",
                        width = stored.width.takeIf { it > 0 } ?: preview.width,
                        height = stored.height.takeIf { it > 0 } ?: preview.height,
                        fileSize = stored.fileSize,
                        isCover = true,
                        createdAt = now,
                        isNsfw = entryIsNsfw,
                    )
                    val savedImg = promptRepository.addImageToPrompt(
                        promptId = savedEntry.id,
                        image = promptImage,
                        setAsCoverIfFirst = true,
                    )
                    promptRepository.setCoverImage(savedEntry.id, savedImg.id)
                }

                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = "已收录示例提示词、触发词与关联资源到提示词库",
                        lastCollectedPromptId = savedEntry.id,
                    )
                }
                onCollected(savedEntry.id)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = UserErrorMapper.toUserMessage(e),
                    )
                }
            }
        }
    }

    fun pushModelRemoteDownload(
        model: DiscoveryModelItem,
        version: DiscoveryModelVersion,
        file: DiscoveryModelFile,
        targetDirOverride: String? = null,
    ) {
        val server = _uiState.value.activeComfyServer
        if (server == null) {
            _uiState.update { it.copy(actionMessage = "请先在「站点与服务器管理」中配置并激活 ComfyUI 服务器") }
            return
        }
        if (!server.capabilities.supportsColabDownloader) {
            _uiState.update {
                it.copy(
                    actionMessage = "当前服务器「${server.alias}」未探测到远程下载扩展能力，请先在设置中测试连通性。",
                )
            }
            return
        }
        val downloadUrl = file.downloadUrl.ifBlank { version.downloadUrl }.trim()
        if (downloadUrl.isEmpty()) {
            _uiState.update { it.copy(actionMessage = "该文件未提供有效下载地址") }
            return
        }
        if (_uiState.value.isPerformingAction) return

        val resolvedDir = targetDirOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: ModelDirMapper.resolveTargetDir(model.type, server.capabilities.colabDownloadDirs)

        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            comfyUiRepository.submitRemoteDownload(
                server = server,
                url = downloadUrl,
                targetDir = resolvedDir,
                filename = file.name.takeIf { it.isNotBlank() },
            ).onSuccess { task ->
                val displayName = file.name.ifBlank { model.name }
                val idSuffix = task.id.takeIf { it.isNotBlank() }?.let { "（任务 #${it.take(8)}）" }.orEmpty()
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "已推送至「${server.alias}」下载：$displayName → $resolvedDir$idSuffix",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "推送远程下载失败：${UserErrorMapper.toUserMessage(err)}",
                    )
                }
            }
        }
    }

    fun importWorkflowToComfyUi(
        model: DiscoveryModelItem,
        version: DiscoveryModelVersion,
        file: DiscoveryModelFile,
    ) {
        val site = _uiState.value.activeSite
        val server = _uiState.value.activeComfyServer
        if (site == null) {
            _uiState.update { it.copy(actionMessage = "未选择发现榜站点") }
            return
        }
        if (server == null) {
            _uiState.update { it.copy(actionMessage = "请先在「站点与服务器管理」中配置并激活 ComfyUI 服务器") }
            return
        }
        val downloadUrl = file.downloadUrl.ifBlank { version.downloadUrl }.trim()
        if (downloadUrl.isEmpty()) {
            _uiState.update { it.copy(actionMessage = "该工作流文件缺少下载地址") }
            return
        }
        if (_uiState.value.isPerformingAction) return

        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            val jsonResult = discoveryRepository.downloadWorkflowJson(site, downloadUrl)
            if (jsonResult.isFailure) {
                val err = jsonResult.exceptionOrNull()
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "下载工作流 JSON 失败：${
                            err?.let { t -> UserErrorMapper.toUserMessage(t) } ?: "未知错误"
                        }",
                    )
                }
                return@launch
            }

            val rawJson = jsonResult.getOrThrow()
            val safeFilename = sanitizeWorkflowFilename(
                file.name.ifBlank { "${model.name}_${version.name}" },
            )
            comfyUiRepository.uploadWorkflowToUserdata(
                server = server,
                filename = safeFilename,
                contentJson = rawJson,
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "已导入工作流「$safeFilename」到服务器「${server.alias}」",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "上传工作流到服务器失败：${UserErrorMapper.toUserMessage(err)}",
                    )
                }
            }
        }
    }

    fun downloadAndSaveWorkflowAsLocalTemplate(
        model: DiscoveryModelItem,
        version: DiscoveryModelVersion,
        file: DiscoveryModelFile,
    ) {
        val site = _uiState.value.activeSite
        if (site == null) {
            _uiState.update { it.copy(actionMessage = "未选择发现榜站点") }
            return
        }
        val downloadUrl = file.downloadUrl.ifBlank { version.downloadUrl }.trim()
        if (downloadUrl.isEmpty()) {
            _uiState.update { it.copy(actionMessage = "该工作流文件缺少下载地址") }
            return
        }
        if (_uiState.value.isPerformingAction) return

        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            val jsonResult = discoveryRepository.downloadWorkflowJson(site, downloadUrl)
            if (jsonResult.isFailure) {
                val err = jsonResult.exceptionOrNull()
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "下载工作流 JSON 失败：${
                            err?.let { t -> UserErrorMapper.toUserMessage(t) } ?: "未知错误"
                        }",
                    )
                }
                return@launch
            }

            val rawJson = jsonResult.getOrThrow()
            val templateName = listOf(model.name, version.name)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { file.name.removeSuffix(".json") }
            val description = buildString {
                append("来源：发现榜工作流")
                if (model.creatorName.isNotBlank()) append(" · 作者 ${model.creatorName}")
                if (version.baseModel.isNotBlank()) append(" · ${version.baseModel}")
            }
            saveWorkflowTemplateInternal(
                name = templateName,
                json = rawJson,
                description = description,
            )
        }
    }

    fun saveWorkflowAsLocalTemplate(name: String, json: String) {
        if (_uiState.value.isPerformingAction) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            saveWorkflowTemplateInternal(name = name, json = json, description = "")
        }
    }

    private suspend fun saveWorkflowTemplateInternal(
        name: String,
        json: String,
        description: String,
    ) {
        val validation = ComfyWorkflowBuilder.validateCustomTemplate(json)
        if (validation.isFailure) {
            val err = validation.exceptionOrNull()
            val msg = if (err is AppError.UiWorkflowFormatError) {
                "该文件为 ComfyUI 界面格式（nodes/links），无法直接作为本地 API 模板保存；建议点击「导入到当前 ComfyUI 服务器」。"
            } else {
                err?.let { UserErrorMapper.toUserMessage(it) } ?: "工作流格式校验失败"
            }
            _uiState.update {
                it.copy(
                    isPerformingAction = false,
                    actionMessage = msg,
                )
            }
            return
        }

        val now = System.currentTimeMillis()
        val template = WorkflowTemplate(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "未命名工作流模板" },
            description = description,
            apiPromptJson = json,
            createdAt = now,
            updatedAt = now,
        )
        runCatching { workflowTemplateRepository.saveTemplate(template) }
            .onSuccess {
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "已保存本地 API 工作流模板「${template.name}」",
                    )
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionMessage = "保存模板失败：${UserErrorMapper.toUserMessage(err)}",
                    )
                }
            }
    }

    private fun buildQuery(
        state: DiscoverUiState,
        site: DiscoverySiteConfig,
        cursor: String?,
    ): DiscoveryQuery = DiscoveryQuery(
        tab = state.tab,
        period = state.period,
        sort = normalizeSortForTab(state.tab, state.sort),
        baseModel = if (state.tab == DiscoveryTab.IMAGES) "" else state.baseModel,
        modelType = if (state.tab == DiscoveryTab.MODELS) state.modelType else "",
        query = if (state.tab == DiscoveryTab.IMAGES) "" else state.query.trim(),
        cursor = cursor,
        limit = PAGE_SIZE,
        nsfw = if (state.hideNsfw) false else site.nsfwEnabled,
        filters = state.contentFilters,
        seenIds = if (cursor == null) emptySet() else seenIds.toSet(),
    )

    private fun normalizeSortForTab(tab: DiscoveryTab, sort: DiscoverySort): DiscoverySort {
        val allowed = availableSortsFor(tab)
        return if (sort in allowed) sort else allowed.first()
    }

    private fun resolveCursor(nextCursor: String?, nextPageUrl: String?): String? {
        nextCursor?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val url = nextPageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            val rawQuery = URI(url).rawQuery ?: return null
            rawQuery.split('&')
                .asSequence()
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) return@mapNotNull null
                    val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
                    if (key != "cursor") return@mapNotNull null
                    URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                }
                .firstOrNull { it.isNotBlank() }
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun mergeMetadata(
        primary: ParsedMetadata?,
        fallback: ParsedMetadata?,
    ): ParsedMetadata {
        if (primary == null && fallback == null) return ParsedMetadata()
        if (primary == null) return fallback!!
        if (fallback == null) return primary
        return ParsedMetadata(
            positivePrompt = primary.positivePrompt.ifBlank { fallback.positivePrompt },
            negativePrompt = primary.negativePrompt.ifBlank { fallback.negativePrompt },
            baseModel = primary.baseModel.ifBlank { fallback.baseModel },
            loras = primary.loras.ifEmpty { fallback.loras },
            seed = primary.seed.ifBlank { fallback.seed },
            steps = primary.steps ?: fallback.steps,
            cfg = primary.cfg ?: fallback.cfg,
            sampler = primary.sampler.ifBlank { fallback.sampler },
            scheduler = primary.scheduler.ifBlank { fallback.scheduler },
            width = primary.width ?: fallback.width,
            height = primary.height ?: fallback.height,
            rawFormat = primary.rawFormat.ifBlank { fallback.rawFormat },
            resources = MetaResourceExtractor.mergeResources(primary.resources + fallback.resources),
            workflowApiJson = primary.workflowApiJson?.takeIf { it.isNotBlank() }
                ?: fallback.workflowApiJson?.takeIf { it.isNotBlank() },
            workflowUiJson = primary.workflowUiJson?.takeIf { it.isNotBlank() }
                ?: fallback.workflowUiJson?.takeIf { it.isNotBlank() },
            workflowNodeCount = maxOf(primary.workflowNodeCount, fallback.workflowNodeCount),
        )
    }

    private fun resolveBackfilledBaseModel(
        currentBaseModel: String,
        resources: List<PromptResource>,
    ): String {
        val trimmed = currentBaseModel.trim()
        if (trimmed.isNotEmpty()) return trimmed
        val baseResource = resources.firstOrNull { res ->
            res.type.equals("Checkpoint", ignoreCase = true) ||
                res.type.equals("DiffusionModel", ignoreCase = true)
        } ?: return ""
        return baseResource.name.trim()
            .takeIf { it.isNotEmpty() && !it.startsWith("Checkpoint #") && !it.startsWith("DiffusionModel #") }
            ?: baseResource.fileName.trim().takeIf { it.isNotEmpty() }
            ?: baseResource.name.trim()
    }

    private fun resolveBackfilledLoras(
        existingLoras: List<LoraSpec>,
        resources: List<PromptResource>,
    ): List<LoraSpec> {
        val result = mutableListOf<LoraSpec>()
        val seenKeys = mutableSetOf<String>()

        fun normalizeKey(raw: String): String =
            raw.trim()
                .replace('\\', '/')
                .substringAfterLast('/')
                .replace(Regex("""\.(safetensors|ckpt|pt|pth|bin|gguf|onnx)$""", RegexOption.IGNORE_CASE), "")
                .lowercase()
                .replace(Regex("""[^a-z0-9\u4e00-\u9fff]"""), "")

        resources.filter { MetaResourceExtractor.isLoraType(it.type) }.forEach { res ->
            val preferredName = res.fileName.trim().ifBlank { res.name.trim() }
            if (preferredName.isEmpty()) return@forEach
            val key = normalizeKey(preferredName).ifBlank { preferredName.lowercase() }
            if (seenKeys.add(key)) {
                val weight = res.weight ?: 1.0f
                result.add(
                    LoraSpec(
                        name = preferredName,
                        strengthModel = weight,
                        strengthClip = weight,
                    ),
                )
            }
        }

        existingLoras.forEach { lora ->
            val trimmed = lora.name.trim()
            if (trimmed.isEmpty()) return@forEach
            val key = normalizeKey(trimmed).ifBlank { trimmed.lowercase() }
            if (seenKeys.add(key)) {
                result.add(lora.copy(name = trimmed))
            }
        }

        return result
    }

    private fun buildImageTitle(item: DiscoveryImageItem, meta: ParsedMetadata): String {
        val cleaned = meta.positivePrompt
            .replace(Regex("""[\r\n]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isNotEmpty()) {
            return if (cleaned.length > 36) "${cleaned.take(36)}…" else cleaned
        }
        return if (item.username.isNotBlank()) {
            "${item.username} · #${item.id}"
        } else {
            "发现作品 #${item.id}"
        }
    }

    private fun detectImageExtension(url: String, bytes: ByteArray): String {
        if (PngMetadataParser.isPng(bytes)) return "png"
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        return when {
            path.endsWith(".webp") -> "webp"
            path.endsWith(".jpeg") || path.endsWith(".jpg") -> "jpg"
            path.endsWith(".png") -> "png"
            else -> "png"
        }
    }

    private fun sanitizeWorkflowFilename(raw: String): String {
        val base = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""[^\w\u4e00-\u9fa5.-]+"""), "_")
            .trim('_', '.')
            .ifBlank { "workflow_${System.currentTimeMillis()}" }
        return if (base.endsWith(".json", ignoreCase = true)) base else "$base.json"
    }

    companion object {
        const val PAGE_SIZE = 24

        val IMAGE_SORTS: List<DiscoverySort> = listOf(
            DiscoverySort.MOST_REACTIONS,
            DiscoverySort.MOST_COMMENTS,
            DiscoverySort.NEWEST,
        )

        val MODEL_SORTS: List<DiscoverySort> = listOf(
            DiscoverySort.MOST_DOWNLOADED,
            DiscoverySort.HIGHEST_RATED,
            DiscoverySort.NEWEST,
        )

        val PRESET_BASE_MODELS: List<String> = listOf(
            "SDXL 1.0",
            "Pony",
            "Illustrious",
            "Flux.1 D",
            "SD 1.5",
            "NoobAI",
            "Wan Video",
            "Qwen",
        )

        val PRESET_MODEL_TYPES: List<String> = listOf(
            "Checkpoint",
            "LORA",
            "LoCon",
            "DoRA",
            "TextualInversion",
            "VAE",
            "Controlnet",
            "Upscaler",
            "Poses",
            "Wildcards",
        )

        fun availableSortsFor(tab: DiscoveryTab): List<DiscoverySort> =
            if (tab == DiscoveryTab.IMAGES) IMAGE_SORTS else MODEL_SORTS

        fun factory(
            discoverySiteRepository: DiscoverySiteRepository,
            discoveryRepository: DiscoveryRepository,
            promptRepository: PromptRepository,
            localImageStore: LocalImageStore,
            serverRepository: ServerRepository,
            comfyUiRepository: ComfyUiRepository,
            workflowTemplateRepository: WorkflowTemplateRepository,
            discoveryFilterStore: DiscoveryFilterStore? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DiscoverViewModel(
                    discoverySiteRepository = discoverySiteRepository,
                    discoveryRepository = discoveryRepository,
                    promptRepository = promptRepository,
                    localImageStore = localImageStore,
                    serverRepository = serverRepository,
                    comfyUiRepository = comfyUiRepository,
                    workflowTemplateRepository = workflowTemplateRepository,
                    discoveryFilterStore = discoveryFilterStore,
                ) as T
            }
        }
    }
}
