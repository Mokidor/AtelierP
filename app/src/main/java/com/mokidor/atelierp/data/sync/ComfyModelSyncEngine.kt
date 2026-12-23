package com.mokidor.atelierp.data.sync

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mokidor.atelierp.domain.comfyui.ComfyDependencyComparator
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ModelSyncNotice
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerResources
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import com.mokidor.atelierp.domain.repository.DependencySyncGateway
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates ComfyUI workflow dependency extraction, 4-tier download URL resolution,
 * all-directory installation comparison, active download queue deduplication, WorkManager
 * background auto-sync on collect, and manual dependency download push.
 */
class ComfyModelSyncEngine(
    private val context: Context?,
    private val serverRepository: ServerRepository,
    private val comfyUiRepository: ComfyUiRepository,
    private val promptRepository: PromptRepository,
    private val discoverySiteRepository: DiscoverySiteRepository,
    private val dependencySettingsStore: DependencySettingsStore,
    private val urlResolver: ModelDownloadUrlResolver,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : DependencySyncGateway {

    private val _latestSyncNotice = MutableStateFlow<ModelSyncNotice?>(null)
    override val latestSyncNotice: StateFlow<ModelSyncNotice?> = _latestSyncNotice.asStateFlow()

    private val promptMutexes = ConcurrentHashMap<String, Mutex>()

    private fun promptMutex(promptId: String): Mutex =
        promptMutexes.computeIfAbsent(promptId) { Mutex() }

    override fun clearSyncNotice() {
        _latestSyncNotice.value = null
    }

    override suspend fun resolveMissingUrls(
        resources: List<PromptResource>,
        discoverySite: DiscoverySiteConfig?,
    ): List<PromptResource> {
        if (resources.isEmpty()) return emptyList()
        val effectiveSite = discoverySite
            ?: safeOrNull { discoverySiteRepository.observeActiveSite().firstOrNull() }
        return urlResolver.resolveAll(resources, effectiveSite)
    }

    override suspend fun inspectPromptDependencies(
        prompt: PromptEntry,
        server: ComfyServerConfig?,
    ): Result<ModelSyncSummary> {
        val mergedDeps = withContext(computeDispatcher) {
            extractMergedDependencies(prompt)
        }
        val targetServer = server
            ?: safeOrNull { serverRepository.observeActiveServer().firstOrNull() }

        if (targetServer == null) {
            val classified = ComfyDependencyComparator.classify(
                resources = mergedDeps,
                serverResources = ServerResources(),
            )
            return Result.success(classified.copy(skippedReason = MSG_NO_COMFY_SERVER))
        }

        val serverResourcesResult = try {
            comfyUiRepository.fetchResources(targetServer)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

        val serverResources = serverResourcesResult.getOrElse { err ->
            return Result.failure(UserErrorMapper.fromThrowable(err))
        }

        val activeTasks = fetchActiveDownloadTasksSafely(targetServer)
        val classified = ComfyDependencyComparator.classify(
            resources = mergedDeps,
            serverResources = serverResources,
            activeTasks = activeTasks,
        )

        val skippedReason = if (!targetServer.capabilities.supportsColabDownloader && classified.missingCount > 0) {
            MSG_NO_REMOTE_DOWNLOADER
        } else {
            null
        }
        return Result.success(classified.copy(skippedReason = skippedReason))
    }

    override suspend fun syncPromptDependencies(
        promptId: String,
        discoverySite: DiscoverySiteConfig?,
        forceTriggerDownloads: Boolean,
    ): ModelSyncSummary = syncPromptDependencies(
        promptId = promptId,
        discoverySite = discoverySite,
        forceTriggerDownloads = forceTriggerDownloads,
        autoTrigger = false,
    )

    suspend fun syncPromptDependencies(
        promptId: String,
        discoverySite: DiscoverySiteConfig? = null,
        forceTriggerDownloads: Boolean = true,
        autoTrigger: Boolean,
    ): ModelSyncSummary {
        val promptWithImages = try {
            promptRepository.getPromptWithImages(promptId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val summary = ModelSyncSummary(
                skippedReason = "读取提示词失败：${UserErrorMapper.toUserMessage(t)}",
            )
            publishNotice(promptId, summary, hasWorkflow = false)
            return summary
        }

        val prompt = promptWithImages?.prompt
        if (prompt == null) {
            val summary = ModelSyncSummary(skippedReason = "未找到对应的提示词条目")
            publishNotice(promptId, summary, hasWorkflow = false)
            return summary
        }

        val hasWorkflow = !prompt.workflowApiJson.isNullOrBlank() || !prompt.workflowUiJson.isNullOrBlank()
        val mergedDeps = withContext(computeDispatcher) {
            extractMergedDependencies(prompt)
        }
        if (mergedDeps.isEmpty()) {
            val emptySummary = ModelSyncSummary()
            if (forceTriggerDownloads) {
                publishNotice(promptId, emptySummary, hasWorkflow)
            }
            return emptySummary
        }

        val effectiveSite = discoverySite
            ?: safeOrNull { discoverySiteRepository.observeActiveSite().firstOrNull() }
        val settings = safeOrNull { dependencySettingsStore.settings.first() }
            ?: DependencySyncSettings()

        val resolvedDeps = try {
            urlResolver.resolveAll(mergedDeps, effectiveSite)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            mergedDeps
        }

        // Persist newly extracted dependencies & resolved download URLs under per-prompt mutex
        // so concurrent manual URL updates are never overwritten by stale background sync snapshots.
        val persistedDeps = promptMutex(prompt.id).withLock {
            val latestPrompt = safeOrNull { promptRepository.getPromptWithImages(prompt.id)?.prompt } ?: prompt
            val combined = if (latestPrompt.resources == prompt.resources) {
                resolvedDeps
            } else {
                overlayConcurrentResourceUpdates(
                    resolvedDeps = resolvedDeps,
                    latestResources = latestPrompt.resources,
                )
            }
            safeOrNull {
                promptRepository.updateWorkflowAndResources(
                    promptId = latestPrompt.id,
                    workflowApiJson = latestPrompt.workflowApiJson,
                    workflowUiJson = latestPrompt.workflowUiJson,
                    resources = combined,
                )
            }
            combined
        }

        val activeServer = safeOrNull { serverRepository.observeActiveServer().firstOrNull() }
        if (activeServer == null) {
            val summary = ModelSyncSummary(skippedReason = MSG_NO_COMFY_SERVER)
            publishNotice(promptId, summary, hasWorkflow)
            return summary
        }

        val resourcesResult = try {
            comfyUiRepository.fetchResources(activeServer)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

        val serverResources = resourcesResult.getOrElse { err ->
            val summary = ModelSyncSummary(
                skippedReason = "ComfyUI 离线或鉴权失败：${UserErrorMapper.toUserMessage(err)}",
            )
            publishNotice(promptId, summary, hasWorkflow)
            return summary
        }

        val activeTasks = fetchActiveDownloadTasksSafely(activeServer)
        val classified = ComfyDependencyComparator.classify(
            resources = persistedDeps,
            serverResources = serverResources,
            activeTasks = activeTasks,
        )

        if (!activeServer.capabilities.supportsColabDownloader) {
            val unsupportedSummary = ModelSyncSummary(
                alreadyInstalled = classified.alreadyInstalled,
                alreadyQueued = classified.alreadyQueued,
                triggered = emptyList(),
                unresolved = classified.unresolved,
                skippedReason = MSG_NO_REMOTE_DOWNLOADER,
                failedToTrigger = classified.triggered,
            )
            publishNotice(promptId, unsupportedSummary, hasWorkflow)
            return unsupportedSummary
        }

        if (!forceTriggerDownloads) {
            return classified
        }

        val succeededTriggered = mutableListOf<DependencyCheckItem>()
        val failedToTrigger = mutableListOf<DependencyCheckItem>()
        val skippedUntrustedAsUnresolved = mutableListOf<DependencyCheckItem>()
        var firstSubmitError: String? = null

        for (item in classified.triggered) {
            val url = item.resource.downloadUrl?.trim().orEmpty()
            if (url.isEmpty()) {
                failedToTrigger.add(item)
                continue
            }

            // P0 #1: Never auto-download untrusted embedded workflow URLs to untrusted hosts during background sync.
            if (autoTrigger &&
                item.resource.isUntrustedEmbeddedUrl &&
                !isTrustedDownloadHost(url, settings, effectiveSite)
            ) {
                skippedUntrustedAsUnresolved.add(
                    item.copy(status = DependencyInstallStatus.UNRESOLVED),
                )
                continue
            }

            // P0 #1: Strict subdir allowlist validation before sending to remote downloader.
            val targetSubdir = resolveSafeDownloadSubdir(
                item = item,
                availableDirs = activeServer.capabilities.colabDownloadDirs,
                promptBaseModel = prompt.baseModel,
            )
            if (targetSubdir == null) {
                val rawDirHint = item.resource.suggestedSubdir?.takeIf { it.isNotBlank() } ?: item.subdir
                if (firstSubmitError == null) {
                    firstSubmitError = "目标目录不合法或未授权：$rawDirHint"
                }
                failedToTrigger.add(item)
                continue
            }

            // P0 #1: Strict model filename validation before sending to remote downloader.
            val validatedFileName = validateDownloadFileName(item.resource.fileName)
            if (validatedFileName.isUnsafe) {
                if (firstSubmitError == null) {
                    firstSubmitError = "模型文件名不安全或扩展名受限：${item.resource.fileName}"
                }
                failedToTrigger.add(item.copy(subdir = targetSubdir))
                continue
            }

            val submitResult = try {
                comfyUiRepository.submitRemoteDownload(
                    server = activeServer,
                    url = url,
                    targetDir = targetSubdir,
                    filename = validatedFileName.leafName,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }

            if (submitResult.isSuccess) {
                val task = submitResult.getOrNull()
                succeededTriggered.add(
                    item.copy(
                        subdir = targetSubdir,
                        activeTaskId = task?.id?.takeIf { it.isNotBlank() },
                    ),
                )
            } else {
                submitResult.exceptionOrNull()?.let { err ->
                    if (firstSubmitError == null) {
                        firstSubmitError = UserErrorMapper.toUserMessage(err)
                    }
                }
                failedToTrigger.add(item.copy(subdir = targetSubdir))
            }
        }

        val finalSummary = ModelSyncSummary(
            alreadyInstalled = classified.alreadyInstalled,
            alreadyQueued = classified.alreadyQueued,
            triggered = succeededTriggered,
            unresolved = classified.unresolved + skippedUntrustedAsUnresolved,
            skippedReason = if (failedToTrigger.isNotEmpty()) {
                "${failedToTrigger.size} 个缺失依赖提交下载失败（${firstSubmitError ?: "请检查服务器日志"}）"
            } else {
                null
            },
            failedToTrigger = failedToTrigger,
        )
        publishNotice(promptId, finalSummary, hasWorkflow)
        return finalSummary
    }

    override fun enqueueAutoSyncAfterCollect(
        promptId: String,
        discoverySite: DiscoverySiteConfig?,
    ) {
        val cleanPromptId = promptId.trim()
        if (cleanPromptId.isEmpty()) return

        scope.launch {
            val settings = safeOrNull { dependencySettingsStore.settings.first() }
                ?: DependencySyncSettings()
            if (!settings.autoDownloadOnCollect) return@launch

            val enqueuedViaWorkManager = enqueueViaWorkManager(
                promptId = cleanPromptId,
                discoverySiteId = discoverySite?.id,
            )
            if (!enqueuedViaWorkManager) {
                syncPromptDependencies(
                    promptId = cleanPromptId,
                    discoverySite = discoverySite,
                    forceTriggerDownloads = true,
                    autoTrigger = true,
                )
            }
        }
    }

    override suspend fun pushManualDependencyDownload(
        promptId: String,
        resource: PromptResource,
        manualUrl: String,
        targetSubdir: String,
    ): Result<RemoteDownloadTask> {
        val cleanUrl = manualUrl.trim()
        val lowerUrl = cleanUrl.lowercase()
        if (cleanUrl.isEmpty() || (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://"))) {
            return Result.failure(AppError.Unknown("请输入有效的 HTTP/HTTPS 模型下载地址。"))
        }

        val activeServer = safeOrNull { serverRepository.observeActiveServer().firstOrNull() }
            ?: return Result.failure(AppError.Unknown("未配置活跃的 ComfyUI 服务器，无法推送下载任务。"))

        val initialPrompt = safeOrNull { promptRepository.getPromptWithImages(promptId)?.prompt }
        val promptBaseModel = initialPrompt?.baseModel.orEmpty()
        val cleanSubdir = targetSubdir.trim().takeIf { it.isNotEmpty() }
            ?: resource.suggestedSubdir?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveDir = resolveSafeResourceTargetDir(
            resource = resource,
            availableDirs = activeServer.capabilities.colabDownloadDirs,
            promptBaseModel = promptBaseModel,
            suggestedSubdirOverride = cleanSubdir,
        ) ?: return Result.failure(AppError.Unknown("目标模型目录不合法，仅允许标准 ComfyUI 模型目录。"))

        val validatedFileName = validateDownloadFileName(resource.fileName)
        if (validatedFileName.isUnsafe) {
            return Result.failure(AppError.Unknown("模型文件名包含不安全路径或不受支持的扩展名，已拒绝推送。"))
        }

        val submitResult = try {
            comfyUiRepository.submitRemoteDownload(
                server = activeServer,
                url = cleanUrl,
                targetDir = effectiveDir,
                filename = validatedFileName.leafName,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(UserErrorMapper.fromThrowable(t))
        }

        if (submitResult.isFailure) {
            return submitResult
        }

        val savedSubdir = ModelDirMapper.normalizeSubdir(effectiveDir) ?: effectiveDir
        val updatedResource = resource.copy(
            downloadUrl = cleanUrl,
            suggestedSubdir = savedSubdir,
            resolutionTier = 1,
            isUntrustedEmbeddedUrl = false,
        )

        promptMutex(promptId).withLock {
            safeOrNull {
                val prompt = promptRepository.getPromptWithImages(promptId)?.prompt ?: return@safeOrNull
                val existingResources = withContext(computeDispatcher) {
                    extractMergedDependencies(prompt)
                }
                var replaced = false
                val updatedList = existingResources.map { existing ->
                    if (!replaced && matchesSameResource(existing, resource)) {
                        replaced = true
                        existing.copy(
                            downloadUrl = cleanUrl,
                            suggestedSubdir = savedSubdir,
                            resolutionTier = 1,
                            isUntrustedEmbeddedUrl = false,
                        )
                    } else {
                        existing
                    }
                }.let { list ->
                    if (replaced) list else list + updatedResource
                }
                promptRepository.updateWorkflowAndResources(
                    promptId = prompt.id,
                    workflowApiJson = prompt.workflowApiJson,
                    workflowUiJson = prompt.workflowUiJson,
                    resources = updatedList,
                )
            }
        }

        return submitResult
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    internal fun extractMergedDependencies(prompt: PromptEntry): List<PromptResource> {
        val workflowDeps = WorkflowDependencyExtractor.extract(
            workflowApiJson = prompt.workflowApiJson,
            workflowUiJson = prompt.workflowUiJson,
        )
        return WorkflowDependencyExtractor.mergeWithExternalResources(
            externalResources = prompt.resources,
            workflowResources = workflowDeps,
        )
    }

    private suspend fun fetchActiveDownloadTasksSafely(server: ComfyServerConfig): List<RemoteDownloadTask> {
        if (!server.capabilities.supportsColabDownloader) return emptyList()
        return safeOrNull {
            comfyUiRepository.listRemoteDownloadTasks(server).getOrDefault(emptyList())
        }.orEmpty()
    }

    private fun resolveSafeDownloadSubdir(
        item: DependencyCheckItem,
        availableDirs: List<String>,
        promptBaseModel: String = "",
    ): String? = resolveSafeResourceTargetDir(
        resource = item.resource,
        availableDirs = availableDirs,
        promptBaseModel = promptBaseModel,
        suggestedSubdirOverride = item.resource.suggestedSubdir
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: item.subdir.trim().takeIf { it.isNotEmpty() },
    )

    private fun resolveSafeResourceTargetDir(
        resource: PromptResource,
        availableDirs: List<String>,
        promptBaseModel: String,
        suggestedSubdirOverride: String?,
    ): String? {
        val suggested = suggestedSubdirOverride?.trim()?.takeIf { it.isNotEmpty() }
        // Reject explicitly unsafe/traversal/non-canonical suggested subdirs immediately without silent fallback.
        if (suggested != null && ModelDirMapper.sanitizeSafeSubdir(suggested) == null) {
            return null
        }
        val candidate = ModelDirMapper.resolveTargetDir(
            modelType = resource.type,
            availableDirs = availableDirs,
            fileName = resource.fileName,
            modelName = resource.name,
            baseModel = promptBaseModel,
            suggestedSubdir = suggested,
        )
        return ModelDirMapper.sanitizeSafeSubdir(candidate, availableDirs)
    }

    private data class ValidatedFileName(
        val leafName: String?,
        val isUnsafe: Boolean,
    )

    private fun validateDownloadFileName(rawFileName: String): ValidatedFileName {
        val trimmed = rawFileName.trim()
        if (trimmed.isEmpty()) return ValidatedFileName(leafName = null, isUnsafe = false)
        if (trimmed.contains("..") || trimmed.any { ch -> ch == ':' || ch.isISOControl() }) {
            return ValidatedFileName(leafName = null, isUnsafe = true)
        }
        val leaf = trimmed.replace('\\', '/').substringAfterLast('/').trim()
        if (leaf.isEmpty() || !ModelDirMapper.isSafeModelFileName(leaf)) {
            return ValidatedFileName(leafName = null, isUnsafe = true)
        }
        return ValidatedFileName(leafName = leaf, isUnsafe = false)
    }

    private fun isTrustedDownloadHost(
        url: String,
        settings: DependencySyncSettings,
        discoverySite: DiscoverySiteConfig?,
    ): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true) &&
            !parsed.scheme.equals("http", ignoreCase = true)
        ) {
            return false
        }
        val targetHost = parsed.host.lowercase()
        val trustedHosts = listOfNotNull(
            settings.openWeightsHubBaseUrl.trim().toHttpUrlOrNull()?.host?.lowercase(),
            settings.weightsIndexHubBaseUrl.trim().toHttpUrlOrNull()?.host?.lowercase(),
            discoverySite?.baseUrl?.trim()?.toHttpUrlOrNull()?.host?.lowercase(),
        ).toSet()
        return targetHost in trustedHosts
    }

    private fun enqueueViaWorkManager(
        promptId: String,
        discoverySiteId: String?,
    ): Boolean {
        val appContext = context ?: return false
        if (ModelSyncWorkerDependencies.instance == null) return false
        return try {
            val workManager = WorkManager.getInstance(appContext)
            val request = OneTimeWorkRequestBuilder<ModelSyncWorker>()
                .setInputData(
                    workDataOf(
                        ModelSyncWorker.KEY_PROMPT_ID to promptId,
                        ModelSyncWorker.KEY_DISCOVERY_SITE_ID to discoverySiteId,
                        ModelSyncWorker.KEY_FORCE_TRIGGER_DOWNLOADS to true,
                        ModelSyncWorker.KEY_AUTO_TRIGGER to true,
                    ),
                )
                .addTag(ModelSyncWorker.WORK_TAG)
                .addTag("sync_$promptId")
                .build()
            workManager.enqueueUniqueWork(
                "${ModelSyncWorker.UNIQUE_WORK_PREFIX}$promptId",
                ExistingWorkPolicy.REPLACE,
                request,
            )
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun publishNotice(
        promptId: String,
        summary: ModelSyncSummary,
        hasWorkflow: Boolean,
    ) {
        _latestSyncNotice.value = ModelSyncNotice(
            promptId = promptId,
            message = summary.toUserSummaryMessage(collectedWithWorkflow = hasWorkflow),
            summary = summary,
        )
    }

    private fun matchesSameResource(a: PromptResource, b: PromptResource): Boolean {
        val idA = a.modelVersionId?.trim().orEmpty()
        val idB = b.modelVersionId?.trim().orEmpty()
        if (idA.isNotEmpty() && idB.isNotEmpty() && idA.equals(idB, ignoreCase = true)) {
            return true
        }
        val hashA = a.hash?.trim().orEmpty()
        val hashB = b.hash?.trim().orEmpty()
        if (hashA.isNotEmpty() && hashB.isNotEmpty() && hashA.equals(hashB, ignoreCase = true)) {
            return true
        }
        val baseA = ComfyDependencyComparator.normalizeBasename(a.fileName)
        val baseB = ComfyDependencyComparator.normalizeBasename(b.fileName)
        if (baseA.isNotEmpty() && baseB.isNotEmpty() && baseA == baseB) {
            return true
        }
        val stemA = ComfyDependencyComparator.normalizeStem(a.fileName.ifBlank { a.name })
        val stemB = ComfyDependencyComparator.normalizeStem(b.fileName.ifBlank { b.name })
        return stemA.isNotEmpty() && stemA == stemB &&
            ComfyDependencyComparator.resolveSubdir(a) == ComfyDependencyComparator.resolveSubdir(b)
    }

    private fun overlayConcurrentResourceUpdates(
        resolvedDeps: List<PromptResource>,
        latestResources: List<PromptResource>,
    ): List<PromptResource> {
        val merged = resolvedDeps.map { resolved ->
            val newer = latestResources.firstOrNull { matchesSameResource(it, resolved) }
            if (newer != null && !newer.downloadUrl.isNullOrBlank()) {
                val preferNewerUrl = newer.resolutionTier == 1 ||
                    resolved.downloadUrl.isNullOrBlank() ||
                    (newer.resolutionTier != null &&
                        (resolved.resolutionTier == null || newer.resolutionTier < resolved.resolutionTier))
                if (preferNewerUrl) {
                    resolved.copy(
                        downloadUrl = newer.downloadUrl,
                        suggestedSubdir = newer.suggestedSubdir ?: resolved.suggestedSubdir,
                        resolutionTier = newer.resolutionTier ?: resolved.resolutionTier,
                        isUntrustedEmbeddedUrl = newer.isUntrustedEmbeddedUrl,
                    )
                } else {
                    resolved
                }
            } else {
                resolved
            }
        }
        val extraNew = latestResources.filter { latest ->
            merged.none { matchesSameResource(it, latest) }
        }
        return merged + extraNew
    }

    private suspend inline fun <T> safeOrNull(crossinline block: suspend () -> T): T? =
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }

    companion object {
        const val MSG_NO_COMFY_SERVER = "未配置 ComfyUI 服务器"
        const val MSG_NO_REMOTE_DOWNLOADER = "当前 ComfyUI 服务器未检测到远程下载扩展"
    }
}
