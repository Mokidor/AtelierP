package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyOutputImageRef
import com.mokidor.atelierp.domain.model.ComfyPromptSubmitResult
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ConnectionProbeResult
import com.mokidor.atelierp.domain.model.GpuDeviceInfo
import com.mokidor.atelierp.domain.model.QueueStatus
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerResources
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.SystemStats
import com.mokidor.atelierp.domain.model.UploadedImageRef
import com.mokidor.atelierp.domain.model.UserErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * HTTP API client for arbitrary user-configured ComfyUI servers (HTTP & HTTPS).
 *
 * All errors are mapped through [UserErrorMapper] into Chinese user-friendly [AppError] instances.
 * Contains zero hardcoded domains, URLs, or credentials, and never logs auth headers.
 */
class ComfyUiApiClient(
    private val baseClient: OkHttpClient = AtelierHttpClientFactory.sharedBaseClient,
    private val longRunningClient: OkHttpClient = AtelierHttpClientFactory.createLongRunningClient(baseClient),
    private val probeClient: OkHttpClient = AtelierHttpClientFactory.createProbeClient(baseClient),
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun testConnectionAndProbe(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<ConnectionProbeResult> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val startNs = System.nanoTime()
        val statsBody = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/api/system_stats", server, secret),
        )
        val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        val systemStats = parseSystemStats(statsBody)

        val capabilities = coroutineScope {
            val modelsDeferred = async { probeModelsEndpoint(baseUrl, server, secret) }
            val objectInfoDeferred = async { probeEndpointOk("$baseUrl/api/object_info/KSampler", server, secret) }
            val userdataDeferred = async { probeEndpointOk("$baseUrl/api/userdata?dir=workflows", server, secret) }
            val colabDeferred = async { probeColabDownloader(baseUrl, server, secret) }

            val (supportsColab, colabDirs) = colabDeferred.await()
            ServerCapabilities(
                supportsModelsEndpoint = modelsDeferred.await(),
                supportsObjectInfo = objectInfoDeferred.await(),
                supportsUserdata = userdataDeferred.await(),
                supportsColabDownloader = supportsColab,
                colabDownloadDirs = colabDirs,
            )
        }

        ConnectionProbeResult(
            systemStats = systemStats,
            capabilities = capabilities,
            latencyMs = latencyMs,
        )
    }

    suspend fun fetchSystemStats(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<SystemStats> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val body = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/api/system_stats", server, secret),
        )
        parseSystemStats(body)
    }

    suspend fun fetchQueueStatus(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<QueueStatus> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val body = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/api/queue", server, secret),
        )
        parseQueueStatus(body)
    }

    suspend fun fetchResources(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<ServerResources> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)

        coroutineScope {
            val kSamplerInfoDeferred = async {
                fetchOptionalJsonObject("$baseUrl/api/object_info/KSampler", server, secret)
            }
            val clipLoaderInfoDeferred = async {
                fetchOptionalJsonObject("$baseUrl/api/object_info/CLIPLoader", server, secret)
            }
            val diffusionDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "diffusion_models",
                    fallbackNodeClass = "UNETLoader",
                    fallbackInputKey = "unet_name",
                    server = server,
                    secret = secret,
                )
            }
            val checkpointsDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "checkpoints",
                    fallbackNodeClass = "CheckpointLoaderSimple",
                    fallbackInputKey = "ckpt_name",
                    server = server,
                    secret = secret,
                )
            }
            val textEncodersDeferred = async {
                fetchOptionalModelList("$baseUrl/api/models/text_encoders", server, secret)
            }
            val clipsDeferred = async {
                fetchOptionalModelList("$baseUrl/api/models/clip", server, secret)
            }
            val vaesDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "vae",
                    fallbackNodeClass = "VAELoader",
                    fallbackInputKey = "vae_name",
                    server = server,
                    secret = secret,
                )
            }
            val lorasDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "loras",
                    fallbackNodeClass = "LoraLoader",
                    fallbackInputKey = "lora_name",
                    server = server,
                    secret = secret,
                )
            }
            val controlnetsDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "controlnet",
                    fallbackNodeClass = "ControlNetLoader",
                    fallbackInputKey = "control_net_name",
                    server = server,
                    secret = secret,
                    fallbackWhenEmpty = true,
                )
            }
            val upscaleModelsDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "upscale_models",
                    fallbackNodeClass = "UpscaleModelLoader",
                    fallbackInputKey = "model_name",
                    server = server,
                    secret = secret,
                    fallbackWhenEmpty = true,
                )
            }
            val clipVisionsDeferred = async {
                fetchModelListWithFallback(
                    baseUrl = baseUrl,
                    modelFolder = "clip_vision",
                    fallbackNodeClass = "CLIPVisionLoader",
                    fallbackInputKey = "clip_name",
                    server = server,
                    secret = secret,
                    fallbackWhenEmpty = true,
                )
            }
            val embeddingsDeferred = async {
                fetchOptionalModelList("$baseUrl/api/models/embeddings", server, secret)
            }

            val kSamplerOutcome = kSamplerInfoDeferred.await()
            val clipLoaderOutcome = clipLoaderInfoDeferred.await()
            val diffusionOutcome = diffusionDeferred.await()
            val checkpointsOutcome = checkpointsDeferred.await()
            val textEncodersOutcome = textEncodersDeferred.await()
            val clipsOutcome = clipsDeferred.await()
            val vaesOutcome = vaesDeferred.await()
            val lorasOutcome = lorasDeferred.await()
            val controlnetsOutcome = controlnetsDeferred.await()
            val upscaleModelsOutcome = upscaleModelsDeferred.await()
            val clipVisionsOutcome = clipVisionsDeferred.await()
            val embeddingsOutcome = embeddingsDeferred.await()

            val allOutcomes = listOf(
                kSamplerOutcome,
                clipLoaderOutcome,
                diffusionOutcome,
                checkpointsOutcome,
                textEncodersOutcome,
                clipsOutcome,
                vaesOutcome,
                lorasOutcome,
                controlnetsOutcome,
                upscaleModelsOutcome,
                clipVisionsOutcome,
                embeddingsOutcome,
            )

            // Propagate ANY auth error immediately (even if an earlier endpoint returned 404).
            allOutcomes
                .mapNotNull { it.error }
                .firstOrNull { it is AppError.Unauthorized401 || it is AppError.Forbidden403 }
                ?.let { throw it }

            val anySucceeded = allOutcomes.any { it.succeeded }
            if (!anySucceeded) {
                val fatal = allOutcomes.firstNotNullOfOrNull { it.error }
                if (fatal != null) throw fatal
            }

            val kSamplerObj = kSamplerOutcome.value
            val clipLoaderObj = clipLoaderOutcome.value

            val fallbackClipNames = clipLoaderObj
                ?.let { extractObjectInfoEnum(it, "CLIPLoader", "clip_name") }
                .orEmpty()

            val textEncoders = textEncodersOutcome.value.takeIf { it.isNotEmpty() }
                ?: if (!textEncodersOutcome.succeeded) fallbackClipNames else emptyList()
            val clips = clipsOutcome.value.takeIf { it.isNotEmpty() }
                ?: if (!clipsOutcome.succeeded) fallbackClipNames else emptyList()

            val samplers = kSamplerObj
                ?.let { extractObjectInfoEnum(it, "KSampler", "sampler_name") }
                .orEmpty()
            val schedulers = kSamplerObj
                ?.let { extractObjectInfoEnum(it, "KSampler", "scheduler") }
                .orEmpty()
            val clipTypes = clipLoaderObj
                ?.let { extractObjectInfoEnum(it, "CLIPLoader", "type") }
                .orEmpty()

            ServerResources(
                diffusionModels = diffusionOutcome.value,
                checkpoints = checkpointsOutcome.value,
                textEncoders = textEncoders,
                clips = clips,
                vaes = vaesOutcome.value,
                loras = lorasOutcome.value,
                samplers = samplers,
                schedulers = schedulers,
                clipTypes = clipTypes,
                controlnets = controlnetsOutcome.value,
                upscaleModels = upscaleModelsOutcome.value,
                clipVisions = clipVisionsOutcome.value,
                embeddings = embeddingsOutcome.value,
            )
        }
    }

    suspend fun uploadImage(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        imageBytes: ByteArray,
        filename: String,
        overwrite: Boolean = true,
    ): Result<UploadedImageRef> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val safeFilename = filename.trim().ifBlank { "upload.png" }
        val mediaType = guessImageMediaType(safeFilename)

        val multipartBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                name = "image",
                filename = safeFilename,
                body = imageBytes.toRequestBody(mediaType),
            )
            .addFormDataPart("type", "input")
            .addFormDataPart("overwrite", if (overwrite) "true" else "false")
            .build()

        val request = buildBaseRequest("$baseUrl/api/upload/image", server, secret)
            .post(multipartBody)
            .build()

        val responseText = executeStringRequest(longRunningClient, request)
        val obj = parseJsonObject(responseText, "上传图像响应")
        val name = obj.stringField("name")
        if (name.isBlank()) {
            throw AppError.ParseError("上传图像响应缺少 name 字段")
        }
        UploadedImageRef(
            name = name,
            subfolder = obj.stringField("subfolder"),
            type = obj.stringField("type").ifBlank { "input" },
        )
    }

    suspend fun submitPrompt(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        promptJson: String,
        clientId: String,
    ): Result<ComfyPromptSubmitResult> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val promptObj = try {
            json.parseToJsonElement(promptJson) as? JsonObject
        } catch (e: Exception) {
            throw AppError.InvalidWorkflowJson(
                details = e.message?.take(160).orEmpty(),
                cause = e,
            )
        } ?: throw AppError.InvalidWorkflowJson(details = "工作流根节点必须为 JSON 对象")

        val payload = buildJsonObject {
            put("prompt", promptObj)
            put("client_id", clientId)
        }.toString()

        val request = buildBaseRequest("$baseUrl/api/prompt", server, secret)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val responseText = executeStringRequest(baseClient, request)
        val obj = parseJsonObject(responseText, "提交任务响应")
        val promptId = obj.stringField("prompt_id")
        if (promptId.isBlank()) {
            val nodeErrors = obj["node_errors"] as? JsonObject
            if (nodeErrors != null && nodeErrors.isNotEmpty()) {
                throw UserErrorMapper.fromHttpStatus(400, responseText)
            }
            throw AppError.ParseError("提交成功但服务端未返回 prompt_id")
        }
        ComfyPromptSubmitResult(
            promptId = promptId,
            number = obj.intField("number") ?: 0,
        )
    }

    suspend fun fetchHistoryImages(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        promptId: String,
    ): Result<List<ComfyOutputImageRef>> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val encodedPromptId = encodePathSegment(promptId.trim())
        val responseText = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/api/history/$encodedPromptId", server, secret),
        )
        parseHistoryImages(responseText, promptId.trim())
    }

    suspend fun downloadImageBytes(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        imageRef: ComfyOutputImageRef,
    ): Result<ByteArray> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val viewUrl = "$baseUrl/api/view".toHttpUrl().newBuilder()
            .addQueryParameter("filename", imageRef.filename)
            .addQueryParameter("subfolder", imageRef.subfolder)
            .addQueryParameter("type", imageRef.type.ifBlank { "output" })
            .build()

        val request = buildBaseRequest(viewUrl.toString(), server, secret)
            .header("Accept", "image/*, */*;q=0.8")
            .get()
            .build()

        executeBytesRequest(longRunningClient, request)
    }

    suspend fun interrupt(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        promptId: String? = null,
    ): Result<Unit> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val cleanPromptId = promptId?.trim().orEmpty()
        val payload = if (cleanPromptId.isNotEmpty()) {
            buildJsonObject {
                put("prompt_id", cleanPromptId)
            }.toString()
        } else {
            "{}"
        }
        val request = buildBaseRequest("$baseUrl/api/interrupt", server, secret)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeStringRequest(baseClient, request)
        Unit
    }

    suspend fun deleteQueuedPrompt(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        promptId: String,
    ): Result<Unit> = runNetworkCatching {
        val cleanId = promptId.trim()
        if (cleanId.isEmpty()) return@runNetworkCatching Unit
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val payload = buildJsonObject {
            put("delete", JsonArray(listOf(JsonPrimitive(cleanId))))
        }.toString()
        val request = buildBaseRequest("$baseUrl/api/queue", server, secret)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeStringRequest(baseClient, request)
        Unit
    }

    suspend fun isHistoryCompletedSuccessfully(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        promptId: String,
    ): Result<Boolean> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val cleanId = promptId.trim()
        if (cleanId.isEmpty()) return@runNetworkCatching false
        val encodedPromptId = encodePathSegment(cleanId)
        val responseText = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/api/history/$encodedPromptId", server, secret),
        )
        parseHistoryCompletedSuccess(responseText, cleanId)
    }

    suspend fun freeVram(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        unloadModels: Boolean = true,
        freeMemory: Boolean = true,
    ): Result<Unit> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val payload = buildJsonObject {
            put("unload_models", unloadModels)
            put("free_memory", freeMemory)
        }.toString()
        val request = buildBaseRequest("$baseUrl/api/free", server, secret)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        executeStringRequest(baseClient, request)
        Unit
    }

    suspend fun uploadWorkflowToUserdata(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        filename: String,
        contentJson: String,
    ): Result<Unit> = uploadWorkflowToUserdataWithOverwrite(
        server = server,
        secret = secret,
        fileName = filename,
        workflowJson = contentJson,
        overwrite = true,
    ).map { Unit }

    suspend fun listRemoteWorkflows(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<List<ComfyRemoteWorkflowInfo>> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val body = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/api/userdata?dir=workflows&full_info=true", server, secret),
        )
        parseRemoteWorkflows(body)
    }

    suspend fun uploadWorkflowToUserdataWithOverwrite(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        fileName: String,
        workflowJson: String,
        overwrite: Boolean = false,
    ): Result<String> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val normalizedName = normalizeWorkflowFilename(fileName)
        val encodedName = encodePathSegment(normalizedName)
        val url = "$baseUrl/api/userdata/workflows%2F$encodedName?overwrite=$overwrite"

        val request = buildBaseRequest(url, server, secret)
            .post(workflowJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        withContext(Dispatchers.IO) {
            longRunningClient.newCall(request).awaitResponse().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (response.code == 409) {
                    throw AppError.HttpError(
                        statusCode = 409,
                        rawBody = bodyText,
                        userMessage = "远程工作流文件已存在（HTTP 409）：$normalizedName，请确认是否覆盖或改名上传。",
                    )
                }
                if (!response.isSuccessful) {
                    throw UserErrorMapper.fromHttpStatus(response.code, bodyText)
                }
            }
        }
        normalizedName
    }

    suspend fun deleteRemoteWorkflow(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        fileName: String,
    ): Result<Unit> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val normalizedName = normalizeWorkflowFilename(fileName)
        val encodedName = encodePathSegment(normalizedName)
        val url = "$baseUrl/api/userdata/workflows%2F$encodedName"

        val request = buildBaseRequest(url, server, secret)
            .delete()
            .build()

        executeStringRequest(baseClient, request)
        Unit
    }

    suspend fun listColabDownloaderDirs(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<List<String>> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val body = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/colab_downloader/dirs", server, secret),
        )
        parseColabDownloaderDirs(body)
    }

    suspend fun submitRemoteDownload(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        url: String,
        targetDir: String,
        filename: String? = null,
    ): Result<RemoteDownloadTask> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val trimmedTargetDir = targetDir.trim()
        val trimmedFilename = filename?.trim().orEmpty()
        val payload = buildJsonObject {
            put("url", url.trim())
            put("subdir", trimmedTargetDir)
            put("dir", trimmedTargetDir)
            put("target_dir", trimmedTargetDir)
            if (trimmedFilename.isNotEmpty()) {
                put("filename", trimmedFilename)
            }
        }.toString()

        val request = buildBaseRequest("$baseUrl/colab_downloader/download", server, secret)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val responseText = executeStringRequest(baseClient, request)
        parseSingleDownloadTask(
            rawBody = responseText,
            fallbackUrl = url.trim(),
            fallbackDir = trimmedTargetDir,
            fallbackFilename = trimmedFilename,
        )
    }

    suspend fun listRemoteDownloadTasks(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<List<RemoteDownloadTask>> = runNetworkCatching {
        val baseUrl = AtelierHttpClientFactory.normalizeBaseUrl(server.baseUrl)
        val responseText = executeStringRequest(
            client = baseClient,
            request = buildGetRequest("$baseUrl/colab_downloader/tasks", server, secret),
        )
        parseDownloadTasksList(responseText)
    }

    // -------------------------------------------------------------------------
    // Capability probing helpers (short timeout, strictly non-fatal)
    // -------------------------------------------------------------------------

    private suspend fun probeModelsEndpoint(
        baseUrl: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Boolean {
        if (probeEndpointOk("$baseUrl/api/models/checkpoints", server, secret)) return true
        return probeEndpointOk("$baseUrl/api/models", server, secret)
    }

    private suspend fun probeEndpointOk(
        url: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Boolean = try {
        withContext(Dispatchers.IO) {
            val request = buildGetRequest(url, server, secret)
            probeClient.newCall(request).awaitResponse().use { response ->
                response.isSuccessful
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        false
    }

    private suspend fun probeColabDownloader(
        baseUrl: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Pair<Boolean, List<String>> = try {
        withContext(Dispatchers.IO) {
            val request = buildGetRequest("$baseUrl/colab_downloader/dirs", server, secret)
            probeClient.newCall(request).awaitResponse().use { response ->
                if (!response.isSuccessful) {
                    false to emptyList()
                } else {
                    val body = response.body?.string().orEmpty()
                    val dirs = runCatching { parseColabDownloaderDirs(body) }.getOrDefault(emptyList())
                    true to dirs
                }
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        false to emptyList()
    }

    // -------------------------------------------------------------------------
    // Resource fetching helpers
    // -------------------------------------------------------------------------

    private data class OptionalOutcome<T>(
        val value: T,
        val succeeded: Boolean,
        val error: AppError? = null,
    )

    private suspend fun fetchModelListWithFallback(
        baseUrl: String,
        modelFolder: String,
        fallbackNodeClass: String,
        fallbackInputKey: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
        fallbackWhenEmpty: Boolean = false,
    ): OptionalOutcome<List<String>> {
        val primary = fetchOptionalModelList("$baseUrl/api/models/$modelFolder", server, secret)
        if (primary.succeeded && (!fallbackWhenEmpty || primary.value.isNotEmpty())) {
            return primary
        }

        val err = primary.error
        if (err is AppError.Unauthorized401 || err is AppError.Forbidden403) {
            return primary
        }

        // Fallback to /api/object_info/{Loader} when /api/models/* fails or returns empty
        val fallbackObj = fetchOptionalJsonObject(
            url = "$baseUrl/api/object_info/$fallbackNodeClass",
            server = server,
            secret = secret,
        )
        if (fallbackObj.error is AppError.Unauthorized401 || fallbackObj.error is AppError.Forbidden403) {
            return OptionalOutcome(value = emptyList(), succeeded = false, error = fallbackObj.error)
        }
        return if (fallbackObj.succeeded && fallbackObj.value != null) {
            val names = extractObjectInfoEnum(fallbackObj.value, fallbackNodeClass, fallbackInputKey)
            OptionalOutcome(value = names, succeeded = true)
        } else if (primary.succeeded) {
            primary
        } else {
            OptionalOutcome(
                value = emptyList(),
                succeeded = false,
                error = fallbackObj.error ?: primary.error,
            )
        }
    }

    private suspend fun fetchOptionalModelList(
        url: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): OptionalOutcome<List<String>> = try {
        val text = executeStringRequest(baseClient, buildGetRequest(url, server, secret))
        val parsed = parseStringListResponse(text)
        OptionalOutcome(value = parsed, succeeded = true)
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        OptionalOutcome(value = emptyList(), succeeded = false, error = UserErrorMapper.fromThrowable(t))
    }

    private suspend fun fetchOptionalJsonObject(
        url: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): OptionalOutcome<JsonObject?> = try {
        val text = executeStringRequest(baseClient, buildGetRequest(url, server, secret))
        val obj = parseJsonObject(text, "节点定义")
        OptionalOutcome(value = obj, succeeded = true)
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        OptionalOutcome(value = null, succeeded = false, error = UserErrorMapper.fromThrowable(t))
    }

    // -------------------------------------------------------------------------
    // JSON Parsers
    // -------------------------------------------------------------------------

    private fun parseSystemStats(rawBody: String): SystemStats {
        val root = parseJsonObject(rawBody, "系统状态")
        val systemObj = root["system"] as? JsonObject
        val devicesArr = root["devices"] as? JsonArray

        val devices = devicesArr?.mapNotNull { elem ->
            val dev = elem as? JsonObject ?: return@mapNotNull null
            GpuDeviceInfo(
                name = dev.stringField("name").ifBlank { "Unknown Device" },
                type = dev.stringField("type"),
                vramTotal = dev.longField("vram_total") ?: 0L,
                vramFree = dev.longField("vram_free") ?: 0L,
                torchVramTotal = dev.longField("torch_vram_total") ?: 0L,
                torchVramFree = dev.longField("torch_vram_free") ?: 0L,
            )
        }.orEmpty()

        return SystemStats(
            os = systemObj?.stringField("os").orEmpty(),
            comfyuiVersion = systemObj?.stringField("comfyui_version")
                ?.ifBlank { systemObj.stringField("version") }
                .orEmpty(),
            pythonVersion = systemObj?.stringField("python_version").orEmpty(),
            devices = devices,
        )
    }

    private fun parseQueueStatus(rawBody: String): QueueStatus {
        val root = parseJsonObject(rawBody, "队列状态")
        val runningArr = root["queue_running"] as? JsonArray
        val pendingArr = root["queue_pending"] as? JsonArray

        val runningIds = extractQueuePromptIds(runningArr)
        val pendingIds = extractQueuePromptIds(pendingArr)

        return QueueStatus(
            runningCount = runningArr?.size ?: 0,
            pendingCount = pendingArr?.size ?: 0,
            runningPromptIds = runningIds,
            pendingPromptIds = pendingIds,
        )
    }

    private fun extractQueuePromptIds(array: JsonArray?): List<String> {
        if (array == null) return emptyList()
        return array.mapNotNull { entry ->
            when (entry) {
                is JsonArray -> (entry.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonObject -> entry.stringField("prompt_id").takeIf { it.isNotEmpty() }
                is JsonPrimitive -> entry.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
    }

    private fun parseStringListResponse(rawBody: String): List<String> {
        val element = parseJsonElement(rawBody, "模型列表")
        return when (element) {
            is JsonArray -> element.mapNotNull { item ->
                when (item) {
                    is JsonPrimitive -> item.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    is JsonObject -> item.stringField("name").ifBlank { item.stringField("path") }
                        .takeIf { it.isNotEmpty() }
                    else -> null
                }
            }.distinct()
            is JsonObject -> {
                val arr = (element["models"] ?: element["items"] ?: element["data"]) as? JsonArray
                arr?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    ?.distinct()
                    .orEmpty()
            }
            else -> emptyList()
        }
    }

    /**
     * Extracts string enum options from ComfyUI `/api/object_info/{NodeClass}` responses,
     * supporting both classic nested-array and V3 COMBO `options` schemas.
     */
    internal fun extractObjectInfoEnum(
        root: JsonObject,
        nodeClass: String,
        inputKey: String,
    ): List<String> {
        val nodeObj = (root[nodeClass] as? JsonObject)
            ?: root.values.firstOrNull { it is JsonObject } as? JsonObject
            ?: return emptyList()
        val inputObj = nodeObj["input"] as? JsonObject ?: return emptyList()
        val requiredObj = inputObj["required"] as? JsonObject
        val optionalObj = inputObj["optional"] as? JsonObject

        val fieldSpec = (requiredObj?.get(inputKey) ?: optionalObj?.get(inputKey)) as? JsonArray
            ?: return emptyList()

        val firstElem = fieldSpec.getOrNull(0)
        // Classic schema: [["euler", "dpmpp_2m"], {...}]
        if (firstElem is JsonArray) {
            return firstElem.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .distinct()
        }

        // ComfyUI V3 COMBO schema: ["COMBO", {"options": ["euler", "dpmpp_2m"]}]
        val secondElem = fieldSpec.getOrNull(1) as? JsonObject
        val optionsArr = secondElem?.get("options") as? JsonArray
        if (optionsArr != null) {
            return optionsArr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .distinct()
        }

        return emptyList()
    }

    private fun parseHistoryImages(rawBody: String, promptId: String): List<ComfyOutputImageRef> {
        val root = parseJsonObject(rawBody, "生成历史")
        if (root.isEmpty()) return emptyList()

        val entry = (root[promptId] as? JsonObject)
            ?: (if (root.size == 1) root.values.firstOrNull() as? JsonObject else null)
            ?: return emptyList()

        val outputsObj = entry["outputs"] as? JsonObject
        val results = LinkedHashSet<ComfyOutputImageRef>()
        if (outputsObj != null) {
            for ((_, nodeOutputElem) in outputsObj) {
                val nodeOutput = nodeOutputElem as? JsonObject ?: continue
                for (arrayKey in listOf("images", "gifs")) {
                    val mediaArr = nodeOutput[arrayKey] as? JsonArray ?: continue
                    for (imgElem in mediaArr) {
                        val imgObj = imgElem as? JsonObject ?: continue
                        val filename = imgObj.stringField("filename")
                        if (filename.isBlank()) continue
                        results.add(
                            ComfyOutputImageRef(
                                filename = filename,
                                subfolder = imgObj.stringField("subfolder"),
                                type = imgObj.stringField("type").ifBlank { "output" },
                            ),
                        )
                    }
                }
            }
        }

        if (results.isEmpty()) {
            val statusObj = entry["status"] as? JsonObject
            val statusStr = statusObj?.stringField("status_str").orEmpty()
            if (statusStr.equals("error", ignoreCase = true)) {
                val errDetail = extractHistoryExecutionError(statusObj)
                throw AppError.Unknown(
                    userMessage = if (errDetail.isNotBlank()) {
                        "ComfyUI 执行出错：$errDetail"
                    } else {
                        "ComfyUI 执行出错，未生成有效图像。"
                    },
                )
            }
        }

        return results.toList()
    }

    private fun parseHistoryCompletedSuccess(rawBody: String, promptId: String): Boolean {
        val root = runCatching { parseJsonObject(rawBody, "生成历史") }.getOrNull() ?: return false
        if (root.isEmpty()) return false
        val entry = (root[promptId] as? JsonObject)
            ?: (if (root.size == 1) root.values.firstOrNull() as? JsonObject else null)
            ?: return false
        val statusObj = entry["status"] as? JsonObject ?: return false
        val statusStr = statusObj.stringField("status_str")
        if (statusStr.equals("success", ignoreCase = true)) return true
        val completed = statusObj.booleanField("completed") == true
        return completed && !statusStr.equals("error", ignoreCase = true)
    }

    private fun extractHistoryExecutionError(statusObj: JsonObject?): String {
        val messages = statusObj?.get("messages") as? JsonArray ?: return ""
        for (msg in messages) {
            val pair = msg as? JsonArray ?: continue
            val eventType = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (eventType == "execution_error") {
                val detailObj = pair.getOrNull(1) as? JsonObject ?: continue
                val nodeType = detailObj.stringField("node_type")
                val nodeId = detailObj.stringField("node_id")
                val exMsg = detailObj.stringField("exception_message")
                val prefix = listOf(
                    nodeId.takeIf { it.isNotBlank() }?.let { "节点 #$it" },
                    nodeType.takeIf { it.isNotBlank() },
                ).filterNotNull().joinToString(" ")
                return listOf(prefix, exMsg).filter { it.isNotBlank() }.joinToString(" — ")
            }
        }
        return ""
    }

    internal fun parseColabDownloaderDirs(rawBody: String): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyList()
        val element = parseJsonElement(trimmed, "远程下载目录")
        return extractDirNames(element).distinct()
    }

    private fun extractDirNames(element: JsonElement): List<String> = when (element) {
        is JsonArray -> element.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonObject -> item.stringField("name")
                    .ifBlank { item.stringField("dir") }
                    .ifBlank { item.stringField("key") }
                    .ifBlank { item.stringField("path") }
                    .takeIf { it.isNotEmpty() }
                else -> null
            }
        }
        is JsonObject -> {
            val nested = element["dirs"]
                ?: element["directories"]
                ?: element["folders"]
                ?: element["data"]
                ?: element["items"]
            when (nested) {
                is JsonArray -> extractDirNames(nested)
                is JsonObject -> nested.keys.map { it.trim() }.filter { it.isNotEmpty() }
                else -> element.keys.map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        else -> emptyList()
    }

    private fun parseSingleDownloadTask(
        rawBody: String,
        fallbackUrl: String,
        fallbackDir: String,
        fallbackFilename: String,
    ): RemoteDownloadTask {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) {
            return RemoteDownloadTask(
                id = "",
                url = fallbackUrl,
                targetDir = fallbackDir,
                filename = fallbackFilename,
                status = "queued",
            )
        }
        val root = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
        val taskObj = (root?.get("task") as? JsonObject) ?: root
        if (taskObj == null) {
            return RemoteDownloadTask(
                id = "",
                url = fallbackUrl,
                targetDir = fallbackDir,
                filename = fallbackFilename,
                status = "queued",
            )
        }
        return parseTaskObject(
            obj = taskObj,
            fallbackId = "",
            fallbackUrl = fallbackUrl,
            fallbackDir = fallbackDir,
            fallbackFilename = fallbackFilename,
        )
    }

    private fun parseDownloadTasksList(rawBody: String): List<RemoteDownloadTask> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyList()
        val element = parseJsonElement(trimmed, "远程下载任务")
        return when (element) {
            is JsonArray -> element.mapNotNull { item ->
                (item as? JsonObject)?.let { parseTaskObject(it) }
            }
            is JsonObject -> {
                val nested = element["tasks"] ?: element["items"] ?: element["data"]
                when (nested) {
                    is JsonArray -> nested.mapNotNull { item ->
                        (item as? JsonObject)?.let { parseTaskObject(it) }
                    }
                    is JsonObject -> nested.entries.mapNotNull { (key, value) ->
                        (value as? JsonObject)?.let { parseTaskObject(it, fallbackId = key) }
                    }
                    else -> {
                        // Treat top-level map of taskId -> taskObject if values are JsonObjects
                        element.entries.mapNotNull { (key, value) ->
                            (value as? JsonObject)?.let { parseTaskObject(it, fallbackId = key) }
                        }
                    }
                }
            }
            else -> emptyList()
        }
    }

    private fun parseTaskObject(
        obj: JsonObject,
        fallbackId: String = "",
        fallbackUrl: String = "",
        fallbackDir: String = "",
        fallbackFilename: String = "",
    ): RemoteDownloadTask {
        val status = obj.stringField("status")
            .ifBlank { obj.stringField("state") }
            .ifBlank { "queued" }

        val explicitProgress = obj.floatField("progress")
        val explicitPercent = obj.floatField("percent")
        val normalizedProgress = when {
            explicitProgress != null -> when {
                explicitProgress > 1f -> (explicitProgress / 100f).coerceIn(0f, 1f)
                explicitProgress < 0f -> 0f
                else -> explicitProgress
            }
            explicitPercent != null -> (explicitPercent / 100f).coerceIn(0f, 1f)
            else -> parseProgressFromStatus(status)
        }

        return RemoteDownloadTask(
            id = obj.stringField("id")
                .ifBlank { obj.stringField("task_id") }
                .ifBlank { fallbackId },
            url = obj.stringField("url").ifBlank { fallbackUrl },
            targetDir = obj.stringField("subdir")
                .ifBlank { obj.stringField("target_dir") }
                .ifBlank { obj.stringField("dir") }
                .ifBlank { obj.stringField("directory") }
                .ifBlank { fallbackDir },
            filename = obj.stringField("filename")
                .ifBlank { obj.stringField("name") }
                .ifBlank { fallbackFilename },
            status = status,
            progress = normalizedProgress,
            message = obj.stringField("message")
                .ifBlank { obj.stringField("error") }
                .ifBlank { obj.stringField("detail") },
        )
    }

    private fun parseProgressFromStatus(status: String): Float {
        val match = STATUS_PERCENT_REGEX.find(status)
        if (match != null) {
            val pct = match.groupValues[1].toDoubleOrNull()
            if (pct != null) {
                return (pct / 100.0).toFloat().coerceIn(0f, 1f)
            }
        }
        val lower = status.lowercase()
        if (lower.contains("下载完成") ||
            lower.contains("已存在") ||
            lower.contains("completed") ||
            lower.contains("done")
        ) {
            return 1f
        }
        return 0f
    }

    // -------------------------------------------------------------------------
    // HTTP Execution & Formatting Utilities
    // -------------------------------------------------------------------------

    private fun buildBaseRequest(
        url: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Request.Builder {
        val builder = Request.Builder().url(url)
        return AtelierHttpClientFactory.applyServerAuth(builder, server, secret)
    }

    private fun buildGetRequest(
        url: String,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Request = buildBaseRequest(url, server, secret).get().build()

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

    private suspend fun executeBytesRequest(
        client: OkHttpClient,
        request: Request,
    ): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) {
                val errBody = runCatching { response.body?.string() }.getOrNull()
                throw UserErrorMapper.fromHttpStatus(response.code, errBody)
            }
            response.body?.bytes()
                ?: throw AppError.ParseError("服务端返回的二进制响应体为空")
        }
    }

    private fun parseJsonElement(rawBody: String, label: String): JsonElement = try {
        json.parseToJsonElement(rawBody)
    } catch (e: Exception) {
        throw AppError.ParseError(
            details = "$label JSON 解析失败：${e.message?.take(120).orEmpty()}",
            cause = e,
        )
    }

    private fun parseJsonObject(rawBody: String, label: String): JsonObject {
        val elem = parseJsonElement(rawBody, label)
        return elem as? JsonObject
            ?: throw AppError.ParseError("$label 不是合法的 JSON 对象")
    }

    internal fun parseRemoteWorkflows(rawBody: String): List<ComfyRemoteWorkflowInfo> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyList()
        val element = parseJsonElement(trimmed, "远程工作流列表")
        val itemsArray = when (element) {
            is JsonArray -> element
            is JsonObject -> (element["files"] ?: element["items"] ?: element["workflows"] ?: element["data"]) as? JsonArray
            else -> null
        } ?: return emptyList()

        val seenPaths = LinkedHashSet<String>()
        val results = mutableListOf<ComfyRemoteWorkflowInfo>()

        for (item in itemsArray) {
            val parsed = when (item) {
                is JsonPrimitive -> {
                    val rawPath = item.contentOrNull?.trim().orEmpty()
                    buildRemoteWorkflowInfo(
                        rawPath = rawPath,
                        rawName = "",
                        sizeBytes = 0L,
                        modifiedAtEpochSec = null,
                    )
                }
                is JsonObject -> {
                    val itemType = item.stringField("type")
                    if (itemType.equals("directory", ignoreCase = true) ||
                        itemType.equals("dir", ignoreCase = true)
                    ) {
                        null
                    } else {
                        val rawPath = item.stringField("path").ifBlank { item.stringField("name") }
                        val rawName = item.stringField("name")
                        val sizeBytes = item.longField("size")
                            ?: item.longField("sizeBytes")
                            ?: item.longField("size_bytes")
                            ?: 0L
                        val modified = item.doubleField("modified")
                            ?: item.doubleField("modifiedAt")
                            ?: item.doubleField("mtime")
                        buildRemoteWorkflowInfo(
                            rawPath = rawPath,
                            rawName = rawName,
                            sizeBytes = sizeBytes.coerceAtLeast(0L),
                            modifiedAtEpochSec = modified,
                        )
                    }
                }
                else -> null
            } ?: continue

            if (seenPaths.add(parsed.path.lowercase())) {
                results.add(parsed)
            }
        }
        return results
    }

    private fun buildRemoteWorkflowInfo(
        rawPath: String,
        rawName: String,
        sizeBytes: Long,
        modifiedAtEpochSec: Double?,
    ): ComfyRemoteWorkflowInfo? {
        var cleanPath = rawPath.trim().replace('\\', '/').trimStart('/')
        if (cleanPath.startsWith("workflows/", ignoreCase = true)) {
            cleanPath = cleanPath.substring("workflows/".length)
        }
        if (cleanPath.isBlank() || !cleanPath.endsWith(".json", ignoreCase = true)) {
            return null
        }
        val cleanName = rawName.trim()
            .replace('\\', '/')
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() && it.endsWith(".json", ignoreCase = true) }
            ?: cleanPath.substringAfterLast('/')
        return ComfyRemoteWorkflowInfo(
            name = cleanName,
            path = cleanPath,
            sizeBytes = sizeBytes,
            modifiedAtEpochSec = modifiedAtEpochSec,
        )
    }

    private fun normalizeWorkflowFilename(rawName: String): String {
        var name = rawName.trim().replace('\\', '/').trimStart('/')
        if (name.startsWith("workflows/", ignoreCase = true)) {
            name = name.substring("workflows/".length)
        }
        if (name.isBlank()) {
            name = "workflow.json"
        }
        if (!name.endsWith(".json", ignoreCase = true)) {
            name = "$name.json"
        }
        return name
    }

    private fun encodePathSegment(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    private fun guessImageMediaType(filename: String): MediaType {
        val ext = filename.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg".toMediaType()
            "webp" -> "image/webp".toMediaType()
            "gif" -> "image/gif".toMediaType()
            "bmp" -> "image/bmp".toMediaType()
            else -> "image/png".toMediaType()
        }
    }

    private suspend inline fun <T> runNetworkCatching(crossinline block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(UserErrorMapper.fromThrowable(t))
        }

    private fun JsonObject.stringField(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.intField(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
            ?: (this[key] as? JsonPrimitive)?.doubleOrNull?.toInt()
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()

    private fun JsonObject.longField(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
            ?: (this[key] as? JsonPrimitive)?.doubleOrNull?.toLong()
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull()

    private fun JsonObject.doubleField(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()

    private fun JsonObject.floatField(key: String): Float? =
        (this[key] as? JsonPrimitive)?.floatOrNull
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull()

    @Suppress("unused")
    private fun JsonObject.booleanField(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    companion object {
        private val JSON_MEDIA_TYPE: MediaType = "application/json; charset=utf-8".toMediaType()
        private val STATUS_PERCENT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*%""")
    }
}
