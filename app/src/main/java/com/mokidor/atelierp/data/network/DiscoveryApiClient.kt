package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.domain.comfyui.ComfyDependencyComparator
import com.mokidor.atelierp.domain.comfyui.DiscoveryUrlBuilder
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelFile
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPage
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.ResolvedModelVersion
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.ParameterTextParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

data class FetchedDiscoveryEnums(
    val activeBaseModels: List<String> = emptyList(),
    val allBaseModels: List<String> = emptyList(),
    val modelTypes: List<String> = emptyList(),
)

/**
 * HTTP API client for user-configured Civitai-compatible v1 Discovery sites.
 *
 * Strictly delegates URL & query building to [DiscoveryUrlBuilder]:
 * - Never sends `browsingLevel`.
 * - Sends `nsfw=true/false` and `withMeta=true` on `/api/v1/images`.
 * - Omits `period` when `query` is non-blank on `/api/v1/models` or `username`/`modelId` on `/api/v1/images`.
 * - Uses dual `types=Workflows&types=ComfyWorkflows` for the Workflows tab (`WorkflowTypeFilter.ALL`).
 * - Zero hardcoded domains, URLs, or API keys; never logs credentials.
 */
class DiscoveryApiClient(
    private val baseClient: OkHttpClient = AtelierHttpClientFactory.sharedBaseClient,
    private val longRunningClient: OkHttpClient = AtelierHttpClientFactory.createLongRunningClient(baseClient),
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun fetchImages(
        site: DiscoverySiteConfig,
        apiKey: String?,
        query: DiscoveryQuery,
    ): Result<DiscoveryPage<DiscoveryImageItem>> = runNetworkCatching {
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val builtUrl = DiscoveryUrlBuilder.buildImagesRequest(normalizedBase, query)

        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(builtUrl.fullUrl), apiKey)
            .get()
            .build()

        val bodyText = executeStringRequest(baseClient, request)
        val root = parseJsonObject(bodyText, "发现图库响应")
        val itemsArr = root["items"] as? JsonArray ?: JsonArray(emptyList())

        val items = itemsArr.mapIndexedNotNull { index, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            parseImageItem(obj, siteBaseUrl = normalizedBase, fallbackId = "img_$index")
        }

        val (nextCursor, nextPageUrl) = parsePaginationMetadata(root["metadata"] as? JsonObject)
        DiscoveryPage(
            items = items,
            nextCursor = nextCursor,
            nextPageUrl = nextPageUrl,
        )
    }

    suspend fun fetchModels(
        site: DiscoverySiteConfig,
        apiKey: String?,
        query: DiscoveryQuery,
    ): Result<DiscoveryPage<DiscoveryModelItem>> = runNetworkCatching {
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val builtUrl = DiscoveryUrlBuilder.buildModelsRequest(normalizedBase, query)

        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(builtUrl.fullUrl), apiKey)
            .get()
            .build()

        val bodyText = executeStringRequest(baseClient, request)
        val root = parseJsonObject(bodyText, "发现模型响应")
        val itemsArr = root["items"] as? JsonArray ?: JsonArray(emptyList())

        val items = itemsArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            parseModelItem(obj, siteBaseUrl = normalizedBase)
        }

        val (nextCursor, nextPageUrl) = parsePaginationMetadata(root["metadata"] as? JsonObject)
        DiscoveryPage(
            items = items,
            nextCursor = nextCursor,
            nextPageUrl = nextPageUrl,
        )
    }

    /**
     * Fetches dynamic site enumerations via `GET {apiV1}/enums`, robustly parsing `ActiveBaseModel`,
     * `BaseModel`, and `ModelType` from either JSON arrays of strings or JSON object maps.
     */
    suspend fun fetchEnums(
        site: DiscoverySiteConfig,
        apiKey: String?,
    ): Result<FetchedDiscoveryEnums> = runNetworkCatching {
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val url = DiscoveryUrlBuilder.buildEnumsUrl(normalizedBase)
        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(url), apiKey)
            .get()
            .build()

        val bodyText = executeStringRequest(baseClient, request)
        parseEnumsResponse(bodyText)
    }

    /**
     * Fetches popular tags via `GET {apiV1}/tags?limit=<limit>`, extracting trimmed & deduplicated
     * `items[].name` values.
     */
    suspend fun fetchPopularTags(
        site: DiscoverySiteConfig,
        apiKey: String?,
        limit: Int = 40,
    ): Result<List<String>> = runNetworkCatching {
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val url = DiscoveryUrlBuilder.buildTagsUrl(normalizedBase, limit)
        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(url), apiKey)
            .get()
            .build()

        val bodyText = executeStringRequest(baseClient, request)
        parseTagsResponse(bodyText)
    }

    /**
     * Fetches full image metadata for a specific [postId] via `GET /api/v1/images?postId=...&withMeta=true&nsfw=...`.
     *
     * Tries `nsfw=true` first and gracefully falls back to `nsfw=false` when empty or unsuccessful
     * so both SFW and NSFW posts resolve reliably — still NEVER sending `browsingLevel`.
     * Matches [targetImageId] when present, otherwise prefers the first item containing a workflow.
     */
    suspend fun fetchImageByPostId(
        site: DiscoverySiteConfig,
        apiKey: String?,
        postId: String,
        targetImageId: String,
    ): Result<DiscoveryImageItem?> = runNetworkCatching {
        val cleanPostId = postId.trim()
        if (cleanPostId.isEmpty()) return@runNetworkCatching null
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val cleanTargetId = targetImageId.trim()

        var bestCandidate: DiscoveryImageItem? = null
        var lastError: Throwable? = null
        var anyAttemptSucceeded = false

        for (nsfwFlag in listOf(true, false)) {
            val attempt = try {
                val builtUrl = DiscoveryUrlBuilder.buildPostImagesRequest(
                    baseUrl = normalizedBase,
                    postId = cleanPostId,
                    nsfw = nsfwFlag,
                )
                val request = AtelierHttpClientFactory
                    .applyDiscoveryAuth(Request.Builder().url(builtUrl.fullUrl), apiKey)
                    .get()
                    .build()

                val bodyText = executeStringRequest(baseClient, request)
                val root = parseJsonObject(bodyText, "帖子图像元数据")
                val itemsArr = root["items"] as? JsonArray ?: JsonArray(emptyList())
                val parsedItems = itemsArr.mapIndexedNotNull { index, elem ->
                    val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
                    parseImageItem(obj, siteBaseUrl = normalizedBase, fallbackId = "post_${cleanPostId}_$index")
                }
                anyAttemptSucceeded = true
                pickBestPostImage(parsedItems, cleanTargetId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                null
            }

            if (attempt != null) {
                val exactMatch = cleanTargetId.isNotEmpty() && attempt.id == cleanTargetId
                if (bestCandidate == null ||
                    (exactMatch && bestCandidate.id != cleanTargetId) ||
                    (attempt.hasWorkflow && !bestCandidate.hasWorkflow)
                ) {
                    bestCandidate = attempt
                }
                if (exactMatch || attempt.hasWorkflow) {
                    return@runNetworkCatching bestCandidate
                }
            }
        }

        if (bestCandidate != null || anyAttemptSucceeded) {
            bestCandidate
        } else {
            throw (lastError ?: AppError.Unknown("无法拉取帖子图像元数据"))
        }
    }

    /**
     * Resolves canonical model version metadata via `GET /api/v1/model-versions/{modelVersionId}`.
     * Returns `Result.success(null)` on HTTP 404.
     */
    suspend fun resolveModelVersionById(
        site: DiscoverySiteConfig,
        apiKey: String?,
        modelVersionId: String,
    ): Result<ResolvedModelVersion?> = runNetworkCatching {
        val cleanId = modelVersionId.trim()
        if (cleanId.isEmpty()) return@runNetworkCatching null
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val url = DiscoveryUrlBuilder.buildModelVersionByIdUrl(normalizedBase, cleanId)
        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(url), apiKey)
            .get()
            .build()

        val bodyText = executeOptionalStringRequest(baseClient, request) ?: return@runNetworkCatching null
        parseResolvedModelVersion(bodyText, fallbackVersionId = cleanId)
    }

    /**
     * Resolves canonical model version metadata via `GET /api/v1/model-versions/by-hash/{hash}`.
     * Returns `Result.success(null)` on HTTP 404.
     */
    suspend fun resolveModelVersionByHash(
        site: DiscoverySiteConfig,
        apiKey: String?,
        hash: String,
    ): Result<ResolvedModelVersion?> = runNetworkCatching {
        val cleanHash = hash.trim()
        if (cleanHash.isEmpty()) return@runNetworkCatching null
        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val url = DiscoveryUrlBuilder.buildModelVersionByHashUrl(normalizedBase, cleanHash)
        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(url), apiKey)
            .get()
            .build()

        val bodyText = executeOptionalStringRequest(baseClient, request) ?: return@runNetworkCatching null
        parseResolvedModelVersion(bodyText, fallbackHash = cleanHash)
    }

    /**
     * Searches user-configured discovery site models by filename stem via
     * `GET {apiV1}/models?query=<stem>&nsfw=<site.nsfwEnabled>` (strictly omitting `browsingLevel`
     * and `period`) and matches exact basename or normalized stem across `modelVersions[].files[]`.
     */
    suspend fun searchModelsByFilename(
        site: DiscoverySiteConfig,
        apiKey: String?,
        fileName: String,
    ): Result<List<ResolvedModelVersion>> = runNetworkCatching {
        val rawBase = fileName.trim().replace('\\', '/').substringAfterLast('/').trim()
        val queryStem = MetaResourceExtractor.stripModelExtension(rawBase).trim()
        if (queryStem.isEmpty()) return@runNetworkCatching emptyList()

        val normalizedBase = AtelierHttpClientFactory.normalizeBaseUrl(site.baseUrl)
        val endpoint = "${DiscoveryUrlBuilder.apiV1BaseUrl(normalizedBase)}/models"
        val httpUrl = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("query", queryStem)
            .addQueryParameter("nsfw", if (site.nsfwEnabled) "true" else "false")
            .build()

        val request = AtelierHttpClientFactory
            .applyDiscoveryAuth(Request.Builder().url(httpUrl), apiKey)
            .get()
            .build()

        val bodyText = executeStringRequest(baseClient, request)
        val root = parseJsonObject(bodyText, "文件名模型搜索响应")
        val itemsArr = root["items"] as? JsonArray ?: JsonArray(emptyList())

        val targetBasename = ComfyDependencyComparator.normalizeBasename(rawBase)
        val targetStem = ComfyDependencyComparator.normalizeStem(rawBase)
        val targetStemKey = MetaResourceExtractor.normalizeStemKey(rawBase)

        data class RankedMatch(
            val rank: Int,
            val primary: Boolean,
            val resolved: ResolvedModelVersion,
        )

        val candidates = mutableListOf<RankedMatch>()

        for (itemElem in itemsArr) {
            val modelObj = itemElem as? JsonObject ?: continue
            val modelName = modelObj.stringField("name")
            val rawModelType = modelObj.stringField("type")
            val normalizedType = MetaResourceExtractor.normalizeResourceType(rawModelType)
            val suggestedSubdir = normalizedType
                .takeIf { it.isNotBlank() }
                ?.let(ModelDirMapper::defaultDirForModelType)
                .orEmpty()

            val versionsArr = modelObj["modelVersions"] as? JsonArray ?: continue
            for (vElem in versionsArr) {
                val vObj = vElem as? JsonObject ?: continue
                val versionId = vObj.rawPrimitiveField("id")
                val versionName = vObj.stringField("name")
                val baseModel = vObj.stringField("baseModel")
                val versionDownloadUrl = vObj.stringField("downloadUrl")
                val trainedWords = (vObj["trainedWords"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    .orEmpty()

                val filesArr = vObj["files"] as? JsonArray ?: continue
                for (fElem in filesArr) {
                    val fObj = fElem as? JsonObject ?: continue
                    val fName = fObj.stringField("name")
                    val fUrl = fObj.stringField("downloadUrl").ifBlank { versionDownloadUrl }
                    if (fName.isBlank() || fUrl.isBlank()) continue

                    val fBasename = ComfyDependencyComparator.normalizeBasename(fName)
                    val fStem = ComfyDependencyComparator.normalizeStem(fName)
                    val fStemKey = MetaResourceExtractor.normalizeStemKey(fName)

                    val rank = when {
                        targetBasename.isNotEmpty() && fBasename == targetBasename -> 0
                        targetStem.isNotEmpty() && fStem == targetStem -> 1
                        targetStemKey.length >= 3 && fStemKey == targetStemKey -> 2
                        else -> continue
                    }

                    val hashesObj = fObj["hashes"] as? JsonObject
                    val resolvedHash = hashesObj?.let { h ->
                        h.stringField("AutoV2")
                            .ifBlank { h.stringField("autoV2") }
                            .ifBlank { h.stringField("SHA256") }
                            .ifBlank { h.stringField("sha256") }
                            .ifBlank { h.stringField("AutoV3") }
                            .ifBlank { h.stringField("AutoV1") }
                    }.orEmpty()

                    candidates.add(
                        RankedMatch(
                            rank = rank,
                            primary = fObj.booleanField("primary") ?: false,
                            resolved = ResolvedModelVersion(
                                modelVersionId = versionId,
                                modelName = modelName,
                                versionName = versionName,
                                modelType = normalizedType,
                                baseModel = baseModel,
                                fileName = fName,
                                downloadUrl = fUrl,
                                sha256OrAutoV2Hash = resolvedHash,
                                suggestedSubdir = suggestedSubdir,
                                trainedWords = trainedWords,
                            ),
                        ),
                    )
                }
            }
        }

        val seenKeys = LinkedHashSet<String>()
        candidates
            .sortedWith(compareBy<RankedMatch>({ it.rank }, { if (it.primary) 0 else 1 }))
            .map { it.resolved }
            .filter { resolved ->
                val dedupKey = "${resolved.modelVersionId}|${resolved.fileName.lowercase()}|${resolved.downloadUrl}"
                seenKeys.add(dedupKey)
            }
    }

    suspend fun downloadWorkflowJson(
        site: DiscoverySiteConfig,
        apiKey: String?,
        downloadUrl: String,
    ): Result<String> = runNetworkCatching {
        val targetUrl = AtelierHttpClientFactory.normalizeBaseUrl(downloadUrl)
        val builder = Request.Builder()
            .url(targetUrl)
            .header("Accept", "application/json, application/zip, text/plain, */*")
        if (AtelierHttpClientFactory.isSameOrigin(site.baseUrl, targetUrl)) {
            AtelierHttpClientFactory.applyDiscoveryAuth(builder, apiKey)
        }

        val bytes = executeBytesRequest(
            client = longRunningClient,
            request = builder.get().build(),
            maxBytes = MAX_WORKFLOW_DOWNLOAD_BYTES,
        )
        val content = if (isZipArchive(bytes)) {
            extractFirstJsonFromZip(bytes)
                ?: throw AppError.ParseError("下载的压缩包中未找到工作流 JSON 文件")
        } else {
            String(bytes, StandardCharsets.UTF_8)
        }

        val trimmed = content.trim()
        if (trimmed.isEmpty()) {
            throw AppError.ParseError("下载的工作流内容为空")
        }
        trimmed
    }

    suspend fun downloadMediaBytes(
        site: DiscoverySiteConfig,
        apiKey: String?,
        url: String,
    ): Result<ByteArray> = runNetworkCatching {
        val targetUrl = AtelierHttpClientFactory.normalizeBaseUrl(url)
        val builder = Request.Builder()
            .url(targetUrl)
            .header("Accept", "image/*, video/*, */*;q=0.8")
        if (AtelierHttpClientFactory.isSameOrigin(site.baseUrl, targetUrl)) {
            AtelierHttpClientFactory.applyDiscoveryAuth(builder, apiKey)
        }
        executeBytesRequest(longRunningClient, builder.get().build())
    }

    // -------------------------------------------------------------------------
    // JSON Parsing Helpers
    // -------------------------------------------------------------------------

    private fun pickBestPostImage(
        items: List<DiscoveryImageItem>,
        targetImageId: String,
    ): DiscoveryImageItem? {
        if (items.isEmpty()) return null
        if (targetImageId.isNotEmpty()) {
            items.firstOrNull { it.id == targetImageId }?.let { return it }
        }
        return items.firstOrNull { it.hasWorkflow } ?: items.first()
    }

    private fun parseResolvedModelVersion(
        rawBody: String,
        fallbackVersionId: String = "",
        fallbackHash: String = "",
    ): ResolvedModelVersion {
        val root = parseJsonObject(rawBody, "模型版本详情")
        val modelObj = root["model"] as? JsonObject

        val modelVersionId = root.rawPrimitiveField("id").ifBlank { fallbackVersionId }
        val modelName = modelObj?.stringField("name").orEmpty()
            .ifBlank { root.stringField("modelName") }
        val versionName = root.stringField("name")
        val rawModelType = modelObj?.stringField("type").orEmpty()
            .ifBlank { root.stringField("type") }
        val normalizedType = MetaResourceExtractor.normalizeResourceType(rawModelType)
        val baseModel = root.stringField("baseModel")

        val filesArr = root["files"] as? JsonArray ?: JsonArray(emptyList())
        val fileObjects = filesArr.mapNotNull { it as? JsonObject }
        val primaryFile = fileObjects.firstOrNull { it.booleanField("primary") == true }
            ?: fileObjects.firstOrNull {
                it.stringField("type").equals("Model", ignoreCase = true) ||
                    it.stringField("name").endsWith(".safetensors", ignoreCase = true)
            }
            ?: fileObjects.firstOrNull()

        val fileName = primaryFile?.stringField("name").orEmpty()
        val downloadUrl = primaryFile?.stringField("downloadUrl").orEmpty()
            .ifBlank { root.stringField("downloadUrl") }

        val hashesObj = primaryFile?.get("hashes") as? JsonObject
        val resolvedHash = hashesObj?.let { h ->
            h.stringField("AutoV2")
                .ifBlank { h.stringField("autoV2") }
                .ifBlank { h.stringField("SHA256") }
                .ifBlank { h.stringField("sha256") }
                .ifBlank { h.stringField("AutoV3") }
                .ifBlank { h.stringField("AutoV1") }
        }.orEmpty().ifBlank { fallbackHash }

        val trainedWords = (root["trainedWords"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        val suggestedSubdir = if (normalizedType.isNotBlank() || fileName.isNotBlank() || baseModel.isNotBlank()) {
            ModelDirMapper.inferSubdirFromMetadata(
                type = normalizedType,
                fileName = fileName,
                modelName = modelName,
                baseModel = baseModel,
            )
        } else {
            ""
        }

        return ResolvedModelVersion(
            modelVersionId = modelVersionId,
            modelName = modelName,
            versionName = versionName,
            modelType = normalizedType,
            baseModel = baseModel,
            fileName = fileName,
            downloadUrl = downloadUrl,
            sha256OrAutoV2Hash = resolvedHash,
            suggestedSubdir = suggestedSubdir,
            trainedWords = trainedWords,
        )
    }

    internal fun parseEnumsResponse(rawBody: String): FetchedDiscoveryEnums {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return FetchedDiscoveryEnums()
        val root = parseJsonObject(trimmed, "发现站枚举目录")
        val target = (root["enums"] as? JsonObject)
            ?: (root["data"] as? JsonObject)
            ?: root

        val activeBaseModels = extractEnumValues(
            findFieldIgnoreCase(target, "ActiveBaseModel", "activeBaseModels", "ActiveBaseModels"),
        )
        val allBaseModels = extractEnumValues(
            findFieldIgnoreCase(target, "BaseModel", "baseModels", "BaseModels"),
        )
        val modelTypes = extractEnumValues(
            findFieldIgnoreCase(target, "ModelType", "modelTypes", "ModelTypes"),
        )

        return FetchedDiscoveryEnums(
            activeBaseModels = activeBaseModels,
            allBaseModels = allBaseModels,
            modelTypes = modelTypes,
        )
    }

    internal fun parseTagsResponse(rawBody: String): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyList()
        val element = try {
            json.parseToJsonElement(trimmed)
        } catch (e: Exception) {
            throw AppError.ParseError(
                details = "热门标签 JSON 解析失败：${e.message?.take(120).orEmpty()}",
                cause = e,
            )
        }
        val itemsArr = when (element) {
            is JsonArray -> element
            is JsonObject -> (element["items"] ?: element["tags"] ?: element["data"]) as? JsonArray
            else -> null
        } ?: return emptyList()

        val seenLower = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        for (item in itemsArr) {
            val tagName = when (item) {
                is JsonObject -> item.stringField("name").ifBlank { item.stringField("tag") }
                is JsonPrimitive -> item.takeUnless { it is JsonNull }?.contentOrNull?.trim().orEmpty()
                else -> ""
            }
            if (tagName.isNotEmpty() && seenLower.add(tagName.lowercase())) {
                result.add(tagName)
            }
        }
        return result
    }

    private fun findFieldIgnoreCase(obj: JsonObject, vararg candidates: String): JsonElement? {
        for (candidate in candidates) {
            obj[candidate]?.let { return it }
        }
        val lowerCandidates = candidates.map { it.lowercase() }.toSet()
        for ((key, value) in obj) {
            if (key.lowercase() in lowerCandidates) {
                return value
            }
        }
        return null
    }

    private fun extractEnumValues(element: JsonElement?): List<String> {
        if (element == null || element is JsonNull) return emptyList()
        val rawValues = when (element) {
            is JsonArray -> element.mapNotNull { item ->
                when (item) {
                    is JsonPrimitive -> item.takeUnless { it is JsonNull }?.contentOrNull?.trim()
                    is JsonObject -> item.stringField("name")
                        .ifBlank { item.stringField("value") }
                        .ifBlank { item.stringField("label") }
                    else -> null
                }
            }
            is JsonObject -> element.entries.mapNotNull { (key, value) ->
                when (value) {
                    is JsonPrimitive -> when {
                        value is JsonNull -> key.trim()
                        value.isString -> value.content.trim().ifBlank { key.trim() }
                        else -> key.trim()
                    }
                    is JsonObject -> value.stringField("name")
                        .ifBlank { value.stringField("value") }
                        .ifBlank { value.stringField("label") }
                        .ifBlank { key.trim() }
                    else -> key.trim()
                }
            }
            else -> emptyList()
        }

        val seenLower = LinkedHashSet<String>()
        val deduped = mutableListOf<String>()
        for (raw in rawValues) {
            val clean = raw.trim()
            if (clean.isNotEmpty() && seenLower.add(clean.lowercase())) {
                deduped.add(clean)
            }
        }
        return deduped
    }

    private fun parseImageItem(
        obj: JsonObject,
        siteBaseUrl: String,
        fallbackId: String,
    ): DiscoveryImageItem? {
        val url = obj.stringField("url")
        if (url.isBlank()) return null

        val id = obj.rawPrimitiveField("id").ifBlank { fallbackId }
        val postId = obj.rawPrimitiveField("postId")
            .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val width = obj.intField("width") ?: 0
        val height = obj.intField("height") ?: 0
        val mediaType = obj.stringField("type")
        val mimeType = obj.stringField("mimeType")
        val isVideo = DiscoveryUrlBuilder.isVideoMedia(mediaType, url) ||
            mimeType.startsWith("video/", ignoreCase = true)

        val (nsfwLevel, isNsfw) = parseNsfwStatus(obj["nsfwLevel"], obj["nsfw"])

        val statsObj = obj["stats"] as? JsonObject
        val statsLikes = if (statsObj != null) {
            val reactions = (statsObj.intField("likeCount") ?: 0) +
                (statsObj.intField("heartCount") ?: 0) +
                (statsObj.intField("laughCount") ?: 0) +
                (statsObj.intField("cryCount") ?: 0)
            val thumbsUp = statsObj.intField("thumbsUpCount") ?: 0
            maxOf(reactions, thumbsUp)
        } else {
            0
        }

        val username = obj.stringField("username")
            .ifBlank { (obj["user"] as? JsonObject)?.stringField("username").orEmpty() }

        val parsedMeta = parseMetaElement(obj["meta"])
        val rawMetaObj = obj["meta"] as? JsonObject
        val baseModel = obj.stringField("baseModel")
            .ifBlank { rawMetaObj?.stringField("baseModel").orEmpty() }
            .ifBlank { (rawMetaObj?.get("meta") as? JsonObject)?.stringField("baseModel").orEmpty() }
            .ifBlank { parsedMeta?.baseModel.orEmpty() }

        val hasWorkflow = !parsedMeta?.workflowApiJson.isNullOrBlank() ||
            !parsedMeta?.workflowUiJson.isNullOrBlank()
        val workflowNodeCount = parsedMeta?.workflowNodeCount ?: 0
        val resources = parsedMeta?.resources.orEmpty()
        val loraCount = resources.count { MetaResourceExtractor.isLoraType(it.type) }
            .let { typedCount -> if (typedCount > 0) typedCount else parsedMeta?.loras?.size ?: 0 }

        val sourcePageUrl = if (id.isNotBlank() && id != fallbackId) {
            DiscoveryUrlBuilder.buildImagePageUrl(siteBaseUrl, id)
        } else {
            DiscoveryUrlBuilder.normalizeRootUrl(siteBaseUrl)
        }

        return DiscoveryImageItem(
            id = id,
            url = url,
            width = width,
            height = height,
            isVideo = isVideo,
            nsfwLevel = nsfwLevel,
            isNsfw = isNsfw,
            username = username,
            statsLikes = statsLikes,
            meta = parsedMeta,
            sourcePageUrl = sourcePageUrl,
            postId = postId,
            hasWorkflow = hasWorkflow,
            workflowNodeCount = workflowNodeCount,
            resources = resources,
            loraCount = loraCount,
            mediaType = mediaType,
            baseModel = baseModel,
        )
    }

    private fun parseModelItem(
        obj: JsonObject,
        siteBaseUrl: String,
    ): DiscoveryModelItem? {
        val id = obj.rawPrimitiveField("id")
        val name = obj.stringField("name")
        if (id.isBlank() && name.isBlank()) return null

        val type = obj.stringField("type")
        val (nsfwLevel, isNsfw) = parseNsfwStatus(obj["nsfwLevel"], obj["nsfw"])
        val creatorObj = obj["creator"] as? JsonObject
        val creatorName = creatorObj?.stringField("username").orEmpty()

        val statsObj = obj["stats"] as? JsonObject
        val downloadCount = statsObj?.intField("downloadCount") ?: 0
        val rating = statsObj?.doubleField("rating") ?: 0.0

        val tags = (obj["tags"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        val versionsArr = obj["modelVersions"] as? JsonArray ?: JsonArray(emptyList())
        val versions = versionsArr.mapNotNull { versionElem ->
            val vObj = versionElem as? JsonObject ?: return@mapNotNull null
            parseModelVersion(vObj, modelId = id, siteBaseUrl = siteBaseUrl)
        }

        return DiscoveryModelItem(
            id = id,
            name = name.ifBlank { "Model #$id" },
            type = type,
            nsfw = isNsfw,
            nsfwLevel = nsfwLevel,
            creatorName = creatorName,
            downloadCount = downloadCount,
            rating = rating,
            tags = tags,
            versions = versions,
            sourcePageUrl = DiscoveryUrlBuilder.buildModelPageUrl(siteBaseUrl, id),
        )
    }

    private fun parseModelVersion(
        vObj: JsonObject,
        modelId: String,
        siteBaseUrl: String,
    ): DiscoveryModelVersion {
        val versionId = vObj.rawPrimitiveField("id")
        val versionDownloadUrl = vObj.stringField("downloadUrl")

        val trainedWords = (vObj["trainedWords"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        val filesArr = vObj["files"] as? JsonArray ?: JsonArray(emptyList())
        val files = filesArr.mapNotNull { fileElem ->
            val fObj = fileElem as? JsonObject ?: return@mapNotNull null
            val fileName = fObj.stringField("name")
            val fileUrl = fObj.stringField("downloadUrl").ifBlank { versionDownloadUrl }
            if (fileName.isBlank() && fileUrl.isBlank()) return@mapNotNull null
            DiscoveryModelFile(
                id = fObj.rawPrimitiveField("id"),
                name = fileName,
                downloadUrl = fileUrl,
                sizeKb = fObj.doubleField("sizeKB") ?: fObj.doubleField("sizeKb") ?: 0.0,
                primary = fObj.booleanField("primary") ?: false,
            )
        }

        val imagesArr = vObj["images"] as? JsonArray ?: JsonArray(emptyList())
        val previewImages = imagesArr.mapIndexedNotNull { idx, imgElem ->
            val imgObj = imgElem as? JsonObject ?: return@mapIndexedNotNull null
            parseImageItem(
                obj = imgObj,
                siteBaseUrl = siteBaseUrl,
                fallbackId = "${modelId}_${versionId}_$idx",
            )
        }

        return DiscoveryModelVersion(
            id = versionId,
            name = vObj.stringField("name"),
            baseModel = vObj.stringField("baseModel"),
            trainedWords = trainedWords,
            downloadUrl = versionDownloadUrl,
            files = files,
            previewImages = previewImages,
        )
    }

    private fun parseMetaElement(metaElem: JsonElement?): ParsedMetadata? {
        if (metaElem == null || metaElem is JsonNull) return null
        return when (metaElem) {
            is JsonObject -> {
                val hasTopLevelData = metaElem.containsKey("prompt") ||
                    metaElem.containsKey("comfy") ||
                    metaElem.containsKey("civitaiResources") ||
                    metaElem.containsKey("additionalResources") ||
                    metaElem.containsKey("resources") ||
                    metaElem.containsKey("hashes")
                val targetObj = if (!hasTopLevelData && metaElem["meta"] is JsonObject) {
                    metaElem["meta"] as JsonObject
                } else {
                    metaElem
                }
                val parsed = ParameterTextParser.parseMetaJson(targetObj)
                parsed.takeUnless { it.isEmpty }
            }
            is JsonPrimitive -> {
                val raw = metaElem.contentOrNull?.trim().orEmpty()
                if (raw.isEmpty()) return null
                val parsed = ParameterTextParser.parse(raw)
                parsed.takeUnless { it.isEmpty }
            }
            else -> null
        }
    }

    internal fun parseNsfwStatus(
        nsfwLevelElem: JsonElement?,
        nsfwElem: JsonElement?,
    ): Pair<String, Boolean> {
        var explicitNsfwBool: Boolean? = null
        var fallbackLevelFromNsfwField = ""

        if (nsfwElem is JsonPrimitive && nsfwElem !is JsonNull) {
            val boolVal = nsfwElem.booleanOrNull
            if (boolVal != null) {
                explicitNsfwBool = boolVal
            } else {
                val strVal = nsfwElem.contentOrNull?.trim().orEmpty()
                when {
                    strVal.equals("true", ignoreCase = true) -> explicitNsfwBool = true
                    strVal.equals("false", ignoreCase = true) -> explicitNsfwBool = false
                    strVal.isNotEmpty() -> fallbackLevelFromNsfwField = strVal
                }
            }
        }

        val normalizedLevel = normalizeNsfwLevel(nsfwLevelElem)
            .ifBlank { normalizeNsfwLevelString(fallbackLevelFromNsfwField) }
            .ifBlank { if (explicitNsfwBool == true) "Mature" else "None" }

        val levelIsNsfw = normalizedLevel in NSFW_LEVEL_NAMES
        val isNsfw = (explicitNsfwBool == true) || levelIsNsfw
        return normalizedLevel to isNsfw
    }

    private fun normalizeNsfwLevel(elem: JsonElement?): String {
        if (elem == null || elem is JsonNull) return ""
        val prim = elem as? JsonPrimitive ?: return ""
        val intVal = prim.intOrNull
        if (intVal != null) {
            return mapIntNsfwLevel(intVal)
        }
        val strVal = prim.contentOrNull?.trim().orEmpty()
        if (strVal.isEmpty()) return ""
        strVal.toIntOrNull()?.let { return mapIntNsfwLevel(it) }
        return normalizeNsfwLevelString(strVal)
    }

    private fun mapIntNsfwLevel(level: Int): String = when {
        level <= 0 -> "None"
        level == 1 -> "PG"
        level in 2..3 -> "PG13"
        level in 4..7 -> "R"
        level in 8..15 -> "X"
        else -> "XXX"
    }

    private fun normalizeNsfwLevelString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return when (trimmed.lowercase().replace("-", "").replace("_", "")) {
            "none" -> "None"
            "pg" -> "PG"
            "pg13" -> "PG13"
            "soft" -> "Soft"
            "mature" -> "Mature"
            "r" -> "R"
            "x" -> "X"
            "xxx" -> "XXX"
            "blocked" -> "XXX"
            else -> trimmed
        }
    }

    private fun parsePaginationMetadata(metadataObj: JsonObject?): Pair<String?, String?> {
        if (metadataObj == null) return null to null
        val nextPageUrl = metadataObj.stringField("nextPage").takeIf { it.isNotEmpty() }
        val directCursor = metadataObj.rawPrimitiveField("nextCursor")
            .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        val resolvedCursor = directCursor
            ?: nextPageUrl?.toHttpUrlOrNull()?.queryParameter("cursor")?.takeIf { it.isNotBlank() }
        return resolvedCursor to nextPageUrl
    }

    // -------------------------------------------------------------------------
    // ZIP & HTTP Helpers
    // -------------------------------------------------------------------------

    private fun isZipArchive(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    private fun extractFirstJsonFromZip(bytes: ByteArray): String? {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            val buffer = ByteArray(IO_BUFFER_SIZE)
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true)) {
                    val baos = java.io.ByteArrayOutputStream()
                    var totalBytes = 0L
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_WORKFLOW_ZIP_ENTRY_BYTES) {
                            throw AppError.ParseError("工作流压缩包解压体积超过 10 MB 上限，已拒绝解析以防内存溢出")
                        }
                        baos.write(buffer, 0, read)
                    }
                    val content = baos.toString(StandardCharsets.UTF_8.name())
                    if (content.isNotBlank()) return content
                }
                zis.closeEntry()
            }
        }
        return null
    }

    private suspend fun executeStringRequest(
        client: OkHttpClient,
        request: Request,
    ): String = withContext(Dispatchers.IO) {
        client.newCall(request).awaitResponse().use { response ->
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw UserErrorMapper.fromHttpStatus(response.code, bodyText)
            }
            bodyText
        }
    }

    private suspend fun executeOptionalStringRequest(
        client: OkHttpClient,
        request: Request,
    ): String? = withContext(Dispatchers.IO) {
        client.newCall(request).awaitResponse().use { response ->
            if (response.code == 404) {
                return@withContext null
            }
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw UserErrorMapper.fromHttpStatus(response.code, bodyText)
            }
            bodyText
        }
    }

    private suspend fun executeBytesRequest(
        client: OkHttpClient,
        request: Request,
        maxBytes: Long = MAX_MEDIA_DOWNLOAD_BYTES,
    ): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                val errBody = runCatching { response.body?.string() }.getOrNull()
                throw UserErrorMapper.fromHttpStatus(response.code, errBody)
            }
            val body = response.body ?: throw AppError.ParseError("下载的响应内容为空")
            val limitMb = (maxBytes / (1024L * 1024L)).coerceAtLeast(1L)
            val headerLength = response.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
            val contentLength = maxOf(body.contentLength(), headerLength)
            if (contentLength > maxBytes) {
                throw AppError.Unknown("文件体积超过 $limitMb MB 上限，已中止下载以防内存溢出")
            }
            val baos = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(IO_BUFFER_SIZE)
            var totalBytes = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    totalBytes += read
                    if (totalBytes > maxBytes) {
                        throw AppError.Unknown("文件体积超过 $limitMb MB 上限，已中止下载以防内存溢出")
                    }
                    baos.write(buffer, 0, read)
                }
            }
            baos.toByteArray()
        }
    }

    private fun parseJsonObject(rawBody: String, label: String): JsonObject {
        val elem = try {
            json.parseToJsonElement(rawBody)
        } catch (e: Exception) {
            throw AppError.ParseError(
                details = "$label JSON 解析失败：${e.message?.take(120).orEmpty()}",
                cause = e,
            )
        }
        return elem as? JsonObject
            ?: throw AppError.ParseError("$label 不是合法的 JSON 对象")
    }

    private suspend inline fun <T> runNetworkCatching(crossinline block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(UserErrorMapper.fromThrowable(t))
        }

    private fun JsonObject.stringField(key: String): String {
        val elem = this[key] ?: return ""
        if (elem is JsonNull) return ""
        return (elem as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    }

    private fun JsonObject.rawPrimitiveField(key: String): String {
        val elem = this[key] ?: return ""
        if (elem is JsonNull) return ""
        return (elem as? JsonPrimitive)?.content?.trim().orEmpty()
    }

    private fun JsonObject.intField(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { prim ->
            prim.intOrNull ?: prim.doubleOrNull?.toInt() ?: prim.contentOrNull?.trim()?.toIntOrNull()
        }

    private fun JsonObject.doubleField(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { prim ->
            prim.doubleOrNull ?: prim.contentOrNull?.trim()?.toDoubleOrNull()
        }

    private fun JsonObject.booleanField(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.booleanOrNull

    companion object {
        const val MAX_WORKFLOW_ZIP_ENTRY_BYTES: Long = 10L * 1024L * 1024L
        const val MAX_WORKFLOW_DOWNLOAD_BYTES: Long = 20L * 1024L * 1024L
        const val MAX_MEDIA_DOWNLOAD_BYTES: Long = 50L * 1024L * 1024L
        private const val IO_BUFFER_SIZE: Int = 16 * 1024
        private val NSFW_LEVEL_NAMES = setOf("R", "X", "XXX", "Soft", "Mature")
    }
}
