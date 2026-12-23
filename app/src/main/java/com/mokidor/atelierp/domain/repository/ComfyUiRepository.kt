package com.mokidor.atelierp.domain.repository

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
import kotlinx.coroutines.flow.Flow

interface ComfyUiRepository {
    suspend fun testConnectionAndProbe(
        server: ComfyServerConfig,
        secret: ServerSecret? = null,
    ): Result<ConnectionProbeResult>

    suspend fun fetchSystemStats(server: ComfyServerConfig): Result<SystemStats>
    suspend fun fetchQueueStatus(server: ComfyServerConfig): Result<QueueStatus>
    suspend fun fetchResources(server: ComfyServerConfig): Result<ServerResources>

    suspend fun uploadImage(
        server: ComfyServerConfig,
        imageBytes: ByteArray,
        filename: String,
        overwrite: Boolean = true,
    ): Result<UploadedImageRef>

    suspend fun submitPrompt(
        server: ComfyServerConfig,
        promptJson: String,
        clientId: String,
    ): Result<ComfyPromptSubmitResult>

    suspend fun fetchHistoryImages(
        server: ComfyServerConfig,
        promptId: String,
    ): Result<List<ComfyOutputImageRef>>

    suspend fun downloadImageBytes(
        server: ComfyServerConfig,
        imageRef: ComfyOutputImageRef,
    ): Result<ByteArray>

    suspend fun interrupt(server: ComfyServerConfig): Result<Unit>

    suspend fun interruptPrompt(
        server: ComfyServerConfig,
        promptId: String? = null,
    ): Result<Unit> = interrupt(server)

    suspend fun deleteQueuedPrompt(
        server: ComfyServerConfig,
        promptId: String,
    ): Result<Unit> = Result.success(Unit)

    suspend fun isHistoryCompletedSuccessfully(
        server: ComfyServerConfig,
        promptId: String,
    ): Result<Boolean> = Result.success(false)

    suspend fun freeVram(
        server: ComfyServerConfig,
        unloadModels: Boolean = true,
        freeMemory: Boolean = true,
    ): Result<Unit>

    fun observeWsProgress(
        server: ComfyServerConfig,
        clientId: String,
    ): Flow<ComfyWsEvent>

    suspend fun listColabDownloaderDirs(server: ComfyServerConfig): Result<List<String>>

    suspend fun submitRemoteDownload(
        server: ComfyServerConfig,
        url: String,
        targetDir: String,
        filename: String? = null,
    ): Result<RemoteDownloadTask>

    suspend fun listRemoteDownloadTasks(server: ComfyServerConfig): Result<List<RemoteDownloadTask>>

    suspend fun uploadWorkflowToUserdata(
        server: ComfyServerConfig,
        filename: String,
        contentJson: String,
    ): Result<Unit>

    suspend fun listRemoteWorkflows(
        server: ComfyServerConfig,
    ): Result<List<ComfyRemoteWorkflowInfo>> = Result.success(emptyList())

    suspend fun uploadWorkflowToUserdataWithOverwrite(
        server: ComfyServerConfig,
        fileName: String,
        workflowJson: String,
        overwrite: Boolean = false,
    ): Result<String> = uploadWorkflowToUserdata(server, fileName, workflowJson).map { fileName }

    suspend fun deleteRemoteWorkflow(
        server: ComfyServerConfig,
        fileName: String,
    ): Result<Unit> = Result.success(Unit)
}
