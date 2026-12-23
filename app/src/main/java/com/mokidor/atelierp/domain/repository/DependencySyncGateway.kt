package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ModelSyncNotice
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import kotlinx.coroutines.flow.StateFlow

/**
 * Domain gateway exposing ComfyUI workflow dependency inspection, 4-tier URL resolution,
 * automatic sync on collect, and manual dependency download dispatch to UI layers
 * without coupling UI to `data` implementations.
 */
interface DependencySyncGateway {
    val latestSyncNotice: StateFlow<ModelSyncNotice?>

    fun clearSyncNotice()

    suspend fun resolveMissingUrls(
        resources: List<PromptResource>,
        discoverySite: DiscoverySiteConfig? = null,
    ): List<PromptResource>

    suspend fun inspectPromptDependencies(
        prompt: PromptEntry,
        server: ComfyServerConfig? = null,
    ): Result<ModelSyncSummary>

    suspend fun syncPromptDependencies(
        promptId: String,
        discoverySite: DiscoverySiteConfig? = null,
        forceTriggerDownloads: Boolean = true,
    ): ModelSyncSummary

    fun enqueueAutoSyncAfterCollect(
        promptId: String,
        discoverySite: DiscoverySiteConfig?,
    )

    suspend fun pushManualDependencyDownload(
        promptId: String,
        resource: PromptResource,
        manualUrl: String,
        targetSubdir: String,
    ): Result<RemoteDownloadTask>
}
