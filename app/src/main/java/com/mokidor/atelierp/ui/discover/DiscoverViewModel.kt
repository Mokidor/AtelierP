package com.mokidor.atelierp.ui.discover

import androidx.lifecycle.ViewModel
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowBuilder
import com.mokidor.atelierp.domain.comfyui.DiscoveryContentFilterMatcher
import com.mokidor.atelierp.domain.comfyui.DiscoveryUrlBuilder
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoveryCatalogDefaults
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelFile
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.DuplicateMatch
import com.mokidor.atelierp.domain.model.DuplicateResolutionAction
import com.mokidor.atelierp.domain.model.ImageGenreCategories
import com.mokidor.atelierp.domain.model.ImageSearchSyntax
import com.mokidor.atelierp.domain.model.ImageSearchSyntaxParser
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptDedupIndex
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.RemoteWorkflowConflict
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.model.WorkflowTypeFilter
import com.mokidor.atelierp.domain.parser.ComfyMetaExtractor
import com.mokidor.atelierp.domain.parser.ComfyPromptGraphParser
import com.mokidor.atelierp.domain.parser.DeduplicationEngine
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.PngMetadataParser
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySyncGateway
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
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PendingCollectDuplicate(
    val match: DuplicateMatch,
    val candidate: PromptEntry,
    val downloadedImageBytes: ByteArray? = null,
    val imageExtension: String? = null,
    val imageSourceRef: String? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val isVideo: Boolean = false,
    val activeSite: DiscoverySiteConfig? = null,
    val thenGenerate: Boolean = false,
    val onCollected: (promptId: String, thenGenerate: Boolean) -> Unit = { _, _ -> },
    val requestId: String = UUID.randomUUID().toString(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PendingCollectDuplicate) return false
        return requestId == other.requestId &&
            match == other.match &&
            candidate == other.candidate &&
            downloadedImageBytes.contentEquals(other.downloadedImageBytes) &&
            imageExtension == other.imageExtension &&
            imageSourceRef == other.imageSourceRef &&
            imageWidth == other.imageWidth &&
            imageHeight == other.imageHeight &&
            isVideo == other.isVideo &&
            activeSite == other.activeSite &&
            thenGenerate == other.thenGenerate
    }

    override fun hashCode(): Int {
        var result = requestId.hashCode()
        result = 31 * result + match.hashCode()
        result = 31 * result + candidate.hashCode()
        result = 31 * result + (downloadedImageBytes?.contentHashCode() ?: 0)
        result = 31 * result + (imageExtension?.hashCode() ?: 0)
        result = 31 * result + (imageSourceRef?.hashCode() ?: 0)
        result = 31 * result + imageWidth
        result = 31 * result + imageHeight
        result = 31 * result + isVideo.hashCode()
        result = 31 * result + (activeSite?.hashCode() ?: 0)
        result = 31 * result + thenGenerate.hashCode()
        return result
    }
}

data class PendingRemoteWorkflowConflict(
    val conflict: RemoteWorkflowConflict,
    val server: ComfyServerConfig,
    val workflowJson: String,
    val modelName: String,
)

data class DiscoverUiState(
    val sites: List<DiscoverySiteConfig> = emptyList(),
    val hiddenNsfwSiteCount: Int = 0,
    val activeSite: DiscoverySiteConfig? = null,
    val activeComfyServer: ComfyServerConfig? = null,
    val catalog: DiscoverySiteCatalog = DiscoveryCatalogDefaults.fallbackCatalog(""),
    val isLoadingCatalog: Boolean = false,
    val tab: DiscoveryTab = DiscoveryTab.IMAGES,
    val period: DiscoveryPeriod = DiscoveryPeriod.WEEK,
    val sort: DiscoverySort = DiscoverySort.MOST_REACTIONS,
    val baseModel: String = "",
    val modelType: String = "",
    val selectedTag: String = "",
    val selectedGenreId: String = ImageGenreCategories.ALL_ID,
    val workflowTypeFilter: WorkflowTypeFilter = WorkflowTypeFilter.ALL,
    val query: String = "",
    val contentFilters: DiscoveryContentFilters = DiscoveryContentFilters(),
    val hideNsfw: Boolean = true,
    val blurNsfw: Boolean = true,
    val images: List<DiscoveryImageItem> = emptyList(),
    val models: List<DiscoveryModelItem> = emptyList(),
    val collectedPromptIndex: List<PromptDedupIndex> = emptyList(),
    val remoteWorkflows: List<ComfyRemoteWorkflowInfo> = emptyList(),
    val isLoadingRemoteWorkflows: Boolean = false,
    val pendingDuplicateConflict: PendingCollectDuplicate? = null,
    val pendingRemoteWorkflowConflict: PendingRemoteWorkflowConflict? = null,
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
    val onlyUncollected: Boolean
        get() = contentFilters.onlyUncollected

    val imageSearchSyntax: ImageSearchSyntax
        get() = if (tab == DiscoveryTab.IMAGES) {
            ImageSearchSyntaxParser.parse(query)
        } else {
            ImageSearchSyntax.Empty
        }

    val isPeriodIgnoredBySearch: Boolean
        get() = when (tab) {
            DiscoveryTab.IMAGES -> imageSearchSyntax is ImageSearchSyntax.Username ||
                imageSearchSyntax is ImageSearchSyntax.ModelId
            DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> {
                val trimmed = query.trim()
                trimmed.isNotEmpty() && !trimmed.startsWith("@")
            }
        }

    val hasMore: Boolean
        get() = !nextCursor.isNullOrBlank() || !nextPageUrl.isNullOrBlank()

    val isScanningSearchOrGenre: Boolean
        get() = tab == DiscoveryTab.IMAGES && (
            imageSearchSyntax is ImageSearchSyntax.Keyword ||
                (selectedGenreId.isNotBlank() && selectedGenreId != ImageGenreCategories.ALL_ID)
            )

    val isFilterActive: Boolean
        get() = contentFilters.hasAnyFilter || isScanningSearchOrGenre

    val allSitesHiddenBySafeMode: Boolean
        get() = hideNsfw && sites.isEmpty() && hiddenNsfwSiteCount > 0

    val visibleImages: List<DiscoveryImageItem>
        get() {
            val syntax = imageSearchSyntax
            val keyword = (syntax as? ImageSearchSyntax.Keyword)?.keyword.orEmpty()
            val genreId = selectedGenreId.takeIf { it != ImageGenreCategories.ALL_ID }.orEmpty()
            return images.filter { item ->
                if (hideNsfw && item.isNsfw) return@filter false
                val matchesSearchAndGenre = if (keyword.isNotEmpty() || genreId.isNotEmpty()) {
                    DiscoveryContentFilterMatcher.matchesImageSearchAndGenre(item, keyword, genreId)
                } else {
                    true
                }
                val matchesUncollected = !onlyUncollected || collectedPromptIdForImage(item) == null
                matchesSearchAndGenre && matchesUncollected
            }
        }

    val displayedImages: List<DiscoveryImageItem>
        get() = visibleImages

    val visibleModels: List<DiscoveryModelItem>
        get() {
            if (!onlyUncollected && !hideNsfw) return models
            return models.filter { model ->
                if (hideNsfw && (model.nsfw || model.selectedPreview?.isNsfw == true)) return@filter false
                if (!onlyUncollected) return@filter true
                val isWorkflowItem = tab == DiscoveryTab.WORKFLOWS ||
                    model.type.equals("Workflows", ignoreCase = true) ||
                    model.type.equals("ComfyWorkflows", ignoreCase = true)
                val isCollected = collectedPromptIdForModel(model) != null
                val isImported = isWorkflowItem && importedRemoteWorkflowFor(model.id) != null
                !isCollected && !isImported
            }
        }

    val matchedCount: Int
        get() = if (tab == DiscoveryTab.IMAGES) visibleImages.size else visibleModels.size

    fun collectedPromptIdForImage(item: DiscoveryImageItem): String? {
        if (collectedPromptIndex.isEmpty()) return null

        // 1. Canonical source key (cross-mirror / NSFW domain invariant)
        val canonicalKeys = buildList {
            DeduplicationEngine.extractCanonicalSourceKey(item.sourcePageUrl)?.let(::add)
            val cleanId = item.id.trim()
            if (cleanId.isNotEmpty()) add("images:$cleanId")
        }
        for (key in canonicalKeys) {
            collectedPromptIndex.firstOrNull { entry ->
                !entry.canonicalSourceKey.isNullOrBlank() &&
                    entry.canonicalSourceKey.equals(key, ignoreCase = true)
            }?.let { return it.id }
        }

        // 2. Normalized source URL
        val candidateNormUrls = buildSet {
            DeduplicationEngine.normalizeSourceUrl(item.sourcePageUrl)
                .takeIf { it.isNotBlank() }
                ?.let(::add)
            val siteBase = activeSite?.baseUrl
            if (!siteBase.isNullOrBlank() && item.id.isNotBlank()) {
                runCatching { DiscoveryUrlBuilder.buildImagePageUrl(siteBase, item.id) }
                    .getOrNull()
                    ?.let { DeduplicationEngine.normalizeSourceUrl(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
            if (item.sourcePageUrl.isBlank() && item.url.isNotBlank()) {
                DeduplicationEngine.normalizeSourceUrl(item.url)
                    .takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }
        if (candidateNormUrls.isNotEmpty()) {
            collectedPromptIndex.firstOrNull { entry ->
                entry.normalizedSourceUrl.isNotBlank() && entry.normalizedSourceUrl in candidateNormUrls
            }?.let { return it.id }
        }

        // 3. Workflow fingerprint
        val hasApiOrUi = !item.meta?.workflowApiJson.isNullOrBlank() ||
            !item.meta?.workflowUiJson.isNullOrBlank()
        if (hasApiOrUi && collectedPromptIndex.any { !it.workflowFingerprint.isNullOrBlank() }) {
            val fp = DeduplicationEngine.computeWorkflowFingerprint(
                workflowApiJson = item.meta?.workflowApiJson,
                workflowUiJson = item.meta?.workflowUiJson,
            )
            if (!fp.isNullOrBlank()) {
                collectedPromptIndex.firstOrNull { entry ->
                    !entry.workflowFingerprint.isNullOrBlank() &&
                        entry.workflowFingerprint.equals(fp, ignoreCase = true)
                }?.let { return it.id }
            }
        }

        return null
    }

    fun collectedPromptIdForModel(model: DiscoveryModelItem): String? {
        if (collectedPromptIndex.isEmpty()) return null

        // 1. Canonical source key
        val canonicalKeys = buildList {
            DeduplicationEngine.extractCanonicalSourceKey(model.sourcePageUrl)?.let(::add)
            val cleanId = model.id.trim()
            if (cleanId.isNotEmpty()) add("models:$cleanId")
        }
        for (key in canonicalKeys) {
            collectedPromptIndex.firstOrNull { entry ->
                !entry.canonicalSourceKey.isNullOrBlank() &&
                    entry.canonicalSourceKey.equals(key, ignoreCase = true)
            }?.let { return it.id }
        }

        // 2. Normalized source URL
        val candidateNormUrls = buildSet {
            DeduplicationEngine.normalizeSourceUrl(model.sourcePageUrl)
                .takeIf { it.isNotBlank() }
                ?.let(::add)
            val siteBase = activeSite?.baseUrl
            if (!siteBase.isNullOrBlank() && model.id.isNotBlank()) {
                runCatching { DiscoveryUrlBuilder.buildModelPageUrl(siteBase, model.id) }
                    .getOrNull()
                    ?.let { DeduplicationEngine.normalizeSourceUrl(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::add)
            }
        }
        if (candidateNormUrls.isNotEmpty()) {
            collectedPromptIndex.firstOrNull { entry ->
                entry.normalizedSourceUrl.isNotBlank() && entry.normalizedSourceUrl in candidateNormUrls
            }?.let { return it.id }
        }

        // 3. Workflow fingerprint from selected preview (when available)
        val previewMeta = model.selectedPreview?.meta
        val hasApiOrUi = !previewMeta?.workflowApiJson.isNullOrBlank() ||
            !previewMeta?.workflowUiJson.isNullOrBlank()
        if (hasApiOrUi && collectedPromptIndex.any { !it.workflowFingerprint.isNullOrBlank() }) {
            val fp = DeduplicationEngine.computeWorkflowFingerprint(
                workflowApiJson = previewMeta?.workflowApiJson,
                workflowUiJson = previewMeta?.workflowUiJson,
            )
            if (!fp.isNullOrBlank()) {
                collectedPromptIndex.firstOrNull { entry ->
                    !entry.workflowFingerprint.isNullOrBlank() &&
                        entry.workflowFingerprint.equals(fp, ignoreCase = true)
                }?.let { return it.id }
            }
        }

        return null
    }

    fun importedRemoteWorkflowsFor(
        remoteItemId: String,
        targetFileName: String = "",
    ): List<ComfyRemoteWorkflowInfo> {
        if (remoteWorkflows.isEmpty()) return emptyList()
        return DeduplicationEngine.findRemoteWorkflowConflicts(
            remoteFiles = remoteWorkflows,
            remoteItemId = remoteItemId,
            targetFileName = targetFileName,
        )
    }

    fun importedRemoteWorkflowFor(
        remoteItemId: String,
        targetFileName: String = "",
    ): ComfyRemoteWorkflowInfo? = importedRemoteWorkflowsFor(remoteItemId, targetFileName).firstOrNull()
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
    private val dependencySyncGateway: DependencySyncGateway? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private val localHideNsfw = MutableStateFlow(true)
    private var hasResolvedHideNsfw: Boolean = (discoveryFilterStore == null)
    private val seenIds = HashSet<Long>()
    private var fetchJob: Job? = null
    private var searchDebounceJob: Job? = null
    private var remoteWorkflowsJob: Job? = null
    private var catalogJob: Job? = null
    private var lastConsumedSyncNoticeTimestamp: Long = 0L

    init {
        observeContentFilters()
        observeSitesAndSafeMode()
        observeActiveComfyServer()
        observeCollectedPromptIndex()
        observeSyncNotices()
        observeStorageWarnings()
    }

    private fun observeStorageWarnings() {
        viewModelScope.launch {
            promptRepository.storageWarnings.collect { warning ->
                val msg = warning.trim()
                if (msg.isNotEmpty()) {
                    _uiState.update { state ->
                        val existing = state.actionMessage?.trim().orEmpty()
                        val combined = when {
                            existing.isEmpty() -> msg
                            existing.contains(msg) -> existing
                            else -> "$existing（$msg）"
                        }
                        state.copy(actionMessage = combined)
                    }
                }
            }
        }
    }

    private fun observeCollectedPromptIndex() {
        viewModelScope.launch {
            promptRepository.observePromptDedupIndex().collect { index ->
                _uiState.update { it.copy(collectedPromptIndex = index) }
            }
        }
    }

    private fun observeSyncNotices() {
        val gateway = dependencySyncGateway ?: return
        viewModelScope.launch {
            gateway.latestSyncNotice.collect { notice ->
                if (notice == null) return@collect
                if (notice.timestamp <= lastConsumedSyncNoticeTimestamp) return@collect
                lastConsumedSyncNoticeTimestamp = notice.timestamp
                val msg = notice.message.trim()
                if (msg.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            actionMessage = msg,
                            lastCollectedPromptId = notice.promptId.takeIf { id -> id.isNotBlank() }
                                ?: it.lastCollectedPromptId,
                        )
                    }
                }
                gateway.clearSyncNotice()
            }
        }
    }

    private fun observeContentFilters() {
        val store = discoveryFilterStore ?: return
        viewModelScope.launch {
            store.filters
                .catch { emit(DiscoveryContentFilters()) }
                .collect { persisted ->
                    val prev = _uiState.value.contentFilters
                    if (persisted == prev) return@collect
                    val upstreamFiltersChanged = persisted.mediaFilter != prev.mediaFilter ||
                        persisted.onlyWithWorkflow != prev.onlyWithWorkflow ||
                        persisted.onlyWithPrompt != prev.onlyWithPrompt ||
                        persisted.onlyWithLora != prev.onlyWithLora
                    _uiState.update { it.copy(contentFilters = persisted) }
                    if (upstreamFiltersChanged && hasResolvedHideNsfw && _uiState.value.activeSite != null) {
                        resetAndLoadFirstPage()
                    }
                }
        }
    }

    private fun observeSitesAndSafeMode() {
        val hideNsfwFlow = discoveryFilterStore?.hideNsfw?.catch { emit(true) } ?: localHideNsfw
        viewModelScope.launch {
            combine(
                discoverySiteRepository.observeSites(),
                discoverySiteRepository.observeActiveSite(),
                hideNsfwFlow,
            ) { allSites, rawActiveSite, hideNsfw ->
                Triple(allSites, rawActiveSite, hideNsfw)
            }.collect { (allSites, rawActiveSite, hideNsfw) ->
                val isFirstResolution = !hasResolvedHideNsfw
                hasResolvedHideNsfw = true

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

                val shouldReload = resolvedActive != null &&
                    (isFirstResolution || siteSwitched || configChanged || hideNsfwChanged)
                val shouldReloadCatalog = resolvedActive != null && (siteSwitched || configChanged)

                _uiState.update { current ->
                    current.copy(
                        sites = visibleSites,
                        hiddenNsfwSiteCount = hiddenCount,
                        activeSite = resolvedActive,
                        catalog = when {
                            resolvedActive == null -> DiscoveryCatalogDefaults.fallbackCatalog("")
                            siteSwitched -> DiscoveryCatalogDefaults.fallbackCatalog(resolvedActive.id)
                            else -> current.catalog
                        },
                        hideNsfw = hideNsfw,
                        blurNsfw = when {
                            resolvedActive == null -> true
                            siteSwitched -> resolvedActive.blurNsfw
                            blurChanged -> resolvedActive.blurNsfw
                            else -> current.blurNsfw
                        },
                        images = when {
                            resolvedActive == null -> emptyList()
                            hideNsfw -> current.images.filterNot { it.isNsfw }
                            else -> current.images
                        },
                        models = when {
                            resolvedActive == null -> emptyList()
                            hideNsfw -> current.models.filterNot { it.nsfw || it.selectedPreview?.isNsfw == true }
                            else -> current.models
                        },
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
                    catalogJob?.cancel()
                    seenIds.clear()
                } else {
                    if (shouldReloadCatalog) {
                        loadSiteCatalogInternal(
                            site = resolvedActive,
                            forceRefresh = false,
                            showFeedback = false,
                        )
                    }
                    if (shouldReload) {
                        resetAndLoadFirstPage()
                    }
                }
            }
        }
    }

    fun refreshSiteCatalog() {
        val site = _uiState.value.activeSite ?: return
        loadSiteCatalogInternal(
            site = site,
            forceRefresh = true,
            showFeedback = true,
        )
    }

    private fun loadSiteCatalogInternal(
        site: DiscoverySiteConfig,
        forceRefresh: Boolean,
        showFeedback: Boolean,
    ) {
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCatalog = true) }
            val loaded = runCatching {
                discoveryRepository.fetchSiteCatalog(site = site, forceRefresh = forceRefresh)
            }.getOrElse {
                DiscoveryCatalogDefaults.fallbackCatalog(site.id)
            }
            if (_uiState.value.activeSite?.id == site.id) {
                val feedback = if (showFeedback) {
                    if (loaded.isFallback) {
                        "站点目录暂不可用，已加载内置最新底模目录（${loaded.activeBaseModels.size} 项）"
                    } else {
                        "已刷新最新底模目录（${loaded.activeBaseModels.size} 个活跃底模，${loaded.popularTags.size} 个热门标签）"
                    }
                } else {
                    null
                }
                _uiState.update { state ->
                    state.copy(
                        catalog = loaded,
                        isLoadingCatalog = false,
                        actionMessage = feedback ?: state.actionMessage,
                    )
                }
            } else {
                _uiState.update { it.copy(isLoadingCatalog = false) }
            }
        }
    }

    private fun observeActiveComfyServer() {
        viewModelScope.launch {
            serverRepository.observeActiveServer().collect { server ->
                val prev = _uiState.value.activeComfyServer
                val serverChanged = prev?.id != server?.id || prev?.baseUrl != server?.baseUrl
                _uiState.update {
                    it.copy(
                        activeComfyServer = server,
                        remoteWorkflows = if (server == null || serverChanged) emptyList() else it.remoteWorkflows,
                    )
                }
                if (server != null) {
                    refreshRemoteWorkflowsInternal(server)
                } else {
                    remoteWorkflowsJob?.cancel()
                }
            }
        }
    }

    fun refreshRemoteWorkflows() {
        val server = _uiState.value.activeComfyServer ?: return
        refreshRemoteWorkflowsInternal(server)
    }

    private fun refreshRemoteWorkflowsInternal(server: ComfyServerConfig) {
        remoteWorkflowsJob?.cancel()
        remoteWorkflowsJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRemoteWorkflows = true) }
            comfyUiRepository.listRemoteWorkflows(server)
                .onSuccess { list ->
                    if (_uiState.value.activeComfyServer?.id == server.id) {
                        _uiState.update {
                            it.copy(
                                remoteWorkflows = list,
                                isLoadingRemoteWorkflows = false,
                            )
                        }
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(isLoadingRemoteWorkflows = false) }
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
        resetAndLoadFirstPage()
    }

    fun selectModelType(modelType: String) {
        val trimmed = modelType.trim()
        if (_uiState.value.modelType == trimmed) return
        _uiState.update { it.copy(modelType = trimmed) }
        if (_uiState.value.tab == DiscoveryTab.MODELS) {
            resetAndLoadFirstPage()
        }
    }

    fun selectTag(tag: String) {
        val trimmed = tag.trim()
        if (_uiState.value.selectedTag == trimmed) return
        _uiState.update { it.copy(selectedTag = trimmed) }
        if (_uiState.value.tab != DiscoveryTab.IMAGES) {
            resetAndLoadFirstPage()
        }
    }

    fun selectGenreCategory(genreId: String) {
        val normalized = genreId.trim().ifBlank { ImageGenreCategories.ALL_ID }
        if (_uiState.value.selectedGenreId == normalized) return
        _uiState.update { it.copy(selectedGenreId = normalized) }
        if (_uiState.value.tab == DiscoveryTab.IMAGES) {
            resetAndLoadFirstPage()
        }
    }

    fun selectWorkflowTypeFilter(filter: WorkflowTypeFilter) {
        if (_uiState.value.workflowTypeFilter == filter) return
        _uiState.update { it.copy(workflowTypeFilter = filter) }
        if (_uiState.value.tab == DiscoveryTab.WORKFLOWS) {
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

    fun toggleOnlyUncollected() {
        val current = _uiState.value.contentFilters
        val next = current.copy(onlyUncollected = !current.onlyUncollected)
        _uiState.update { it.copy(contentFilters = next) }
        viewModelScope.launch {
            runCatching { discoveryFilterStore?.updateFilters(next) }
        }
        val stateAfter = _uiState.value
        if (next.onlyUncollected && stateAfter.matchedCount == 0 && stateAfter.hasMore) {
            loadMore()
        }
    }

    fun clearContentFilters() {
        val state = _uiState.value
        val hadGenre = state.tab == DiscoveryTab.IMAGES && state.selectedGenreId != ImageGenreCategories.ALL_ID
        val hadUpstreamContent = state.contentFilters.isActive
        if (!state.contentFilters.hasAnyFilter && !hadGenre) return
        val cleared = DiscoveryContentFilters()
        _uiState.update {
            it.copy(
                contentFilters = cleared,
                selectedGenreId = if (it.tab == DiscoveryTab.IMAGES) ImageGenreCategories.ALL_ID else it.selectedGenreId,
            )
        }
        viewModelScope.launch {
            runCatching { discoveryFilterStore?.resetFilters() }
        }
        if (hadUpstreamContent || hadGenre) {
            resetAndLoadFirstPage()
        }
    }

    fun openModelExampleImages(modelId: String) {
        val cleanId = modelId.trim().removePrefix("#").trim()
        if (cleanId.isEmpty()) return
        searchDebounceJob?.cancel()
        fetchJob?.cancel()
        _uiState.update {
            it.copy(
                tab = DiscoveryTab.IMAGES,
                sort = normalizeSortForTab(DiscoveryTab.IMAGES, it.sort),
                query = "#$cleanId",
                baseModel = "",
                selectedGenreId = ImageGenreCategories.ALL_ID,
                errorMessage = null,
                selectedImage = null,
                selectedModel = null,
            )
        }
        resetAndLoadFirstPage()
    }

    fun filterByBaseModelInPlace(baseModel: String) {
        val trimmed = baseModel.trim()
        if (trimmed.isEmpty()) return
        searchDebounceJob?.cancel()
        _uiState.update {
            it.copy(
                baseModel = trimmed,
                errorMessage = null,
                selectedImage = null,
                selectedModel = null,
            )
        }
        resetAndLoadFirstPage()
    }

    fun filterByAuthorInPlace(username: String) {
        val handle = username.trim().removePrefix("@").trim()
        if (handle.isEmpty()) return
        searchDebounceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                query = "@$handle",
                selectedGenreId = if (state.tab == DiscoveryTab.IMAGES) {
                    ImageGenreCategories.ALL_ID
                } else {
                    state.selectedGenreId
                },
                selectedTag = if (state.tab != DiscoveryTab.IMAGES) "" else state.selectedTag,
                errorMessage = null,
                selectedImage = null,
                selectedModel = null,
            )
        }
        resetAndLoadFirstPage()
    }

    fun filterByTagInPlace(tag: String) {
        val cleanTag = tag.trim().removePrefix("#").trim()
        if (cleanTag.isEmpty()) return
        searchDebounceJob?.cancel()
        _uiState.update { state ->
            if (state.tab == DiscoveryTab.IMAGES) {
                state.copy(
                    query = cleanTag,
                    errorMessage = null,
                    selectedImage = null,
                    selectedModel = null,
                )
            } else {
                state.copy(
                    selectedTag = cleanTag,
                    errorMessage = null,
                    selectedImage = null,
                    selectedModel = null,
                )
            }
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
        searchDebounceJob = viewModelScope.launch {
            delay(450L)
            resetAndLoadFirstPage()
        }
    }

    fun submitSearch() {
        searchDebounceJob?.cancel()
        resetAndLoadFirstPage()
    }

    fun clearSearch() {
        searchDebounceJob?.cancel()
        val wasBlank = _uiState.value.query.isBlank()
        _uiState.update { it.copy(query = "") }
        if (!wasBlank) {
            resetAndLoadFirstPage()
        }
    }

    fun toggleBlurNsfw() {
        _uiState.update { it.copy(blurNsfw = !it.blurNsfw) }
    }

    fun openImageDetail(item: DiscoveryImageItem) {
        if (_uiState.value.hideNsfw && item.isNsfw) return
        _uiState.update { it.copy(selectedImage = item) }
    }

    fun dismissImageDetail() {
        _uiState.update { it.copy(selectedImage = null) }
    }

    fun openModelDetail(item: DiscoveryModelItem) {
        if (_uiState.value.hideNsfw && (item.nsfw || item.selectedPreview?.isNsfw == true)) return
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
        refreshRemoteWorkflows()
    }

    fun loadFirstPage() {
        resetAndLoadFirstPage()
    }

    private fun resetAndLoadFirstPage() {
        if (!hasResolvedHideNsfw) return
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
        if (!hasResolvedHideNsfw) return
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
                    actionProgressMessage = "正在补拉工作流并解析全量模型依赖...",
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
                        it.copy(actionProgressMessage = "正在补拉工作流并解析全量模型依赖...")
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

                val workflowApiJson = mergedMeta.workflowApiJson?.takeIf { it.isNotBlank() }
                val workflowUiJson = mergedMeta.workflowUiJson?.takeIf { it.isNotBlank() }
                val hasCapturedWorkflow = workflowApiJson != null || workflowUiJson != null

                // Extract all 8 ComfyUI dependency categories from both API and UI workflow graphs
                val workflowDependencies = if (hasCapturedWorkflow) {
                    WorkflowDependencyExtractor.extract(
                        workflowApiJson = workflowApiJson,
                        workflowUiJson = workflowUiJson,
                    )
                } else {
                    emptyList()
                }
                val dedupedResources = WorkflowDependencyExtractor.mergeWithExternalResources(
                    externalResources = MetaResourceExtractor.mergeResources(resourceCandidates),
                    workflowResources = workflowDependencies,
                )

                // Step 3: 4-tier download URL resolution (embedded -> open-weights catalog -> discovery site -> index)
                val enrichedResources = if (dedupedResources.isNotEmpty()) {
                    _uiState.update {
                        it.copy(actionProgressMessage = "正在解析全量模型依赖与下载链接...")
                    }
                    resolveResourcesWithFallback(dedupedResources, site)
                } else {
                    emptyList()
                }

                // Step 4: Build complete candidate PromptEntry
                val finalBaseModel = resolveBackfilledBaseModel(
                    currentBaseModel = mergedMeta.baseModel,
                    resources = enrichedResources,
                )
                val finalLoras = resolveBackfilledLoras(
                    existingLoras = mergedMeta.loras,
                    resources = enrichedResources,
                )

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

                val candidate = PromptEntry(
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
                    canonicalSourceKey = DeduplicationEngine.extractCanonicalSourceKey(sourceUrl),
                    workflowFingerprint = DeduplicationEngine.computeWorkflowFingerprint(
                        workflowApiJson = workflowApiJson,
                        workflowUiJson = workflowUiJson,
                    ),
                )

                val imageExtension = downloadedBytes?.let { detectImageExtension(item.url, it) }
                val imageSourceRef = "discover:${site.id}:image:${item.id}"

                // Step 5: 4-tier Duplicate Guard BEFORE inserting
                val duplicateMatch = runCatching { promptRepository.findDuplicate(candidate) }.getOrNull()
                if (duplicateMatch != null) {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            pendingDuplicateConflict = PendingCollectDuplicate(
                                match = duplicateMatch,
                                candidate = candidate,
                                downloadedImageBytes = downloadedBytes,
                                imageExtension = imageExtension,
                                imageSourceRef = imageSourceRef,
                                imageWidth = item.width,
                                imageHeight = item.height,
                                isVideo = isVideo,
                                activeSite = site,
                                thenGenerate = thenGenerate,
                                onCollected = onCollected,
                            ),
                        )
                    }
                    return@launch
                }

                // Step 6: Insert + trigger background auto-dependency sync
                val savedEntry = persistNewPromptWithImage(
                    entry = candidate,
                    downloadedBytes = downloadedBytes,
                    imageExtension = imageExtension,
                    imageSourceRef = imageSourceRef,
                    fallbackWidth = item.width,
                    fallbackHeight = item.height,
                )
                triggerAutoSyncQuietly(savedEntry.id, site)

                val capturedSummary = buildList {
                    if (!isVideo && downloadedBytes != null) add("原图")
                    if (enrichedResources.isNotEmpty()) add("${enrichedResources.size} 项依赖")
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
                    actionProgressMessage = "正在收录示例提示词与全量依赖...",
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

                val workflowApiJson = mergedMeta.workflowApiJson?.takeIf { it.isNotBlank() }
                val workflowUiJson = mergedMeta.workflowUiJson?.takeIf { it.isNotBlank() }
                val workflowDeps = if (workflowApiJson != null || workflowUiJson != null) {
                    WorkflowDependencyExtractor.extract(
                        workflowApiJson = workflowApiJson,
                        workflowUiJson = workflowUiJson,
                    )
                } else {
                    emptyList()
                }
                val mergedResources = WorkflowDependencyExtractor.mergeWithExternalResources(
                    externalResources = MetaResourceExtractor.mergeResources(
                        buildList {
                            add(modelSelfResource)
                            preview?.resources?.let(::addAll)
                            addAll(mergedMeta.resources)
                        },
                    ),
                    workflowResources = workflowDeps,
                )
                val allResources = if (mergedResources.isNotEmpty()) {
                    resolveResourcesWithFallback(mergedResources, site)
                } else {
                    emptyList()
                }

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

                val candidate = PromptEntry(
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
                    workflowApiJson = workflowApiJson,
                    workflowUiJson = workflowUiJson,
                    resources = allResources,
                    isNsfw = entryIsNsfw,
                    canonicalSourceKey = DeduplicationEngine.extractCanonicalSourceKey(sourceUrl),
                    workflowFingerprint = DeduplicationEngine.computeWorkflowFingerprint(
                        workflowApiJson = workflowApiJson,
                        workflowUiJson = workflowUiJson,
                    ),
                )

                val imageExtension = if (downloadedBytes != null && preview != null) {
                    detectImageExtension(preview.url, downloadedBytes)
                } else {
                    null
                }
                val imageSourceRef = preview?.let {
                    "discover:${site.id}:model:${model.id}:v:${version.id}:img:${it.id}"
                }

                // Duplicate Guard BEFORE inserting
                val duplicateMatch = runCatching { promptRepository.findDuplicate(candidate) }.getOrNull()
                if (duplicateMatch != null) {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            pendingDuplicateConflict = PendingCollectDuplicate(
                                match = duplicateMatch,
                                candidate = candidate,
                                downloadedImageBytes = downloadedBytes,
                                imageExtension = imageExtension,
                                imageSourceRef = imageSourceRef,
                                imageWidth = preview?.width ?: 0,
                                imageHeight = preview?.height ?: 0,
                                isVideo = isPreviewVideo,
                                activeSite = site,
                                thenGenerate = false,
                                onCollected = { id, _ -> onCollected(id) },
                            ),
                        )
                    }
                    return@launch
                }

                val savedEntry = persistNewPromptWithImage(
                    entry = candidate,
                    downloadedBytes = if (preview != null) downloadedBytes else null,
                    imageExtension = imageExtension,
                    imageSourceRef = imageSourceRef,
                    fallbackWidth = preview?.width ?: 0,
                    fallbackHeight = preview?.height ?: 0,
                )
                triggerAutoSyncQuietly(savedEntry.id, site)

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

    fun dismissDuplicateConflict() {
        _uiState.update { it.copy(pendingDuplicateConflict = null) }
    }

    fun resolveDuplicateCollect(
        action: DuplicateResolutionAction,
        onOpenExisting: (promptId: String) -> Unit = {},
    ) {
        val pending = _uiState.value.pendingDuplicateConflict ?: return
        _uiState.update { it.copy(pendingDuplicateConflict = null) }

        val existing = pending.match.existingPrompt
        when (action) {
            DuplicateResolutionAction.OPEN_EXISTING -> {
                _uiState.update {
                    it.copy(
                        selectedImage = null,
                        selectedModel = null,
                    )
                }
                if (pending.thenGenerate) {
                    pending.onCollected(existing.id, true)
                } else {
                    onOpenExisting(existing.id)
                    pending.onCollected(existing.id, false)
                }
            }
            DuplicateResolutionAction.OVERWRITE_AND_ENRICH -> {
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = true,
                            actionProgressMessage = "正在覆盖更新已有条目并补全工作流与依赖...",
                        )
                    }
                    try {
                        val updated = promptRepository.overwritePromptEnrichingWorkflow(
                            existingId = existing.id,
                            incoming = pending.candidate,
                        )
                        if (pending.downloadedImageBytes != null) {
                            val existingWithImages = runCatching {
                                promptRepository.getPromptWithImages(updated.id)
                            }.getOrNull()
                            val alreadyHasMatchingRef = !pending.imageSourceRef.isNullOrBlank() &&
                                existingWithImages?.images?.any { it.sourceRef == pending.imageSourceRef } == true
                            val hasAnyImage = !existingWithImages?.images.isNullOrEmpty()
                            if (!alreadyHasMatchingRef && (!hasAnyImage || pending.imageSourceRef != null)) {
                                attachImageToPrompt(
                                    promptId = updated.id,
                                    downloadedBytes = pending.downloadedImageBytes,
                                    imageExtension = pending.imageExtension ?: "png",
                                    sourceRef = pending.imageSourceRef,
                                    fallbackWidth = pending.imageWidth,
                                    fallbackHeight = pending.imageHeight,
                                    isNsfw = updated.isNsfw,
                                    forceCover = existingWithImages?.coverImage == null,
                                )
                            }
                        }
                        triggerAutoSyncQuietly(updated.id, pending.activeSite)

                        _uiState.update {
                            it.copy(
                                isPerformingAction = false,
                                actionProgressMessage = null,
                                actionMessage = if (pending.thenGenerate) {
                                    "已覆盖更新「${updated.title}」，正在前往生图工作台"
                                } else {
                                    "已覆盖更新「${updated.title}」并补全工作流与依赖"
                                },
                                lastCollectedPromptId = if (pending.thenGenerate) null else updated.id,
                                selectedImage = if (pending.thenGenerate) null else it.selectedImage,
                            )
                        }
                        pending.onCollected(updated.id, pending.thenGenerate)
                    } catch (e: Exception) {
                        _uiState.update {
                            it.copy(
                                isPerformingAction = false,
                                actionProgressMessage = null,
                                actionMessage = "覆盖更新失败：${UserErrorMapper.toUserMessage(e)}",
                            )
                        }
                    }
                }
            }
            DuplicateResolutionAction.DELETE_EXISTING -> {
                viewModelScope.launch {
                    _uiState.update { it.copy(isPerformingAction = true) }
                    runCatching { promptRepository.deletePrompt(existing.id) }
                        .onSuccess {
                            _uiState.update {
                                it.copy(
                                    isPerformingAction = false,
                                    actionMessage = "已删除已有条目「${existing.title}」，可重新收录",
                                    lastCollectedPromptId = if (it.lastCollectedPromptId == existing.id) {
                                        null
                                    } else {
                                        it.lastCollectedPromptId
                                    },
                                )
                            }
                        }
                        .onFailure { err ->
                            _uiState.update {
                                it.copy(
                                    isPerformingAction = false,
                                    actionMessage = "删除已有条目失败：${UserErrorMapper.toUserMessage(err)}",
                                )
                            }
                        }
                }
            }
            DuplicateResolutionAction.INSERT_AS_NEW -> {
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = true,
                            actionProgressMessage = "正在作为新条目收录...",
                        )
                    }
                    try {
                        val freshCandidate = pending.candidate.copy(
                            id = UUID.randomUUID().toString(),
                            updatedAt = System.currentTimeMillis(),
                        )
                        val saved = persistNewPromptWithImage(
                            entry = freshCandidate,
                            downloadedBytes = pending.downloadedImageBytes,
                            imageExtension = pending.imageExtension,
                            imageSourceRef = pending.imageSourceRef,
                            fallbackWidth = pending.imageWidth,
                            fallbackHeight = pending.imageHeight,
                        )
                        triggerAutoSyncQuietly(saved.id, pending.activeSite)

                        _uiState.update {
                            it.copy(
                                isPerformingAction = false,
                                actionProgressMessage = null,
                                actionMessage = if (pending.thenGenerate) {
                                    "已作为新条目收录，正在前往生图工作台"
                                } else {
                                    "已作为新条目收录到提示词库"
                                },
                                lastCollectedPromptId = if (pending.thenGenerate) null else saved.id,
                                selectedImage = if (pending.thenGenerate) null else it.selectedImage,
                            )
                        }
                        pending.onCollected(saved.id, pending.thenGenerate)
                    } catch (e: Exception) {
                        _uiState.update {
                            it.copy(
                                isPerformingAction = false,
                                actionProgressMessage = null,
                                actionMessage = "新增收录失败：${UserErrorMapper.toUserMessage(e)}",
                            )
                        }
                    }
                }
            }
        }
    }

    fun deleteCollectedPrompt(promptId: String) {
        if (promptId.isBlank() || _uiState.value.isPerformingAction) return
        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            runCatching { promptRepository.deletePrompt(promptId) }
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionMessage = "已删除已收录条目及关联本地图片",
                            lastCollectedPromptId = if (it.lastCollectedPromptId == promptId) null else it.lastCollectedPromptId,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionMessage = "删除已收录条目失败：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                }
        }
    }

    fun deleteImportedRemoteWorkflow(fileName: String) {
        val server = _uiState.value.activeComfyServer
        if (server == null) {
            _uiState.update { it.copy(actionMessage = "请先激活 ComfyUI 服务器") }
            return
        }
        val cleanName = fileName.trim()
        if (cleanName.isEmpty() || _uiState.value.isPerformingAction) return

        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            comfyUiRepository.deleteRemoteWorkflow(server, cleanName)
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            isPerformingAction = false,
                            remoteWorkflows = removeRemoteWorkflowLocally(state.remoteWorkflows, cleanName),
                            actionMessage = "已从「${server.alias}」删除云端工作流「$cleanName」",
                        )
                    }
                    refreshRemoteWorkflowsInternal(server)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionMessage = "删除 ComfyUI 云端工作流失败：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                }
        }
    }

    private suspend fun resolveResourcesWithFallback(
        resources: List<PromptResource>,
        site: DiscoverySiteConfig,
    ): List<PromptResource> {
        val gateway = dependencySyncGateway
        val resolved = if (gateway != null) {
            runCatching {
                gateway.resolveMissingUrls(
                    resources = resources,
                    discoverySite = site,
                )
            }.getOrDefault(resources)
        } else {
            runCatching {
                discoveryRepository.enrichResources(site, resources)
            }.getOrDefault(resources)
        }
        return MetaResourceExtractor.mergeResources(resolved)
    }

    private suspend fun persistNewPromptWithImage(
        entry: PromptEntry,
        downloadedBytes: ByteArray?,
        imageExtension: String?,
        imageSourceRef: String?,
        fallbackWidth: Int,
        fallbackHeight: Int,
    ): PromptEntry {
        val savedEntry = promptRepository.upsertPrompt(entry)
        if (downloadedBytes != null) {
            attachImageToPrompt(
                promptId = savedEntry.id,
                downloadedBytes = downloadedBytes,
                imageExtension = imageExtension ?: "png",
                sourceRef = imageSourceRef,
                fallbackWidth = fallbackWidth,
                fallbackHeight = fallbackHeight,
                isNsfw = savedEntry.isNsfw,
                forceCover = true,
            )
        }
        return savedEntry
    }

    private suspend fun attachImageToPrompt(
        promptId: String,
        downloadedBytes: ByteArray,
        imageExtension: String,
        sourceRef: String?,
        fallbackWidth: Int,
        fallbackHeight: Int,
        isNsfw: Boolean,
        forceCover: Boolean,
    ) {
        val now = System.currentTimeMillis()
        val stored = localImageStore.importImageBytes(downloadedBytes, extension = imageExtension)
        val promptImage = PromptImage(
            id = UUID.randomUUID().toString(),
            promptId = promptId,
            localPath = stored.localPath,
            sourceRef = sourceRef,
            width = stored.width.takeIf { it > 0 } ?: fallbackWidth,
            height = stored.height.takeIf { it > 0 } ?: fallbackHeight,
            fileSize = stored.fileSize,
            isCover = forceCover,
            createdAt = now,
            isNsfw = isNsfw,
        )
        val savedImage = promptRepository.addImageToPrompt(
            promptId = promptId,
            image = promptImage,
            setAsCoverIfFirst = true,
        )
        if (forceCover) {
            promptRepository.setCoverImage(promptId, savedImage.id)
        }
    }

    private fun triggerAutoSyncQuietly(
        promptId: String,
        discoverySite: DiscoverySiteConfig?,
    ) {
        runCatching {
            dependencySyncGateway?.enqueueAutoSyncAfterCollect(
                promptId = promptId,
                discoverySite = discoverySite,
            )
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
            ?: ModelDirMapper.resolveTargetDir(
                modelType = model.type,
                availableDirs = server.capabilities.colabDownloadDirs,
                fileName = file.name,
                modelName = model.name,
                baseModel = version.baseModel,
            )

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
            _uiState.update {
                it.copy(
                    isPerformingAction = true,
                    actionProgressMessage = "正在下载工作流并检查 ComfyUI 云端重复...",
                )
            }
            val jsonResult = discoveryRepository.downloadWorkflowJson(site, downloadUrl)
            if (jsonResult.isFailure) {
                val err = jsonResult.exceptionOrNull()
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = "下载工作流 JSON 失败：${
                            err?.let { t -> UserErrorMapper.toUserMessage(t) } ?: "未知错误"
                        }",
                    )
                }
                return@launch
            }

            val rawJson = jsonResult.getOrThrow()
            val slugSource = listOf(model.name, file.name.ifBlank { version.name })
                .filter { it.isNotBlank() }
                .joinToString("_")
            val targetFileName = DeduplicationEngine.buildRemoteWorkflowFileName(
                remoteItemId = model.id,
                slugOrTitle = slugSource,
            )

            // Refresh remote workflows and check for conflicts before upload
            val remoteFiles = comfyUiRepository.listRemoteWorkflows(server)
                .onSuccess { list -> _uiState.update { it.copy(remoteWorkflows = list) } }
                .getOrDefault(_uiState.value.remoteWorkflows)

            val conflicts = DeduplicationEngine.findRemoteWorkflowConflicts(
                remoteFiles = remoteFiles,
                remoteItemId = model.id,
                targetFileName = targetFileName,
            )
            if (conflicts.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        pendingRemoteWorkflowConflict = PendingRemoteWorkflowConflict(
                            conflict = RemoteWorkflowConflict(
                                existingFiles = conflicts,
                                targetFileName = targetFileName,
                                remoteItemId = model.id,
                            ),
                            server = server,
                            workflowJson = rawJson,
                            modelName = model.name,
                        ),
                    )
                }
                return@launch
            }

            // Default guarded upload (?overwrite=false)
            comfyUiRepository.uploadWorkflowToUserdataWithOverwrite(
                server = server,
                fileName = targetFileName,
                workflowJson = rawJson,
                overwrite = false,
            ).onSuccess { uploadedName ->
                val finalName = uploadedName.ifBlank { targetFileName }
                _uiState.update { state ->
                    state.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        remoteWorkflows = upsertRemoteWorkflowLocally(state.remoteWorkflows, finalName),
                        actionMessage = "已导入工作流「$finalName」到服务器「${server.alias}」",
                    )
                }
                refreshRemoteWorkflowsInternal(server)
            }.onFailure { err ->
                if (isHttpConflict409(err)) {
                    val fallbackConflictFiles = conflicts.ifEmpty {
                        listOf(
                            ComfyRemoteWorkflowInfo(
                                name = targetFileName,
                                path = "workflows/$targetFileName",
                            ),
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            pendingRemoteWorkflowConflict = PendingRemoteWorkflowConflict(
                                conflict = RemoteWorkflowConflict(
                                    existingFiles = fallbackConflictFiles,
                                    targetFileName = targetFileName,
                                    remoteItemId = model.id,
                                ),
                                server = server,
                                workflowJson = rawJson,
                                modelName = model.name,
                            ),
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            actionMessage = "上传工作流到服务器失败：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                }
            }
        }
    }

    fun dismissRemoteWorkflowConflict() {
        _uiState.update { it.copy(pendingRemoteWorkflowConflict = null) }
    }

    fun forceOverwriteRemoteWorkflow() {
        val pending = _uiState.value.pendingRemoteWorkflowConflict ?: return
        if (_uiState.value.isPerformingAction) return
        _uiState.update {
            it.copy(
                pendingRemoteWorkflowConflict = null,
                isPerformingAction = true,
                actionProgressMessage = "正在强制覆盖上传工作流...",
            )
        }
        viewModelScope.launch {
            comfyUiRepository.uploadWorkflowToUserdataWithOverwrite(
                server = pending.server,
                fileName = pending.conflict.targetFileName,
                workflowJson = pending.workflowJson,
                overwrite = true,
            ).onSuccess { uploadedName ->
                val finalName = uploadedName.ifBlank { pending.conflict.targetFileName }
                _uiState.update { state ->
                    state.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        remoteWorkflows = upsertRemoteWorkflowLocally(state.remoteWorkflows, finalName),
                        actionMessage = "已强制覆盖导入工作流「$finalName」到服务器「${pending.server.alias}」",
                    )
                }
                refreshRemoteWorkflowsInternal(pending.server)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = "强制覆盖工作流失败：${UserErrorMapper.toUserMessage(err)}",
                    )
                }
            }
        }
    }

    fun deleteConflictingRemoteWorkflow(fileName: String) {
        val pending = _uiState.value.pendingRemoteWorkflowConflict ?: return
        val cleanName = fileName.trim()
        if (cleanName.isEmpty() || _uiState.value.isPerformingAction) return

        viewModelScope.launch {
            _uiState.update { it.copy(isPerformingAction = true) }
            comfyUiRepository.deleteRemoteWorkflow(pending.server, cleanName)
                .onSuccess {
                    val remainingConflicts = pending.conflict.existingFiles.filterNot {
                        it.name.equals(cleanName, ignoreCase = true) ||
                            it.path.substringAfterLast('/').equals(cleanName, ignoreCase = true)
                    }
                    _uiState.update { state ->
                        state.copy(
                            isPerformingAction = false,
                            remoteWorkflows = removeRemoteWorkflowLocally(state.remoteWorkflows, cleanName),
                            pendingRemoteWorkflowConflict = if (remainingConflicts.isEmpty()) {
                                null
                            } else {
                                pending.copy(
                                    conflict = pending.conflict.copy(existingFiles = remainingConflicts),
                                )
                            },
                            actionMessage = "已从「${pending.server.alias}」删除云端工作流「$cleanName」",
                        )
                    }
                    refreshRemoteWorkflowsInternal(pending.server)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionMessage = "删除云端工作流失败：${UserErrorMapper.toUserMessage(err)}",
                        )
                    }
                }
        }
    }

    private fun isHttpConflict409(err: Throwable): Boolean {
        if (err is AppError.HttpError && err.statusCode == 409) return true
        val msg = err.message.orEmpty()
        return msg.contains("409") ||
            msg.contains("already exists", ignoreCase = true) ||
            msg.contains("conflict", ignoreCase = true)
    }

    private fun upsertRemoteWorkflowLocally(
        existing: List<ComfyRemoteWorkflowInfo>,
        fileName: String,
    ): List<ComfyRemoteWorkflowInfo> {
        val leaf = fileName.substringAfterLast('/').trim()
        if (leaf.isEmpty()) return existing
        val filtered = existing.filterNot {
            it.name.equals(leaf, ignoreCase = true) ||
                it.path.substringAfterLast('/').equals(leaf, ignoreCase = true)
        }
        return filtered + ComfyRemoteWorkflowInfo(
            name = leaf,
            path = "workflows/$leaf",
        )
    }

    private fun removeRemoteWorkflowLocally(
        existing: List<ComfyRemoteWorkflowInfo>,
        fileName: String,
    ): List<ComfyRemoteWorkflowInfo> {
        val leaf = fileName.substringAfterLast('/').trim()
        return existing.filterNot {
            it.name.equals(leaf, ignoreCase = true) ||
                it.path.substringAfterLast('/').equals(leaf, ignoreCase = true)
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

        val duplicateTemplate = runCatching {
            workflowTemplateRepository.findDuplicateByContent(json)
        }.getOrNull()
        if (duplicateTemplate != null) {
            _uiState.update {
                it.copy(
                    isPerformingAction = false,
                    actionMessage = "本地模板库已存在相同内容模板：「${duplicateTemplate.name}」，无需重复保存",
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
            contentFingerprint = DeduplicationEngine.computeContentFingerprint(json),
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

    fun collectWorkflowIntoLibrary(
        model: DiscoveryModelItem,
        version: DiscoveryModelVersion,
        file: DiscoveryModelFile,
        onCollected: (promptId: String) -> Unit = {},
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
            _uiState.update {
                it.copy(
                    isPerformingAction = true,
                    actionProgressMessage = "正在下载工作流 JSON 并解析节点与依赖...",
                )
            }
            try {
                val jsonResult = discoveryRepository.downloadWorkflowJson(site, downloadUrl)
                if (jsonResult.isFailure) {
                    val err = jsonResult.exceptionOrNull()
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            actionMessage = "下载工作流 JSON 失败：${
                                err?.let { t -> UserErrorMapper.toUserMessage(t) } ?: "未知错误"
                            }",
                        )
                    }
                    return@launch
                }

                val rawJson = jsonResult.getOrThrow()
                val extracted = ComfyMetaExtractor.extractFromRawComfy(rawJson)
                val graphMeta = runCatching { ComfyPromptGraphParser.parseJson(rawJson) }.getOrNull()

                val workflowApiJson = extracted.workflowApiJson?.takeIf { it.isNotBlank() }
                    ?: graphMeta?.workflowApiJson?.takeIf { it.isNotBlank() }
                val workflowUiJson = extracted.workflowUiJson?.takeIf { it.isNotBlank() }
                    ?: graphMeta?.workflowUiJson?.takeIf { it.isNotBlank() }

                if (workflowApiJson == null && workflowUiJson == null) {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            actionMessage = "该文件不是可解析的 ComfyUI 工作流 JSON（可能为压缩包或非工作流文件）",
                        )
                    }
                    return@launch
                }

                // Optional cover preview download & PNG fallback metadata
                val coverPreview = model.selectedPreview
                    ?.takeUnless(DiscoveryContentFilterMatcher::isVideo)
                    ?: version.previewImages.firstOrNull { !DiscoveryContentFilterMatcher.isVideo(it) }
                    ?: model.versions.firstOrNull()?.previewImages?.firstOrNull { !DiscoveryContentFilterMatcher.isVideo(it) }

                var coverBytes: ByteArray? = null
                var pngMeta: ParsedMetadata? = null
                if (coverPreview != null && coverPreview.url.isNotBlank()) {
                    _uiState.update {
                        it.copy(actionProgressMessage = "正在获取工作流封面并解析全量模型依赖...")
                    }
                    coverBytes = runCatching {
                        discoveryRepository.downloadMediaBytes(site, coverPreview.url).getOrNull()
                    }.getOrNull()
                    if (coverBytes != null && PngMetadataParser.isPng(coverBytes)) {
                        pngMeta = runCatching { PngMetadataParser.parse(coverBytes) }.getOrNull()
                    }
                }

                val previewFallback = mergeMetadata(primary = coverPreview?.meta, fallback = pngMeta)
                val mergedMeta = mergeMetadata(primary = graphMeta, fallback = previewFallback)

                val workflowDependencies = WorkflowDependencyExtractor.extract(
                    workflowApiJson = workflowApiJson,
                    workflowUiJson = workflowUiJson,
                )
                val externalResources = MetaResourceExtractor.mergeResources(
                    buildList {
                        addAll(mergedMeta.resources)
                        coverPreview?.resources?.let(::addAll)
                        mergedMeta.loras.forEach { lora ->
                            if (lora.name.isNotBlank()) {
                                add(
                                    PromptResource(
                                        name = lora.name,
                                        type = "LORA",
                                        weight = lora.strengthModel,
                                        suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                                    ),
                                )
                            }
                        }
                    },
                )
                val combinedResources = WorkflowDependencyExtractor.mergeWithExternalResources(
                    externalResources = externalResources,
                    workflowResources = workflowDependencies,
                )

                val enrichedResources = if (combinedResources.isNotEmpty()) {
                    _uiState.update {
                        it.copy(actionProgressMessage = "正在反查工作流缺失依赖下载地址...")
                    }
                    resolveResourcesWithFallback(combinedResources, site)
                } else {
                    emptyList()
                }

                val resolvedBaseModel = resolveBackfilledBaseModel(
                    currentBaseModel = mergedMeta.baseModel.ifBlank { version.baseModel },
                    resources = enrichedResources,
                )
                val resolvedLoras = resolveBackfilledLoras(
                    existingLoras = mergedMeta.loras,
                    resources = enrichedResources,
                )

                val now = System.currentTimeMillis()
                val promptId = UUID.randomUUID().toString()
                val sourceUrl = model.sourcePageUrl.ifBlank {
                    runCatching { DiscoveryUrlBuilder.buildModelPageUrl(site.baseUrl, model.id) }
                        .getOrDefault(downloadUrl)
                }

                val nodeCount = maxOf(extracted.workflowNodeCount, mergedMeta.workflowNodeCount)
                val notes = buildList {
                    add("来源：发现榜工作流 · ${model.name}")
                    if (version.name.isNotBlank()) add("版本：${version.name}")
                    if (file.name.isNotBlank()) add("文件：${file.name}")
                    if (model.creatorName.isNotBlank()) add("创作者：${model.creatorName}")
                    if (nodeCount > 0) add("已解析原 ComfyUI 工作流（$nodeCount 节点）")
                    if (enrichedResources.isNotEmpty()) add("自动提取 ${enrichedResources.size} 项模型依赖")
                }.joinToString("\n")

                val tags = buildList {
                    add("发现榜")
                    add("含工作流")
                    if (model.type.isNotBlank()) add(model.type)
                    if (resolvedBaseModel.isNotBlank()) add(resolvedBaseModel)
                    addAll(model.tags.take(4))
                }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

                val entryIsNsfw = model.nsfw ||
                    (coverPreview?.isNsfw == true) ||
                    site.isNsfwSite ||
                    NsfwContentDetector.isPromptLikelyNsfw(
                        positivePrompt = mergedMeta.positivePrompt,
                        tags = tags,
                        explicitFlag = model.nsfw || (coverPreview?.isNsfw == true),
                    )

                val candidate = PromptEntry(
                    id = promptId,
                    title = listOf(model.name, version.name)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .take(64)
                        .ifBlank { file.name.removeSuffix(".json").ifBlank { "工作流 #${model.id}" } },
                    positivePrompt = mergedMeta.positivePrompt,
                    negativePrompt = mergedMeta.negativePrompt,
                    tags = tags,
                    baseModel = resolvedBaseModel,
                    loras = resolvedLoras,
                    seed = mergedMeta.seed,
                    steps = mergedMeta.steps,
                    cfg = mergedMeta.cfg,
                    sampler = mergedMeta.sampler,
                    scheduler = mergedMeta.scheduler,
                    width = mergedMeta.width ?: coverPreview?.width?.takeIf { it > 0 },
                    height = mergedMeta.height ?: coverPreview?.height?.takeIf { it > 0 },
                    sourceUrl = sourceUrl,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    workflowApiJson = workflowApiJson,
                    workflowUiJson = workflowUiJson,
                    resources = enrichedResources,
                    isNsfw = entryIsNsfw,
                    canonicalSourceKey = DeduplicationEngine.extractCanonicalSourceKey(sourceUrl),
                    workflowFingerprint = DeduplicationEngine.computeWorkflowFingerprint(
                        workflowApiJson = workflowApiJson,
                        workflowUiJson = workflowUiJson,
                    ),
                )

                val imageExtension = if (coverBytes != null && coverPreview != null) {
                    detectImageExtension(coverPreview.url, coverBytes)
                } else {
                    null
                }
                val imageSourceRef = coverPreview?.let {
                    "discover:${site.id}:workflow:${model.id}:v:${version.id}:img:${it.id}"
                }

                // 4-priority Duplicate Guard BEFORE inserting
                val duplicateMatch = runCatching { promptRepository.findDuplicate(candidate) }.getOrNull()
                if (duplicateMatch != null) {
                    _uiState.update {
                        it.copy(
                            isPerformingAction = false,
                            actionProgressMessage = null,
                            pendingDuplicateConflict = PendingCollectDuplicate(
                                match = duplicateMatch,
                                candidate = candidate,
                                downloadedImageBytes = coverBytes,
                                imageExtension = imageExtension,
                                imageSourceRef = imageSourceRef,
                                imageWidth = coverPreview?.width ?: 0,
                                imageHeight = coverPreview?.height ?: 0,
                                isVideo = false,
                                activeSite = site,
                                thenGenerate = false,
                                onCollected = { id, _ -> onCollected(id) },
                            ),
                        )
                    }
                    return@launch
                }

                val savedEntry = persistNewPromptWithImage(
                    entry = candidate,
                    downloadedBytes = if (coverPreview != null) coverBytes else null,
                    imageExtension = imageExtension,
                    imageSourceRef = imageSourceRef,
                    fallbackWidth = coverPreview?.width ?: 0,
                    fallbackHeight = coverPreview?.height ?: 0,
                )
                triggerAutoSyncQuietly(savedEntry.id, site)

                val depSuffix = if (enrichedResources.isNotEmpty()) {
                    "（含 ${enrichedResources.size} 项依赖，已按设置触发自动补齐）"
                } else {
                    ""
                }
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = "已收入工作流「${savedEntry.title}」到提示词库$depSuffix",
                        lastCollectedPromptId = savedEntry.id,
                    )
                }
                onCollected(savedEntry.id)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isPerformingAction = false,
                        actionProgressMessage = null,
                        actionMessage = "收入工作流失败：${UserErrorMapper.toUserMessage(e)}",
                    )
                }
            }
        }
    }

    private fun buildQuery(
        state: DiscoverUiState,
        site: DiscoverySiteConfig,
        cursor: String?,
    ): DiscoveryQuery {
        val rawQuery = state.query.trim()
        val parsedImageSyntax = if (state.tab == DiscoveryTab.IMAGES) {
            ImageSearchSyntaxParser.parse(rawQuery)
        } else {
            ImageSearchSyntax.Empty
        }
        val resolvedUsername = when (state.tab) {
            DiscoveryTab.IMAGES -> (parsedImageSyntax as? ImageSearchSyntax.Username)?.username.orEmpty()
            DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> {
                if (rawQuery.startsWith("@")) rawQuery.removePrefix("@").trim() else ""
            }
        }
        val resolvedModelId = when (state.tab) {
            DiscoveryTab.IMAGES -> (parsedImageSyntax as? ImageSearchSyntax.ModelId)?.modelId.orEmpty()
            DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> ""
        }
        val effectiveQuery = when (state.tab) {
            DiscoveryTab.IMAGES -> rawQuery
            DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> {
                if (rawQuery.startsWith("@")) "" else rawQuery
            }
        }
        val effectiveGenreId = if (
            state.tab == DiscoveryTab.IMAGES &&
            state.selectedGenreId != ImageGenreCategories.ALL_ID
        ) {
            state.selectedGenreId
        } else {
            ""
        }

        return DiscoveryQuery(
            tab = state.tab,
            period = state.period,
            sort = normalizeSortForTab(state.tab, state.sort),
            baseModel = state.baseModel.trim(),
            modelType = if (state.tab == DiscoveryTab.MODELS) state.modelType.trim() else "",
            query = effectiveQuery,
            cursor = cursor,
            limit = PAGE_SIZE,
            nsfw = if (state.hideNsfw) false else site.nsfwEnabled,
            filters = state.contentFilters,
            seenIds = if (cursor == null) emptySet() else seenIds.toSet(),
            tag = if (state.tab != DiscoveryTab.IMAGES) state.selectedTag.trim() else "",
            username = resolvedUsername,
            modelId = resolvedModelId,
            workflowTypeFilter = if (state.tab == DiscoveryTab.WORKFLOWS) {
                state.workflowTypeFilter
            } else {
                WorkflowTypeFilter.ALL
            },
            genreCategoryId = effectiveGenreId,
            onlyUncollected = state.onlyUncollected,
        )
    }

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
            dependencySyncGateway: DependencySyncGateway? = null,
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
                    dependencySyncGateway = dependencySyncGateway,
                ) as T
            }
        }
    }
}
