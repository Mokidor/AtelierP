package com.mokidor.atelierp.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.repository.DependencySyncGateway
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import kotlinx.coroutines.CancellationException

/**
 * Dependency locator initialized once in `AtelierPApp.onCreate()` so WorkManager's
 * [ModelSyncWorker] can invoke [DependencySyncGateway] without Hilt boilerplate.
 */
interface ModelSyncWorkerDependencies {
    val dependencySyncGateway: DependencySyncGateway
    val discoverySiteRepository: DiscoverySiteRepository

    companion object {
        @Volatile
        var instance: ModelSyncWorkerDependencies? = null

        fun init(dependencies: ModelSyncWorkerDependencies) {
            instance = dependencies
        }
    }
}

/**
 * Background WorkManager worker triggered after prompt/workflow collection to inspect missing
 * ComfyUI model dependencies, resolve 4-tier download URLs, and push missing downloads to the
 * active ComfyUI server's remote downloader without blocking foreground collection.
 */
class ModelSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val promptId = inputData.getString(KEY_PROMPT_ID)?.trim().orEmpty()
        if (promptId.isEmpty()) {
            return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "缺少待同步的提示词 ID"))
        }

        val deps = ModelSyncWorkerDependencies.instance
            ?: return Result.retry()

        val discoverySiteId = inputData.getString(KEY_DISCOVERY_SITE_ID)?.trim().orEmpty()
        val forceTriggerDownloads = inputData.getBoolean(KEY_FORCE_TRIGGER_DOWNLOADS, true)
        val autoTrigger = inputData.getBoolean(KEY_AUTO_TRIGGER, true)

        val discoverySite = if (discoverySiteId.isNotEmpty()) {
            try {
                deps.discoverySiteRepository.getSiteById(discoverySiteId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        return try {
            val gateway = deps.dependencySyncGateway
            val summary = if (gateway is ComfyModelSyncEngine) {
                gateway.syncPromptDependencies(
                    promptId = promptId,
                    discoverySite = discoverySite,
                    forceTriggerDownloads = forceTriggerDownloads,
                    autoTrigger = autoTrigger,
                )
            } else {
                gateway.syncPromptDependencies(
                    promptId = promptId,
                    discoverySite = discoverySite,
                    forceTriggerDownloads = forceTriggerDownloads,
                )
            }
            Result.success(
                workDataOf(
                    KEY_PROMPT_ID to promptId,
                    KEY_INSTALLED_COUNT to summary.alreadyInstalled.size,
                    KEY_QUEUED_COUNT to summary.alreadyQueued.size,
                    KEY_TRIGGERED_COUNT to summary.triggered.size,
                    KEY_UNRESOLVED_COUNT to summary.unresolved.size,
                    KEY_SUMMARY_MESSAGE to summary.toUserSummaryMessage(collectedWithWorkflow = true),
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to UserErrorMapper.toUserMessage(t)))
        }
    }

    companion object {
        const val KEY_PROMPT_ID = "promptId"
        const val KEY_DISCOVERY_SITE_ID = "discoverySiteId"
        const val KEY_FORCE_TRIGGER_DOWNLOADS = "forceTriggerDownloads"
        const val KEY_AUTO_TRIGGER = "autoTrigger"

        const val KEY_INSTALLED_COUNT = "installedCount"
        const val KEY_QUEUED_COUNT = "queuedCount"
        const val KEY_TRIGGERED_COUNT = "triggeredCount"
        const val KEY_UNRESOLVED_COUNT = "unresolvedCount"
        const val KEY_SUMMARY_MESSAGE = "summaryMessage"
        const val KEY_ERROR_MESSAGE = "errorMessage"

        const val WORK_TAG = "atelierp_model_sync"
        const val UNIQUE_WORK_PREFIX = "atelierp_model_sync_"
    }
}
