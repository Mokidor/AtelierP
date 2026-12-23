package com.mokidor.atelierp.data.sync

import com.mokidor.atelierp.data.network.AtelierHttpClientFactory
import com.mokidor.atelierp.data.network.awaitResponse
import com.mokidor.atelierp.domain.comfyui.ComfyDependencyComparator
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.OpenWeightsStandardCatalog
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ResolvedModelVersion
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import com.mokidor.atelierp.domain.repository.DiscoveryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * 4-Tier concurrent download URL resolver for ComfyUI workflow dependencies.
 *
 * Strict priority per dependency item (bounded by [MAX_CONCURRENT_RESOLUTIONS] = 4 and
 * per-item timeout [DEFAULT_PER_ITEM_TIMEOUT_MS] = 7000ms; errors never fail collection):
 * - **Tier 1**: Embedded `downloadUrl` already present on the resource (e.g. UI `properties.models`).
 * - **Tier 2**: [OpenWeightsStandardCatalog] built-in & user custom overrides against user-configured
 *   [DependencySyncSettings.openWeightsHubBaseUrl].
 * - **Tier 3**: User-configured discovery site exact lookup by `modelVersionId` or `hash`.
 * - **Tier 4**: Filename fallback search:
 *   - (4a) User-configured discovery site `searchModelsByFilename` matching exact case-insensitive basename.
 *   - (4b) Optional user-configured weights index Hub (`weightsIndexHubBaseUrl`)
 *     `/api/models?search=<stem>&limit=10&expand[]=siblings` exact basename match.
 *
 * Contains ZERO hardcoded discovery site domains, private ComfyUI domains, or API keys.
 */
class ModelDownloadUrlResolver(
    private val discoveryRepository: DiscoveryRepository,
    private val dependencySettingsStore: DependencySettingsStore,
    private val httpClient: OkHttpClient = AtelierHttpClientFactory.sharedBaseClient,
    private val perItemTimeoutMs: Long = DEFAULT_PER_ITEM_TIMEOUT_MS,
) {

    private val shortTimeoutClient: OkHttpClient by lazy {
        val readBudgetMs = perItemTimeoutMs.coerceIn(1_000L, DEFAULT_PER_ITEM_TIMEOUT_MS)
        val callBudgetMs = (readBudgetMs + 1_000L).coerceAtMost(MAX_CALL_TIMEOUT_MS)
        httpClient.newBuilder()
            .connectTimeout(readBudgetMs, TimeUnit.MILLISECONDS)
            .readTimeout(readBudgetMs, TimeUnit.MILLISECONDS)
            .callTimeout(callBudgetMs, TimeUnit.MILLISECONDS)
            .build()
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun resolveAll(
        resources: List<PromptResource>,
        discoverySite: DiscoverySiteConfig? = null,
    ): List<PromptResource> {
        if (resources.isEmpty()) return emptyList()

        val settings = try {
            dependencySettingsStore.settings.first()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            DependencySyncSettings()
        }

        val semaphore = Semaphore(permits = MAX_CONCURRENT_RESOLUTIONS)
        val resolved = coroutineScope {
            resources.map { resource ->
                async {
                    resolveSingleSafely(
                        resource = resource,
                        discoverySite = discoverySite,
                        settings = settings,
                        semaphore = semaphore,
                    )
                }
            }.awaitAll()
        }

        return MetaResourceExtractor.mergeResources(resolved)
    }

    private suspend fun resolveSingleSafely(
        resource: PromptResource,
        discoverySite: DiscoverySiteConfig?,
        settings: DependencySyncSettings,
        semaphore: Semaphore,
    ): PromptResource {
        // Tier 1: Already has an embedded or previously resolved download URL.
        val existingUrl = resource.downloadUrl?.trim().orEmpty()
        if (existingUrl.isNotEmpty()) {
            return resource.copy(
                downloadUrl = existingUrl,
                resolutionTier = resource.resolutionTier ?: 1,
            )
        }

        // Tier 2: Deterministic open-weights standard catalog (+ user custom overrides).
        val tier2Match = resolveTier2Catalog(resource, settings)
        if (tier2Match != null) {
            return tier2Match
        }

        // Tier 3 & Tier 4 require network I/O: guard with bounded semaphore and per-item timeout.
        return try {
            semaphore.withPermit {
                withTimeoutOrNull(perItemTimeoutMs) {
                    resolveViaNetworkTiers(
                        resource = resource,
                        discoverySite = discoverySite,
                        settings = settings,
                    )
                } ?: resource
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            resource
        }
    }

    private fun resolveTier2Catalog(
        resource: PromptResource,
        settings: DependencySyncSettings,
    ): PromptResource? {
        val candidates = listOf(resource.fileName.trim(), resource.name.trim())
            .filter { it.isNotEmpty() }
            .distinct()

        for (candidate in candidates) {
            val match = OpenWeightsStandardCatalog.resolve(candidate, settings)
            if (match != null) {
                val preserveDiffusion = resource.type == "DiffusionModel" ||
                    resource.suggestedSubdir == "diffusion_models"
                val resolvedType = when {
                    preserveDiffusion && match.suggestedSubdir == "checkpoints" -> "DiffusionModel"
                    match.resourceType.isNotBlank() -> match.resourceType
                    else -> resource.type
                }
                val resolvedSubdir = when {
                    preserveDiffusion && match.suggestedSubdir == "checkpoints" -> "diffusion_models"
                    match.suggestedSubdir.isNotBlank() -> match.suggestedSubdir
                    else -> resource.suggestedSubdir
                }
                return resource.copy(
                    fileName = resource.fileName.trim().ifBlank { match.fileName },
                    type = resolvedType,
                    downloadUrl = match.downloadUrl,
                    suggestedSubdir = resolvedSubdir,
                    resolutionTier = 2,
                )
            }
        }
        return null
    }

    private suspend fun resolveViaNetworkTiers(
        resource: PromptResource,
        discoverySite: DiscoverySiteConfig?,
        settings: DependencySyncSettings,
    ): PromptResource {
        var current = resource

        // Tier 3: Discovery site lookup by modelVersionId or hash.
        if (discoverySite != null) {
            val versionId = current.modelVersionId?.trim().orEmpty()
            val hash = current.hash?.trim().orEmpty()

            if (versionId.isNotEmpty() || hash.isNotEmpty()) {
                var resolvedVersion: ResolvedModelVersion? = null

                if (versionId.isNotEmpty()) {
                    resolvedVersion = safeLookup {
                        discoveryRepository.resolveModelVersionById(discoverySite, versionId).getOrNull()
                    }
                }
                if ((resolvedVersion == null || resolvedVersion.downloadUrl.isBlank()) && hash.isNotEmpty()) {
                    val byHash = safeLookup {
                        discoveryRepository.resolveModelVersionByHash(discoverySite, hash).getOrNull()
                    }
                    if (byHash != null && (resolvedVersion == null || byHash.downloadUrl.isNotBlank())) {
                        resolvedVersion = byHash
                    }
                }

                if (resolvedVersion != null) {
                    current = applyResolvedModelVersion(
                        base = current,
                        resolved = resolvedVersion,
                        tier = 3,
                    )
                    if (!current.downloadUrl.isNullOrBlank()) {
                        return current
                    }
                }
            }
        }

        // Tier 4: Filename fallback search (4a Discovery site -> 4b Configurable Weights Index Hub).
        val candidateFileName = current.fileName.trim().ifBlank {
            current.name.trim().takeIf { MetaResourceExtractor.hasModelExtension(it) }.orEmpty()
        }
        if (candidateFileName.isEmpty()) {
            return current
        }

        val targetBasename = ComfyDependencyComparator.normalizeBasename(candidateFileName)
        if (targetBasename.isEmpty()) {
            return current
        }

        // Tier 4a: User-configured discovery site filename search (exact case-insensitive basename match).
        if (discoverySite != null) {
            val matches = safeLookup {
                discoveryRepository.searchModelsByFilename(discoverySite, candidateFileName).getOrDefault(emptyList())
            }.orEmpty()

            val exactMatch = matches.firstOrNull { match ->
                match.downloadUrl.isNotBlank() &&
                    ComfyDependencyComparator.normalizeBasename(match.fileName) == targetBasename
            }
            if (exactMatch != null) {
                return applyResolvedModelVersion(
                    base = current,
                    resolved = exactMatch,
                    tier = 4,
                )
            }
        }

        // Tier 4b: Configurable Weights Index Hub (/api/models?search=<stem>&limit=10&expand[]=siblings).
        val hubBase = settings.weightsIndexHubBaseUrl.trim().trimEnd('/')
        if (hubBase.isNotEmpty() && isValidHttpBaseUrl(hubBase)) {
            val rawLeaf = candidateFileName.replace('\\', '/').substringAfterLast('/').trim()
            val stem = MetaResourceExtractor.stripModelExtension(rawLeaf).trim()
            if (stem.isNotEmpty()) {
                val hubUrl = safeLookup {
                    searchWeightsIndexHub(
                        hubBase = hubBase,
                        stem = stem,
                        targetBasename = targetBasename,
                    )
                }
                if (!hubUrl.isNullOrBlank()) {
                    return current.copy(
                        downloadUrl = hubUrl,
                        resolutionTier = 4,
                    )
                }
            }
        }

        return current
    }

    private suspend fun searchWeightsIndexHub(
        hubBase: String,
        stem: String,
        targetBasename: String,
    ): String? = withContext(Dispatchers.IO) {
        val baseHttpUrl = hubBase.toHttpUrlOrNull() ?: return@withContext null
        val encodedStem = URLEncoder.encode(stem, StandardCharsets.UTF_8.name()).replace("+", "%20")
        val searchUrl = "$hubBase/api/models?search=$encodedStem&limit=$WEIGHTS_INDEX_LIMIT&expand[]=siblings"
        val request = Request.Builder()
            .url(searchUrl)
            .get()
            .build()

        val bodyText = shortTimeoutClient.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) return@withContext null
            response.body?.string().orEmpty()
        }
        if (bodyText.isBlank()) return@withContext null

        val root = runCatching { json.parseToJsonElement(bodyText) }.getOrNull() ?: return@withContext null
        val repos = root as? JsonArray ?: return@withContext null

        for (repoElem in repos) {
            val repoObj = repoElem as? JsonObject ?: continue
            val repoId = repoObj.stringField("id")
                .ifBlank { repoObj.stringField("modelId") }
                .trim('/')
            if (repoId.isEmpty()) continue

            val siblings = repoObj["siblings"] as? JsonArray ?: continue
            for (sibElem in siblings) {
                val sibObj = sibElem as? JsonObject ?: continue
                val rfilename = sibObj.stringField("rfilename").trimStart('/')
                if (rfilename.isEmpty()) continue

                if (ComfyDependencyComparator.normalizeBasename(rfilename) == targetBasename) {
                    val urlBuilder = baseHttpUrl.newBuilder()
                    for (segment in repoId.split('/').filter { it.isNotEmpty() }) {
                        urlBuilder.addPathSegment(segment)
                    }
                    urlBuilder.addPathSegment("resolve")
                    urlBuilder.addPathSegment("main")
                    for (segment in rfilename.split('/').filter { it.isNotEmpty() }) {
                        urlBuilder.addPathSegment(segment)
                    }
                    return@withContext urlBuilder.build().toString()
                }
            }
        }
        null
    }

    private fun applyResolvedModelVersion(
        base: PromptResource,
        resolved: ResolvedModelVersion,
        tier: Int,
    ): PromptResource {
        val preserveDiffusion = base.type == "DiffusionModel" ||
            base.suggestedSubdir == "diffusion_models"
        val normalizedResolvedType = MetaResourceExtractor.normalizeResourceType(resolved.modelType)

        val resolvedType = when {
            preserveDiffusion -> "DiffusionModel"
            normalizedResolvedType.isNotBlank() -> normalizedResolvedType
            else -> base.type
        }
        val resolvedName = resolved.modelName.trim()
            .takeIf { it.isNotEmpty() }
            ?: base.name.takeUnless(::isPlaceholderName)
            ?: MetaResourceExtractor.cleanDisplayName(resolved.fileName).ifBlank { base.name }

        val resolvedFileName = if (base.fileName.isNotBlank() && MetaResourceExtractor.hasModelExtension(base.fileName)) {
            base.fileName.trim()
        } else {
            resolved.fileName.trim().ifBlank { base.fileName.trim() }
        }

        val resolvedDownloadUrl = resolved.downloadUrl.trim().takeIf { it.isNotEmpty() }
            ?: base.downloadUrl?.trim()?.takeIf { it.isNotEmpty() }

        val resolvedHash = base.hash?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolved.sha256OrAutoV2Hash.trim().takeIf { it.isNotEmpty() }

        val resolvedVersionId = resolved.modelVersionId.trim().takeIf { it.isNotEmpty() }
            ?: base.modelVersionId?.trim()?.takeIf { it.isNotEmpty() }

        val resolvedSubdir = when {
            preserveDiffusion -> "diffusion_models"
            !base.suggestedSubdir.isNullOrBlank() -> base.suggestedSubdir
            resolved.suggestedSubdir.isNotBlank() -> resolved.suggestedSubdir.trim()
            resolvedType.isNotBlank() -> ModelDirMapper.defaultDirForModelType(resolvedType)
            else -> null
        }

        return base.copy(
            name = resolvedName,
            fileName = resolvedFileName,
            type = resolvedType,
            modelVersionId = resolvedVersionId,
            hash = resolvedHash,
            downloadUrl = resolvedDownloadUrl,
            suggestedSubdir = resolvedSubdir,
            resolutionTier = if (!resolvedDownloadUrl.isNullOrBlank()) tier else base.resolutionTier,
        )
    }

    private suspend inline fun <T> safeLookup(crossinline block: suspend () -> T?): T? =
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }

    private fun isPlaceholderName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.isEmpty() || PLACEHOLDER_NAME_REGEX.matches(trimmed)
    }

    private fun isValidHttpBaseUrl(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("https://") || lower.startsWith("http://")) &&
            url.toHttpUrlOrNull() != null
    }

    private fun JsonObject.stringField(key: String): String {
        val elem = this[key] ?: return ""
        if (elem is JsonNull) return ""
        return (elem as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    companion object {
        const val MAX_CONCURRENT_RESOLUTIONS: Int = 4
        const val DEFAULT_PER_ITEM_TIMEOUT_MS: Long = 7_000L
        private const val MAX_CALL_TIMEOUT_MS: Long = 8_000L
        private const val WEIGHTS_INDEX_LIMIT: Int = 10
        private val PLACEHOLDER_NAME_REGEX = Regex("""^[A-Za-z]+\s+#[A-Za-z0-9]+$""")
    }
}
