package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.network.DiscoveryApiClient
import com.mokidor.atelierp.domain.comfyui.DiscoveryContentFilterMatcher
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.DiscoveryCatalogDefaults
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryPage
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ImageGenreCategories
import com.mokidor.atelierp.domain.model.ImageSearchSyntax
import com.mokidor.atelierp.domain.model.ImageSearchSyntaxParser
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ResolvedModelVersion
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.repository.DiscoveryCatalogCacheStore
import com.mokidor.atelierp.domain.repository.DiscoveryRepository
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * [DiscoveryRepository] implementation resolving optional per-site API keys from [SecretStore],
 * delegating HTTP calls to [DiscoveryApiClient], caching per-site dynamic catalogs via
 * [DiscoveryCatalogCacheStore], executing Smart Multi-Page Cursor Auto-Backfill for active content
 * filters / keyword & genre scans, and running bounded concurrent resource enrichment.
 */
class DiscoveryRepositoryImpl(
    private val apiClient: DiscoveryApiClient,
    private val secretStore: SecretStore,
    private val catalogCacheStore: DiscoveryCatalogCacheStore? = null,
) : DiscoveryRepository {

    override suspend fun fetchImages(
        site: DiscoverySiteConfig,
        query: DiscoveryQuery,
    ): Result<DiscoveryPage<DiscoveryImageItem>> {
        val apiKey = resolveApiKey(site)
        return fetchImagesWithBackfill(query = query) { pageQuery ->
            apiClient.fetchImages(
                site = site,
                apiKey = apiKey,
                query = pageQuery,
            )
        }
    }

    override suspend fun fetchModels(
        site: DiscoverySiteConfig,
        query: DiscoveryQuery,
    ): Result<DiscoveryPage<DiscoveryModelItem>> {
        val apiKey = resolveApiKey(site)
        return fetchModelsWithBackfill(query = query) { pageQuery ->
            apiClient.fetchModels(
                site = site,
                apiKey = apiKey,
                query = pageQuery,
            )
        }
    }

    override suspend fun downloadWorkflowJson(
        site: DiscoverySiteConfig,
        downloadUrl: String,
    ): Result<String> =
        apiClient.downloadWorkflowJson(
            site = site,
            apiKey = resolveApiKey(site),
            downloadUrl = downloadUrl,
        )

    override suspend fun downloadMediaBytes(
        site: DiscoverySiteConfig,
        url: String,
    ): Result<ByteArray> =
        apiClient.downloadMediaBytes(
            site = site,
            apiKey = resolveApiKey(site),
            url = url,
        )

    override suspend fun fetchImageByPostId(
        site: DiscoverySiteConfig,
        postId: String,
        targetImageId: String,
    ): Result<DiscoveryImageItem?> =
        apiClient.fetchImageByPostId(
            site = site,
            apiKey = resolveApiKey(site),
            postId = postId,
            targetImageId = targetImageId,
        )

    override suspend fun resolveModelVersionById(
        site: DiscoverySiteConfig,
        modelVersionId: String,
    ): Result<ResolvedModelVersion?> =
        apiClient.resolveModelVersionById(
            site = site,
            apiKey = resolveApiKey(site),
            modelVersionId = modelVersionId,
        )

    override suspend fun resolveModelVersionByHash(
        site: DiscoverySiteConfig,
        hash: String,
    ): Result<ResolvedModelVersion?> =
        apiClient.resolveModelVersionByHash(
            site = site,
            apiKey = resolveApiKey(site),
            hash = hash,
        )

    override suspend fun searchModelsByFilename(
        site: DiscoverySiteConfig,
        fileName: String,
    ): Result<List<ResolvedModelVersion>> =
        apiClient.searchModelsByFilename(
            site = site,
            apiKey = resolveApiKey(site),
            fileName = fileName,
        )

    override suspend fun fetchSiteCatalog(
        site: DiscoverySiteConfig,
        forceRefresh: Boolean,
    ): DiscoverySiteCatalog {
        val cached = try {
            catalogCacheStore?.getCachedCatalog(site.id)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }

        if (cached != null && !forceRefresh && !cached.isExpired()) {
            return cached
        }

        val apiKey = resolveApiKey(site)
        val (enumsResult, tagsResult) = coroutineScope {
            val enumsDeferred = async {
                try {
                    apiClient.fetchEnums(site = site, apiKey = apiKey)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }
            val tagsDeferred = async {
                try {
                    apiClient.fetchPopularTags(
                        site = site,
                        apiKey = apiKey,
                        limit = DEFAULT_POPULAR_TAGS_LIMIT,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }
            enumsDeferred.await() to tagsDeferred.await()
        }

        val fetchedEnums = enumsResult.getOrNull()
        val hasValidEnums = fetchedEnums != null &&
            (fetchedEnums.activeBaseModels.isNotEmpty() || fetchedEnums.allBaseModels.isNotEmpty())

        if (hasValidEnums) {
            val enums = fetchedEnums!!
            val activeBaseModels = enums.activeBaseModels.ifEmpty { enums.allBaseModels }
            val allBaseModels = enums.allBaseModels.ifEmpty { enums.activeBaseModels }
            val modelTypes = enums.modelTypes.ifEmpty {
                cached?.modelTypes?.takeIf { it.isNotEmpty() }
                    ?: DiscoveryCatalogDefaults.defaultModelTypes
            }
            val popularTags = tagsResult.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: cached?.popularTags?.takeIf { it.isNotEmpty() }
                ?: DiscoveryCatalogDefaults.defaultPopularTags

            val freshCatalog = DiscoverySiteCatalog(
                siteId = site.id,
                activeBaseModels = activeBaseModels,
                allBaseModels = allBaseModels,
                modelTypes = modelTypes,
                popularTags = popularTags,
                fetchedAtMs = System.currentTimeMillis(),
                isFallback = false,
            )
            try {
                catalogCacheStore?.saveCatalog(freshCatalog)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Non-fatal cache write error
            }
            return freshCatalog
        }

        if (cached != null && (cached.activeBaseModels.isNotEmpty() || cached.allBaseModels.isNotEmpty())) {
            return cached
        }

        return DiscoveryCatalogDefaults.fallbackCatalog(site.id)
    }

    override suspend fun enrichResources(
        site: DiscoverySiteConfig,
        resources: List<PromptResource>,
    ): List<PromptResource> {
        if (resources.isEmpty()) return emptyList()
        val apiKey = resolveApiKey(site)
        val semaphore = Semaphore(permits = MAX_CONCURRENT_LOOKUPS)

        val enriched = coroutineScope {
            resources.map { resource ->
                async {
                    if (!needsEnrichment(resource)) {
                        return@async resource
                    }
                    semaphore.withPermit {
                        resolveSingleResource(site, apiKey, resource)
                    }
                }
            }.awaitAll()
        }

        return MetaResourceExtractor.mergeResources(enriched)
    }

    private suspend fun resolveSingleResource(
        site: DiscoverySiteConfig,
        apiKey: String?,
        resource: PromptResource,
    ): PromptResource {
        val versionId = resource.modelVersionId?.trim().orEmpty()
        val hash = resource.hash?.trim().orEmpty()

        var resolved: ResolvedModelVersion? = null

        if (versionId.isNotEmpty()) {
            resolved = try {
                apiClient.resolveModelVersionById(site, apiKey, versionId).getOrNull()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

        if (resolved == null && hash.isNotEmpty()) {
            resolved = try {
                apiClient.resolveModelVersionByHash(site, apiKey, hash).getOrNull()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }

        if (resolved == null) return resource

        val resolvedType = MetaResourceExtractor.normalizeResourceType(resolved.modelType)
            .ifBlank { resource.type }
        val resolvedName = resolved.modelName.trim()
            .takeIf { it.isNotEmpty() }
            ?: resource.name.takeUnless(::isPlaceholderName)
            ?: resolved.fileName.substringBeforeLast('.').ifBlank { resource.name }
        val resolvedFileName = resolved.fileName.trim().ifBlank { resource.fileName }
        val resolvedDownloadUrl = resolved.downloadUrl.trim().takeIf { it.isNotEmpty() }
            ?: resource.downloadUrl
        val resolvedHash = resource.hash?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolved.sha256OrAutoV2Hash.trim().takeIf { it.isNotEmpty() }
        val resolvedVersionId = resolved.modelVersionId.trim().takeIf { it.isNotEmpty() }
            ?: resource.modelVersionId?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedSubdir = resolved.suggestedSubdir.trim().takeIf { it.isNotEmpty() }
            ?: resource.suggestedSubdir?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolvedType.takeIf { it.isNotBlank() }?.let(ModelDirMapper::defaultDirForModelType)

        return resource.copy(
            name = resolvedName,
            fileName = resolvedFileName,
            type = resolvedType,
            modelVersionId = resolvedVersionId,
            hash = resolvedHash,
            downloadUrl = resolvedDownloadUrl,
            suggestedSubdir = resolvedSubdir,
        )
    }

    private fun needsEnrichment(resource: PromptResource): Boolean {
        val hasLookupKey = !resource.modelVersionId.isNullOrBlank() || !resource.hash.isNullOrBlank()
        if (!hasLookupKey) return false
        return resource.fileName.isBlank() ||
            resource.downloadUrl.isNullOrBlank() ||
            isPlaceholderName(resource.name)
    }

    private fun isPlaceholderName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isEmpty() || PLACEHOLDER_NAME_REGEX.matches(trimmed)
    }

    private suspend fun resolveApiKey(site: DiscoverySiteConfig): String? {
        if (site.secretKeyId.isBlank()) return null
        return secretStore.getSiteApiKey(site.secretKeyId)
    }

    companion object {
        const val MAX_IMAGE_SCAN_PAGES = 4
        const val MAX_IMAGE_SEARCH_SCAN_PAGES = 5
        const val MAX_MODEL_SCAN_PAGES = 3
        const val IMAGE_SEARCH_UPSTREAM_LIMIT = 100
        const val IMAGE_SPARSE_UPSTREAM_LIMIT = 100
        const val IMAGE_STANDARD_UPSTREAM_LIMIT = 60
        const val MODEL_UPSTREAM_LIMIT = 50
        const val MAX_MODEL_PREVIEWS = DiscoveryContentFilterMatcher.DEFAULT_MAX_MODEL_PREVIEWS
        const val DEFAULT_POPULAR_TAGS_LIMIT = 40

        private const val MAX_CONCURRENT_LOOKUPS = 4
        private val PLACEHOLDER_NAME_REGEX = Regex("""^[A-Za-z]+\s+#[A-Za-z0-9]+$""")

        /**
         * Smart Multi-Page Cursor Auto-Backfill for Images tab.
         *
         * - Keyword search ([ImageSearchSyntax.Keyword]) or active genre category
         *   (`genreCategoryId` non-blank and != `all`): scales upstream limit to
         *   [IMAGE_SEARCH_UPSTREAM_LIMIT] (100) and scans up to [MAX_IMAGE_SEARCH_SCAN_PAGES] (5)
         *   pages, filtering every item through BOTH
         *   [DiscoveryContentFilterMatcher.matchesImageSearchAndGenre] AND
         *   [DiscoveryContentFilterMatcher.matchesImage].
         * - Native `@author` ([ImageSearchSyntax.Username]) or `#modelId`/`model:id`
         *   ([ImageSearchSyntax.ModelId]): passed directly to upstream (omitting `period`) and
         *   keeps regular filter/single-page behavior unless a genre filter is also active.
         * - Unfiltered (`!query.filters.isActive`): single request at `query.limit` (default 24).
         * - Filtered (`query.filters.isActive`): scales upstream limit to 100 (sparse) or 60 (standard),
         *   scans up to [MAX_IMAGE_SCAN_PAGES] (4) pages, deduplicates via `HashSet<Long>(query.seenIds)`
         *   + string fallback, NEVER truncates the final page's matches so `nextCursor` aligns cleanly,
         *   terminates on empty page or repeated/visited cursor, and degrades gracefully on page 2..N errors.
         */
        internal suspend fun fetchImagesWithBackfill(
            query: DiscoveryQuery,
            fetchPage: suspend (DiscoveryQuery) -> Result<DiscoveryPage<DiscoveryImageItem>>,
        ): Result<DiscoveryPage<DiscoveryImageItem>> {
            val filters = query.filters
            val parsedSyntax = ImageSearchSyntaxParser.parse(query.query)
            val keyword = (parsedSyntax as? ImageSearchSyntax.Keyword)?.keyword.orEmpty()
            val cleanGenreId = query.genreCategoryId.trim()
            val hasActiveGenre = cleanGenreId.isNotEmpty() &&
                !cleanGenreId.equals(ImageGenreCategories.ALL_ID, ignoreCase = true)
            val isKeywordOrGenreScan = parsedSyntax is ImageSearchSyntax.Keyword || hasActiveGenre

            if (isKeywordOrGenreScan) {
                return executeMultiPageBackfill(
                    query = query,
                    upstreamLimit = IMAGE_SEARCH_UPSTREAM_LIMIT,
                    maxScanPages = MAX_IMAGE_SEARCH_SCAN_PAGES,
                    idOf = { it.id },
                    transformMatch = { item ->
                        val matchesSearchAndGenre = DiscoveryContentFilterMatcher.matchesImageSearchAndGenre(
                            image = item,
                            keyword = keyword,
                            genreCategoryId = cleanGenreId,
                        )
                        if (matchesSearchAndGenre && DiscoveryContentFilterMatcher.matchesImage(item, filters)) {
                            item
                        } else {
                            null
                        }
                    },
                    fetchPage = fetchPage,
                )
            }

            if (!filters.isActive) {
                val singleResult = fetchPage(query)
                if (singleResult.isFailure) return singleResult
                val rawPage = singleResult.getOrThrow()
                val dedup = IdDeduplicator(query.seenIds)
                val items = rawPage.items.filter { dedup.markUnseen(it.id) }
                return Result.success(
                    DiscoveryPage(
                        items = items,
                        nextCursor = rawPage.nextCursor,
                        nextPageUrl = rawPage.nextPageUrl,
                        scannedCount = rawPage.items.size,
                        scannedPages = 1,
                    ),
                )
            }

            val upstreamLimit = if (filters.isSparseImageFilter) {
                IMAGE_SPARSE_UPSTREAM_LIMIT
            } else {
                IMAGE_STANDARD_UPSTREAM_LIMIT
            }

            return executeMultiPageBackfill(
                query = query,
                upstreamLimit = upstreamLimit,
                maxScanPages = MAX_IMAGE_SCAN_PAGES,
                idOf = { it.id },
                transformMatch = { item ->
                    if (DiscoveryContentFilterMatcher.matchesImage(item, filters)) item else null
                },
                fetchPage = fetchPage,
            )
        }

        /**
         * Smart Multi-Page Cursor Auto-Backfill for Models & Workflows tabs.
         *
         * - Unfiltered (`!query.filters.isActive`): single request at `query.limit` (default 24),
         *   annotating each model with `selectedPreview`, `hasWorkflow`, `hasPrompt`, `loraCount`,
         *   and `hasVideo` via [DiscoveryContentFilterMatcher.matchAndSelectModel] (up to 8 previews).
         * - Filtered (`query.filters.isActive`): scales upstream limit to 50, scans up to
         *   [MAX_MODEL_SCAN_PAGES] (3) pages, selects the best matching preview out of up to 8 previews,
         *   and preserves zero-drop pagination + partial-failure resilience + cursor loop guard.
         */
        internal suspend fun fetchModelsWithBackfill(
            query: DiscoveryQuery,
            fetchPage: suspend (DiscoveryQuery) -> Result<DiscoveryPage<DiscoveryModelItem>>,
        ): Result<DiscoveryPage<DiscoveryModelItem>> {
            val filters = query.filters
            if (!filters.isActive) {
                val singleResult = fetchPage(query)
                if (singleResult.isFailure) return singleResult
                val rawPage = singleResult.getOrThrow()
                val dedup = IdDeduplicator(query.seenIds)
                val annotated = rawPage.items.mapNotNull { model ->
                    if (!dedup.markUnseen(model.id)) return@mapNotNull null
                    DiscoveryContentFilterMatcher.matchAndSelectModel(
                        model = model,
                        filters = filters,
                        maxPreviews = MAX_MODEL_PREVIEWS,
                    )
                }
                return Result.success(
                    DiscoveryPage(
                        items = annotated,
                        nextCursor = rawPage.nextCursor,
                        nextPageUrl = rawPage.nextPageUrl,
                        scannedCount = rawPage.items.size,
                        scannedPages = 1,
                    ),
                )
            }

            return executeMultiPageBackfill(
                query = query,
                upstreamLimit = MODEL_UPSTREAM_LIMIT,
                maxScanPages = MAX_MODEL_SCAN_PAGES,
                idOf = { it.id },
                transformMatch = { model ->
                    DiscoveryContentFilterMatcher.matchAndSelectModel(
                        model = model,
                        filters = filters,
                        maxPreviews = MAX_MODEL_PREVIEWS,
                    )
                },
                fetchPage = fetchPage,
            )
        }

        private suspend fun <T> executeMultiPageBackfill(
            query: DiscoveryQuery,
            upstreamLimit: Int,
            maxScanPages: Int,
            idOf: (T) -> String,
            transformMatch: (T) -> T?,
            fetchPage: suspend (DiscoveryQuery) -> Result<DiscoveryPage<T>>,
        ): Result<DiscoveryPage<T>> {
            val targetPageSize = query.limit.coerceAtLeast(1)
            val dedup = IdDeduplicator(query.seenIds)
            val visitedCursors = HashSet<String>()
            var currentCursor = query.cursor?.trim()?.takeIf { it.isNotEmpty() }
            currentCursor?.let { visitedCursors.add(it) }

            val collected = mutableListOf<T>()
            var totalScanned = 0
            var pagesCompleted = 0
            var lastValidNextCursor: String? = null
            var lastValidNextPageUrl: String? = null

            while (pagesCompleted < maxScanPages) {
                val pageQuery = query.copy(
                    limit = upstreamLimit,
                    cursor = currentCursor,
                )

                val pageResult = try {
                    fetchPage(pageQuery)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }

                if (pageResult.isFailure) {
                    if (pagesCompleted == 0) {
                        return Result.failure(pageResult.exceptionOrNull()!!)
                    }
                    // Partial-failure resilience: preserve previously scanned pages & last valid cursor.
                    break
                }

                val page = pageResult.getOrThrow()
                pagesCompleted++
                totalScanned += page.items.size

                // Zero-drop rule: append ALL matching items from the fetched page without truncating tail.
                for (rawItem in page.items) {
                    if (!dedup.markUnseen(idOf(rawItem))) continue
                    val matched = transformMatch(rawItem)
                    if (matched != null) {
                        collected.add(matched)
                    }
                }

                val upstreamNextCursor = page.nextCursor?.trim()?.takeIf { it.isNotEmpty() }
                val upstreamNextPageUrl = page.nextPageUrl?.trim()?.takeIf { it.isNotEmpty() }

                // Stop immediately on empty upstream page, missing cursor, or repeated/visited cursor cycle.
                if (page.items.isEmpty() || upstreamNextCursor == null) {
                    lastValidNextCursor = null
                    lastValidNextPageUrl = if (page.items.isEmpty()) null else upstreamNextPageUrl
                    break
                }
                if (upstreamNextCursor == currentCursor || !visitedCursors.add(upstreamNextCursor)) {
                    lastValidNextCursor = null
                    lastValidNextPageUrl = null
                    break
                }

                lastValidNextCursor = upstreamNextCursor
                lastValidNextPageUrl = upstreamNextPageUrl
                currentCursor = upstreamNextCursor

                if (collected.size >= targetPageSize) {
                    break
                }
            }

            return Result.success(
                DiscoveryPage(
                    items = collected,
                    nextCursor = lastValidNextCursor,
                    nextPageUrl = lastValidNextPageUrl,
                    scannedCount = totalScanned,
                    scannedPages = pagesCompleted,
                ),
            )
        }

        private class IdDeduplicator(initialNumericIds: Set<Long>) {
            private val seenNumeric = HashSet<Long>(initialNumericIds)
            private val seenStrings = HashSet<String>()

            fun markUnseen(rawId: String): Boolean {
                val trimmed = rawId.trim()
                if (trimmed.isEmpty()) return true
                val numeric = trimmed.toLongOrNull()
                return if (numeric != null) {
                    seenNumeric.add(numeric)
                } else {
                    seenStrings.add(trimmed)
                }
            }
        }
    }
}
