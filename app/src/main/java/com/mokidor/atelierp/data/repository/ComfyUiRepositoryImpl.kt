package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.network.ComfyUiApiClient
import com.mokidor.atelierp.data.network.ComfyWebSocketClient
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyOutputImageRef
import com.mokidor.atelierp.domain.model.ComfyPromptSubmitResult
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ComfyWsEvent
import com.mokidor.atelierp.domain.model.ConnectionProbeResult
import com.mokidor.atelierp.domain.model.QueueStatus
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerResources
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.SystemStats
import com.mokidor.atelierp.domain.model.UploadedImageRef
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * [ComfyUiRepository] implementation resolving encrypted credentials from [SecretStore]
 * and delegating HTTP/WebSocket operations to [ComfyUiApiClient] and [ComfyWebSocketClient].
 */
class ComfyUiRepositoryImpl(
    private val apiClient: ComfyUiApiClient,
    private val webSocketClient: ComfyWebSocketClient,
    private val secretStore: SecretStore,
) : ComfyUiRepository {

    override suspend fun testConnectionAndProbe(
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Result<ConnectionProbeResult> {
        val resolvedSecret = secret ?: resolveSecret(server)
        return apiClient.testConnectionAndProbe(server, resolvedSecret)
    }

    override suspend fun fetchSystemStats(server: ComfyServerConfig): Result<SystemStats> =
        apiClient.fetchSystemStats(server, resolveSecret(server))

    override suspend fun fetchQueueStatus(server: ComfyServerConfig): Result<QueueStatus> =
        apiClient.fetchQueueStatus(server, resolveSecret(server))

    override suspend fun fetchResources(server: ComfyServerConfig): Result<ServerResources> =
        apiClient.fetchResources(server, resolveSecret(server))

    override suspend fun uploadImage(
        server: ComfyServerConfig,
        imageBytes: ByteArray,
        filename: String,
        overwrite: Boolean,
    ): Result<UploadedImageRef> =
        apiClient.uploadImage(
            server = server,
            secret = resolveSecret(server),
            imageBytes = imageBytes,
            filename = filename,
            overwrite = overwrite,
        )

    override suspend fun submitPrompt(
        server: ComfyServerConfig,
        promptJson: String,
        clientId: String,
    ): Result<ComfyPromptSubmitResult> =
        apiClient.submitPrompt(
            server = server,
            secret = resolveSecret(server),
            promptJson = promptJson,
            clientId = clientId,
        )

    override suspend fun fetchHistoryImages(
        server: ComfyServerConfig,
        promptId: String,
    ): Result<List<ComfyOutputImageRef>> =
        apiClient.fetchHistoryImages(
            server = server,
            secret = resolveSecret(server),
            promptId = promptId,
        )

    override suspend fun downloadImageBytes(
        server: ComfyServerConfig,
        imageRef: ComfyOutputImageRef,
    ): Result<ByteArray> =
        apiClient.downloadImageBytes(
            server = server,
            secret = resolveSecret(server),
            imageRef = imageRef,
        )

    override suspend fun interrupt(server: ComfyServerConfig): Result<Unit> =
        apiClient.interrupt(server, resolveSecret(server))

    override suspend fun interruptPrompt(
        server: ComfyServerConfig,
        promptId: String?,
    ): Result<Unit> =
        apiClient.interrupt(server, resolveSecret(server), promptId)

    override suspend fun deleteQueuedPrompt(
        server: ComfyServerConfig,
        promptId: String,
    ): Result<Unit> =
        apiClient.deleteQueuedPrompt(server, resolveSecret(server), promptId)

    override suspend fun isHistoryCompletedSuccessfully(
        server: ComfyServerConfig,
        promptId: String,
    ): Result<Boolean> =
        apiClient.isHistoryCompletedSuccessfully(server, resolveSecret(server), promptId)

    override suspend fun freeVram(
        server: ComfyServerConfig,
        unloadModels: Boolean,
        freeMemory: Boolean,
    ): Result<Unit> =
        apiClient.freeVram(
            server = server,
            secret = resolveSecret(server),
            unloadModels = unloadModels,
            freeMemory = freeMemory,
        )

    override fun observeWsProgress(
        server: ComfyServerConfig,
        clientId: String,
    ): Flow<ComfyWsEvent> = flow {
        val secret = resolveSecret(server)
        emitAll(webSocketClient.observeEvents(server, secret, clientId))
    }

    override suspend fun listColabDownloaderDirs(server: ComfyServerConfig): Result<List<String>> =
        apiClient.listColabDownloaderDirs(server, resolveSecret(server))

    override suspend fun submitRemoteDownload(
        server: ComfyServerConfig,
        url: String,
        targetDir: String,
        filename: String?,
    ): Result<RemoteDownloadTask> =
        apiClient.submitRemoteDownload(
            server = server,
            secret = resolveSecret(server),
            url = url,
            targetDir = targetDir,
            filename = filename,
        )

    override suspend fun listRemoteDownloadTasks(server: ComfyServerConfig): Result<List<RemoteDownloadTask>> =
        apiClient.listRemoteDownloadTasks(server, resolveSecret(server))

    override suspend fun uploadWorkflowToUserdata(
        server: ComfyServerConfig,
        filename: String,
        contentJson: String,
    ): Result<Unit> =
        apiClient.uploadWorkflowToUserdata(
            server = server,
            secret = resolveSecret(server),
            filename = filename,
            contentJson = contentJson,
        )

    override suspend fun listRemoteWorkflows(
        server: ComfyServerConfig,
    ): Result<List<ComfyRemoteWorkflowInfo>> =
        apiClient.listRemoteWorkflows(
            server = server,
            secret = resolveSecret(server),
        )

    override suspend fun uploadWorkflowToUserdataWithOverwrite(
        server: ComfyServerConfig,
        fileName: String,
        workflowJson: String,
        overwrite: Boolean,
    ): Result<String> =
        apiClient.uploadWorkflowToUserdataWithOverwrite(
            server = server,
            secret = resolveSecret(server),
            fileName = fileName,
            workflowJson = workflowJson,
            overwrite = overwrite,
        )

    override suspend fun deleteRemoteWorkflow(
        server: ComfyServerConfig,
        fileName: String,
    ): Result<Unit> =
        apiClient.deleteRemoteWorkflow(
            server = server,
            secret = resolveSecret(server),
            fileName = fileName,
        )

    private suspend fun resolveSecret(server: ComfyServerConfig): ServerSecret? {
        if (server.authType == AuthType.NONE || server.secretKeyId.isBlank()) {
            return null
        }
        return secretStore.getServerSecret(server.secretKeyId)
    }
}
