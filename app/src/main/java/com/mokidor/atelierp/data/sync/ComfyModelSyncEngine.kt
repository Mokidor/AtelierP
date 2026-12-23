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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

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
) : DependencySyncGateway {

    private val _latestSyncNotice = MutableStateFlow<ModelSyncNotice?>(null)
    override val latestSyncNotice: StateFlow<ModelSyncNotice?> = _latestSyncNotice.asStateFlow()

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
        val mergedDeps = extractMergedDependencies(prompt)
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
        val mergedDeps = extractMergedDependencies(prompt)
        if (mergedDeps.isEmpty()) {
            val emptySummary = ModelSyncSummary()
            if (forceTriggerDownloads) {
                publishNotice(promptId, emptySummary, hasWorkflow)
            }
            return emptySummary
        }

        val effectiveSite = discoverySite
            ?: safeOrNull { discoverySiteRepository.observeActiveSite().firstOrNull() }

        val resolvedDeps = try {
            urlResolver.resolveAll(mergedDeps, effectiveSite)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            mergedDeps
        }

        // Persist newly extracted dependencies & resolved download URLs back to the prompt even if ComfyUI is offline.
        safeOrNull {
            promptRepository.updateWorkflowAndResources(
                promptId = prompt.id,
                workflowApiJson = prompt.workflowApiJson,
                workflowUiJson = prompt.workflowUiJson,
                resources = resolvedDeps,
            )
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
            resources = resolvedDeps,
            serverResources = serverResources,
            activeTasks = activeTasks,
        )

        if (!activeServer.capabilities.supportsColabDownloader) {
            val unsupportedSummary = ModelSyncSummary(
                alreadyInstalled = classified.alreadyInstalled,
                alreadyQueued = classified.alreadyQueued,
                triggered = emptyList(),
                unresolved = classified.unresolved + classified.triggered,
                skippedReason = MSG_NO_REMOTE_DOWNLOADER,
            )
            publishNotice(promptId, unsupportedSummary, hasWorkflow)
            return unsupportedSummary
        }

        if (!forceTriggerDownloads) {
            return classified
        }

        val succeededTriggered = mutableListOf<DependencyCheckItem>()
        val failedToTrigger = mutableListOf<DependencyCheckItem>()
        var firstSubmitError: String? = null

        for (item in classified.triggered) {
            val url = item.resource.downloadUrl?.trim().orEmpty()
            if (url.isEmpty()) {
                failedToTrigger.add(item)
                continue
            }

            val targetSubdir = resolveDownloadSubdir(
                item = item,
                availableDirs = activeServer.capabilities.colabDownloadDirs,
                promptBaseModel = prompt.baseModel,
            )
            val downloadFileName = extractLeafFileName(item.resource.fileName)

            val submitResult = try {
                comfyUiRepository.submitRemoteDownload(
                    server = activeServer,
                    url = url,
                    targetDir = targetSubdir,
                    filename = downloadFileName,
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
            unresolved = classified.unresolved,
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

        val prompt = safeOrNull { promptRepository.getPromptWithImages(promptId)?.prompt }
        val promptBaseModel = prompt?.baseModel.orEmpty()
        val cleanSubdir = targetSubdir.trim().takeIf { it.isNotEmpty() }
            ?: resource.suggestedSubdir?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveDir = resolveResourceTargetDir(
            resource = resource,
            availableDirs = activeServer.capabilities.colabDownloadDirs,
            promptBaseModel = promptBaseModel,
            suggestedSubdirOverride = cleanSubdir,
        )

        val downloadFileName = extractLeafFileName(resource.fileName)
        val submitResult = try {
            comfyUiRepository.submitRemoteDownload(
                server = activeServer,
                url = cleanUrl,
                targetDir = effectiveDir,
                filename = downloadFileName,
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
        )

        if (prompt != null) {
            safeOrNull {
                val existingResources = extractMergedDependencies(prompt)
                var replaced = false
                val updatedList = existingResources.map { existing ->
                    if (!replaced && matchesSameResource(existing, resource)) {
                        replaced = true
                        existing.copy(
                            downloadUrl = cleanUrl,
                            suggestedSubdir = savedSubdir,
                            resolutionTier = 1,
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

    private fun resolveDownloadSubdir(
        item: DependencyCheckItem,
        availableDirs: List<String>,
        promptBaseModel: String = "",
    ): String = resolveResourceTargetDir(
        resource = item.resource,
        availableDirs = availableDirs,
        promptBaseModel = promptBaseModel,
        suggestedSubdirOverride = item.resource.suggestedSubdir
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: item.subdir.trim().takeIf { it.isNotEmpty() },
    )

    private fun resolveResourceTargetDir(
        resource: PromptResource,
        availableDirs: List<String>,
        promptBaseModel: String,
        suggestedSubdirOverride: String?,
    ): String {
        val suggested = suggestedSubdirOverride?.trim()?.takeIf { it.isNotEmpty() }
        // Preserve custom non-standard subdirs (outside ModelDirMapper canonical rules) verbatim.
        if (suggested != null &&
            ModelDirMapper.normalizeSubdir(suggested) == null &&
            availableDirs.none { it.equals(suggested, ignoreCase = true) }
        ) {
            return suggested
        }
        return ModelDirMapper.resolveTargetDir(
            modelType = resource.type,
            availableDirs = availableDirs,
            fileName = resource.fileName,
            modelName = resource.name,
            baseModel = promptBaseModel,
            suggestedSubdir = suggested,
        )
    }

    private fun extractLeafFileName(rawFileName: String): String? =
        rawFileName
            .trim()
            .replace('\\', '/')
            .substringAfterLast('/')
            .trim()
            .takeIf { it.isNotEmpty() }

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
