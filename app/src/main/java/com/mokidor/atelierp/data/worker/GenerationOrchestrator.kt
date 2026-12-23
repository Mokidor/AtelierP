package com.mokidor.atelierp.data.worker

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mokidor.atelierp.R
import com.mokidor.atelierp.domain.comfyui.ComfyWorkflowBuilder
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ComfyWsEvent
import com.mokidor.atelierp.domain.model.GenerationJobState
import com.mokidor.atelierp.domain.model.GenerationJobStatus
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Coordinates dual-safeguard ComfyUI image generation:
 * 1. Foreground WebSocket (`/ws`) listener for instant step-by-step progress in UI.
 * 2. Background [WorkManager] (`GenerationWorker`) with `ExistingWorkPolicy.APPEND_OR_REPLACE`
 *    so outputs are reliably downloaded into the prompt gallery and notified even when the app
 *    is backgrounded or closed.
 */
class GenerationOrchestrator(
    private val context: Context,
    private val serverRepository: ServerRepository,
    private val comfyUiRepository: ComfyUiRepository,
    private val promptRepository: PromptRepository,
    private val localImageStore: LocalImageStore,
    private val workflowTemplateRepository: WorkflowTemplateRepository? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {

    private val _activeJobState = MutableStateFlow(GenerationJobState())
    val activeJobState: StateFlow<GenerationJobState> = _activeJobState.asStateFlow()

    @Volatile
    private var wsWatcherJob: Job? = null

    @Volatile
    private var wsWatcherPromptId: String? = null

    suspend fun submitGeneration(request: GenerationRequest): Result<String> {
        val server = serverRepository.getServerById(request.serverId)
        if (server == null) {
            val error = AppError.Unknown("请先配置并选择一个有效的 ComfyUI 服务器。")
            _activeJobState.value = GenerationJobState(
                promptId = request.promptId,
                serverId = request.serverId,
                status = GenerationJobStatus.FAILED,
                errorMessage = error.userMessage,
            )
            return Result.failure(error)
        }

        val boundPrompt = request.promptId?.takeIf { it.isNotBlank() }?.let { pid ->
            runCatching { promptRepository.getPromptWithImages(pid)?.prompt }.getOrNull()
        }
        val promptTitle = boundPrompt?.title.orEmpty()
        val markOutputNsfw = request.markOutputNsfw ||
            (boundPrompt?.isNsfw == true) ||
            NsfwContentDetector.isPromptLikelyNsfw(
                positivePrompt = request.positivePrompt,
                tags = boundPrompt?.tags.orEmpty(),
            )

        var effectiveRequest = request

        // Resolve custom template JSON from repository if only template ID was supplied.
        if (effectiveRequest.mode == GenerationMode.CUSTOM_TEMPLATE &&
            effectiveRequest.customTemplateJson.isNullOrBlank() &&
            !effectiveRequest.customTemplateId.isNullOrBlank()
        ) {
            val template = workflowTemplateRepository?.getTemplateById(effectiveRequest.customTemplateId!!)
            if (template == null) {
                val error = AppError.InvalidWorkflowJson("未找到指定的自定义工作流模板。")
                markSubmissionFailed(effectiveRequest.promptId, server.id, error.userMessage)
                return Result.failure(error)
            }
            effectiveRequest = effectiveRequest.copy(customTemplateJson = template.apiPromptJson)
        }

        val isVerbatimOriginalWorkflow = effectiveRequest.mode == GenerationMode.CUSTOM_TEMPLATE &&
            !effectiveRequest.patchOriginalWorkflow

        // Upload local reference image for img2img when not already uploaded.
        // Skipped during 100% verbatim original workflow replay so the captured workflow is untouched.
        if (!isVerbatimOriginalWorkflow &&
            !effectiveRequest.inputImageLocalPath.isNullOrBlank() &&
            effectiveRequest.uploadedImageName.isNullOrBlank()
        ) {
            _activeJobState.value = GenerationJobState(
                promptId = effectiveRequest.promptId,
                serverId = server.id,
                status = GenerationJobStatus.UPLOADING,
            )

            val localPath = effectiveRequest.inputImageLocalPath!!
            val imageBytes = localImageStore.readImageBytes(localPath)
                ?: File(localPath).takeIf { it.isFile }?.readBytes()

            if (imageBytes == null || imageBytes.isEmpty()) {
                val error = AppError.Unknown("无法读取本地参考图像，请重新选择图片后再试。")
                markSubmissionFailed(effectiveRequest.promptId, server.id, error.userMessage)
                return Result.failure(error)
            }

            val uploadFilename = File(localPath).name.takeIf { it.isNotBlank() }
                ?: "atelierp_input_${System.currentTimeMillis()}.png"

            val uploadResult = comfyUiRepository.uploadImage(
                server = server,
                imageBytes = imageBytes,
                filename = uploadFilename,
                overwrite = true,
            )
            val uploadedRef = uploadResult.getOrElse { err ->
                val message = UserErrorMapper.toUserMessage(err)
                markSubmissionFailed(effectiveRequest.promptId, server.id, message)
                return Result.failure(UserErrorMapper.fromThrowable(err))
            }
            val combinedName = if (uploadedRef.subfolder.isNotBlank()) {
                "${uploadedRef.subfolder.trimEnd('/')}/${uploadedRef.name}"
            } else {
                uploadedRef.name
            }
            effectiveRequest = effectiveRequest.copy(uploadedImageName = combinedName)
        }

        // Build ComfyUI API prompt graph and resolve 64-bit seed.
        val builtWorkflow = try {
            ComfyWorkflowBuilder.build(effectiveRequest)
        } catch (t: Throwable) {
            val appError = UserErrorMapper.fromThrowable(t)
            markSubmissionFailed(effectiveRequest.promptId, server.id, appError.userMessage)
            return Result.failure(appError)
        }

        // Open WebSocket listener before submitting so fast workflows (e.g. Z-Image-Turbo) do not miss early steps.
        val clientId = "atelierp-${UUID.randomUUID()}"
        val targetPromptIdRef = AtomicReference<String?>(null)
        val wsReadySignal = CompletableDeferred<Unit>()
        startForegroundWsWatcher(
            server = server,
            clientId = clientId,
            targetPromptIdRef = targetPromptIdRef,
            readySignal = wsReadySignal,
            promptId = effectiveRequest.promptId,
            promptTitle = promptTitle,
        )
        withTimeoutOrNull(WS_PRECONNECT_WAIT_MS) { wsReadySignal.await() }

        val submitResult = comfyUiRepository.submitPrompt(
            server = server,
            promptJson = builtWorkflow.toJsonString(),
            clientId = clientId,
        )
        val submitted = submitResult.getOrElse { err ->
            cancelWsWatcher()
            val appError = UserErrorMapper.fromThrowable(err)
            markSubmissionFailed(effectiveRequest.promptId, server.id, appError.userMessage)
            return Result.failure(appError)
        }

        val comfyPromptId = submitted.promptId
        targetPromptIdRef.set(comfyPromptId)
        wsWatcherPromptId = comfyPromptId

        val workRequest = OneTimeWorkRequestBuilder<GenerationWorker>()
            .setInputData(
                workDataOf(
                    GenerationWorker.KEY_PROMPT_ID to effectiveRequest.promptId,
                    GenerationWorker.KEY_COMFY_PROMPT_ID to comfyPromptId,
                    GenerationWorker.KEY_SERVER_ID to server.id,
                    GenerationWorker.KEY_ACTUAL_SEED to builtWorkflow.actualSeed,
                    GenerationWorker.KEY_WRITE_BACK_SEED to effectiveRequest.writeBackSeed,
                    GenerationWorker.KEY_PROMPT_TITLE to promptTitle,
                    GenerationWorker.KEY_MARK_OUTPUT_NSFW to markOutputNsfw,
                ),
            )
            .addTag(GenerationWorker.WORK_TAG)
            .addTag("comfy_$comfyPromptId")
            .build()

        _activeJobState.value = GenerationJobState(
            workId = workRequest.id.toString(),
            promptId = effectiveRequest.promptId,
            comfyPromptId = comfyPromptId,
            serverId = server.id,
            status = GenerationJobStatus.QUEUED,
            actualSeed = builtWorkflow.actualSeed,
        )

        WorkManager.getInstance(context).enqueueUniqueWork(
            "$UNIQUE_WORK_PREFIX$comfyPromptId",
            ExistingWorkPolicy.KEEP,
            workRequest,
        )

        return Result.success(comfyPromptId)
    }

    suspend fun interruptActiveJob(): Result<Unit> {
        val current = _activeJobState.value
        if (current.serverId.isBlank() || isTerminalStatus(current.status)) {
            return Result.success(Unit)
        }

        val server = serverRepository.getServerById(current.serverId)
            ?: return Result.failure(AppError.Unknown("未找到对应的服务器配置，无法发送中断指令。"))

        val targetPromptId = current.comfyPromptId?.trim().orEmpty()
        val queueStatus = runCatching { comfyUiRepository.fetchQueueStatus(server).getOrNull() }.getOrNull()
        val isPendingInQueue = targetPromptId.isNotEmpty() &&
            queueStatus != null &&
            targetPromptId in queueStatus.pendingPromptIds

        val interruptResult = when {
            isPendingInQueue -> comfyUiRepository.deleteQueuedPrompt(server, targetPromptId)
            targetPromptId.isNotEmpty() -> comfyUiRepository.interruptPrompt(server, targetPromptId)
            else -> comfyUiRepository.interrupt(server)
        }
        if (interruptResult.isSuccess) {
            cancelWsWatcher()
            if (current.workId.isNotBlank()) {
                runCatching {
                    WorkManager.getInstance(context).cancelWorkById(UUID.fromString(current.workId))
                }
            }
            _activeJobState.update { state ->
                if (state.comfyPromptId == current.comfyPromptId) {
                    state.copy(status = GenerationJobStatus.INTERRUPTED, errorMessage = null)
                } else {
                    state
                }
            }
            GenerationNotificationHelper.cancelProgress(context)
        }
        return interruptResult
    }

    fun clearFinishedState() {
        _activeJobState.update { state ->
            if (isTerminalStatus(state.status)) GenerationJobState() else state
        }
    }

    // -------------------------------------------------------------------------
    // Internal synchronization callbacks invoked by GenerationWorker
    // -------------------------------------------------------------------------

    internal fun onWorkerProgressUpdate(
        comfyPromptId: String,
        status: GenerationJobStatus,
        progressCurrent: Int = 0,
        progressMax: Int = 0,
    ) {
        _activeJobState.update { current ->
            if (current.comfyPromptId != comfyPromptId) return@update current
            if (isTerminalStatus(current.status)) return@update current

            // Preserve finer-grained WebSocket step counts when Worker only reports coarse polling state.
            val keepWsProgress = status == GenerationJobStatus.RUNNING &&
                progressMax == 0 &&
                current.progressMax > 0

            current.copy(
                status = status,
                progressCurrent = if (keepWsProgress) current.progressCurrent else progressCurrent,
                progressMax = if (keepWsProgress) current.progressMax else progressMax,
            )
        }
    }

    internal fun onWorkerSucceeded(
        comfyPromptId: String,
        savedImagePaths: List<String>,
        actualSeed: String,
    ) {
        if (wsWatcherPromptId == comfyPromptId) {
            cancelWsWatcher()
        }
        _activeJobState.update { current ->
            if (current.comfyPromptId != comfyPromptId) return@update current
            current.copy(
                status = GenerationJobStatus.SUCCEEDED,
                savedImagePaths = savedImagePaths,
                actualSeed = actualSeed.ifBlank { current.actualSeed },
                errorMessage = null,
            )
        }
    }

    internal fun onWorkerFailed(
        comfyPromptId: String,
        errorMessage: String,
    ) {
        if (wsWatcherPromptId == comfyPromptId) {
            cancelWsWatcher()
        }
        _activeJobState.update { current ->
            if (current.comfyPromptId != comfyPromptId) return@update current
            current.copy(
                status = GenerationJobStatus.FAILED,
                errorMessage = errorMessage,
            )
        }
    }

    internal fun onWorkerInterrupted(comfyPromptId: String) {
        if (wsWatcherPromptId == comfyPromptId) {
            cancelWsWatcher()
        }
        _activeJobState.update { current ->
            if (current.comfyPromptId != comfyPromptId) return@update current
            current.copy(
                status = GenerationJobStatus.INTERRUPTED,
                errorMessage = null,
            )
        }
    }

    // -------------------------------------------------------------------------
    // Foreground WebSocket Watcher
    // -------------------------------------------------------------------------

    private fun startForegroundWsWatcher(
        server: ComfyServerConfig,
        clientId: String,
        targetPromptIdRef: AtomicReference<String?>,
        readySignal: CompletableDeferred<Unit>,
        promptId: String?,
        promptTitle: String,
    ) {
        cancelWsWatcher()
        wsWatcherJob = scope.launch {
            try {
                comfyUiRepository.observeWsProgress(server, clientId).collect { event ->
                    when (event) {
                        is ComfyWsEvent.Connected -> {
                            readySignal.complete(Unit)
                        }

                        is ComfyWsEvent.Disconnected -> {
                            readySignal.complete(Unit)
                            // Never mark the job failed on WS drop — GenerationWorker HTTP polling is our safeguard.
                        }

                        is ComfyWsEvent.Status -> Unit

                        is ComfyWsEvent.ExecutionStart -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            _activeJobState.update { state ->
                                if (state.comfyPromptId == target && !isTerminalStatus(state.status)) {
                                    state.copy(status = GenerationJobStatus.RUNNING)
                                } else {
                                    state
                                }
                            }
                        }

                        is ComfyWsEvent.Executing -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            _activeJobState.update { state ->
                                if (state.comfyPromptId != target || isTerminalStatus(state.status)) {
                                    return@update state
                                }
                                if (event.nodeId != null) {
                                    state.copy(
                                        status = GenerationJobStatus.RUNNING,
                                        currentNode = event.nodeId,
                                    )
                                } else {
                                    // node == null signals ComfyUI finished executing this prompt; worker downloads images.
                                    if (state.status == GenerationJobStatus.QUEUED ||
                                        state.status == GenerationJobStatus.RUNNING
                                    ) {
                                        state.copy(status = GenerationJobStatus.DOWNLOADING)
                                    } else {
                                        state
                                    }
                                }
                            }
                        }

                        is ComfyWsEvent.Progress -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            _activeJobState.update { state ->
                                if (state.comfyPromptId != target || isTerminalStatus(state.status)) {
                                    return@update state
                                }
                                state.copy(
                                    status = GenerationJobStatus.RUNNING,
                                    progressCurrent = event.value,
                                    progressMax = event.max,
                                    currentNode = event.nodeId.ifBlank { state.currentNode },
                                )
                            }
                            GenerationNotificationHelper.showProgress(
                                context = context,
                                promptTitle = promptTitle,
                                statusText = context.getString(R.string.notification_generation_running),
                                current = event.value,
                                max = event.max,
                                promptId = promptId,
                            )
                        }

                        is ComfyWsEvent.Executed -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            if (event.images.isNotEmpty()) {
                                _activeJobState.update { state ->
                                    if (state.comfyPromptId == target &&
                                        (state.status == GenerationJobStatus.QUEUED ||
                                            state.status == GenerationJobStatus.RUNNING)
                                    ) {
                                        state.copy(status = GenerationJobStatus.DOWNLOADING)
                                    } else {
                                        state
                                    }
                                }
                            }
                        }

                        is ComfyWsEvent.ExecutionSuccess -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            _activeJobState.update { state ->
                                if (state.comfyPromptId == target &&
                                    (state.status == GenerationJobStatus.QUEUED ||
                                        state.status == GenerationJobStatus.RUNNING)
                                ) {
                                    state.copy(status = GenerationJobStatus.DOWNLOADING)
                                } else {
                                    state
                                }
                            }
                        }

                        is ComfyWsEvent.ExecutionInterrupted -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            _activeJobState.update { state ->
                                if (state.comfyPromptId == target && !isTerminalStatus(state.status)) {
                                    state.copy(status = GenerationJobStatus.INTERRUPTED)
                                } else {
                                    state
                                }
                            }
                        }

                        is ComfyWsEvent.ExecutionError -> {
                            val target = targetPromptIdRef.get() ?: return@collect
                            if (event.promptId.isNotBlank() && event.promptId != target) return@collect
                            val detail = buildString {
                                append("ComfyUI 执行出错")
                                val nodeLabel = listOf(
                                    event.nodeId.takeIf { it.isNotBlank() }?.let { "节点 #$it" },
                                    event.nodeType.takeIf { it.isNotBlank() },
                                ).filterNotNull().joinToString(" ")
                                if (nodeLabel.isNotBlank()) {
                                    append("（$nodeLabel）")
                                }
                                if (event.exceptionMessage.isNotBlank()) {
                                    append("：")
                                    append(event.exceptionMessage)
                                }
                            }
                            _activeJobState.update { state ->
                                if (state.comfyPromptId == target && !isTerminalStatus(state.status)) {
                                    state.copy(
                                        status = GenerationJobStatus.FAILED,
                                        errorMessage = detail,
                                    )
                                } else {
                                    state
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                readySignal.complete(Unit)
                // Background GenerationWorker continues polling even if foreground WS throws.
            }
        }
    }

    private fun cancelWsWatcher() {
        wsWatcherJob?.cancel()
        wsWatcherJob = null
        wsWatcherPromptId = null
    }

    private fun markSubmissionFailed(
        promptId: String?,
        serverId: String,
        message: String,
    ) {
        _activeJobState.value = GenerationJobState(
            promptId = promptId,
            serverId = serverId,
            status = GenerationJobStatus.FAILED,
            errorMessage = message,
        )
    }

    private fun isTerminalStatus(status: GenerationJobStatus): Boolean =
        status == GenerationJobStatus.IDLE ||
            status == GenerationJobStatus.SUCCEEDED ||
            status == GenerationJobStatus.FAILED ||
            status == GenerationJobStatus.INTERRUPTED

    companion object {
        const val UNIQUE_WORK_NAME = "atelierp_generation_queue"
        const val UNIQUE_WORK_PREFIX = "atelierp_gen_"
        private const val WS_PRECONNECT_WAIT_MS = 350L
    }
}
