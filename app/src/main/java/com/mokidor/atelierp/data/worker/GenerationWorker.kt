package com.mokidor.atelierp.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mokidor.atelierp.R
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyOutputImageRef
import com.mokidor.atelierp.domain.model.GenerationJobStatus
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.UUID

/**
 * Dependency locator interface initialized once in `AtelierPApp.onCreate()` so WorkManager
 * workers can access repositories without Hilt boilerplate.
 */
interface GenerationWorkerDependencies {
    val serverRepository: ServerRepository
    val comfyUiRepository: ComfyUiRepository
    val promptRepository: PromptRepository
    val localImageStore: LocalImageStore
    val generationOrchestrator: GenerationOrchestrator

    companion object {
        @Volatile
        var instance: GenerationWorkerDependencies? = null

        fun init(dependencies: GenerationWorkerDependencies) {
            instance = dependencies
        }
    }
}

/**
 * Resilient WorkManager background worker that tracks a submitted ComfyUI generation prompt
 * via `/api/history/{promptId}` and `/api/queue` polling, idempotently downloads every output
 * image into [LocalImageStore] and [PromptRepository], optionally writes back the actual 64-bit
 * seed, and posts Chinese completion/error notifications.
 */
class GenerationWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val promptId = inputData.getString(KEY_PROMPT_ID)?.takeIf { it.isNotBlank() }
        val comfyPromptId = inputData.getString(KEY_COMFY_PROMPT_ID)?.trim().orEmpty()
        val serverId = inputData.getString(KEY_SERVER_ID)?.trim().orEmpty()
        val actualSeed = inputData.getString(KEY_ACTUAL_SEED)?.trim().orEmpty()
        val writeBackSeed = inputData.getBoolean(KEY_WRITE_BACK_SEED, false)
        val promptTitle = inputData.getString(KEY_PROMPT_TITLE)?.trim().orEmpty()
        val markOutputNsfw = inputData.getBoolean(KEY_MARK_OUTPUT_NSFW, false)

        if (comfyPromptId.isBlank() || serverId.isBlank()) {
            val msg = "后台生成任务参数不完整，已中止。"
            return Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
        }

        val deps = GenerationWorkerDependencies.instance
            ?: return Result.retry()

        return try {
            val server = deps.serverRepository.getServerById(serverId)
            if (server == null) {
                val msg = "未找到对应的 ComfyUI 服务器配置，无法拉取生成结果。"
                deps.generationOrchestrator.onWorkerFailed(comfyPromptId, msg)
                GenerationNotificationHelper.showError(
                    context = applicationContext,
                    promptTitle = promptTitle,
                    errorMessage = msg,
                    promptId = promptId,
                    comfyPromptId = comfyPromptId,
                )
                return Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
            }

            GenerationNotificationHelper.ensureChannel(applicationContext)
            updateProgressStatus(
                deps = deps,
                comfyPromptId = comfyPromptId,
                promptId = promptId,
                promptTitle = promptTitle,
                status = GenerationJobStatus.QUEUED,
                statusText = applicationContext.getString(R.string.notification_generation_queued),
            )

            val pollOutcome = pollUntilOutputsReady(
                deps = deps,
                server = server,
                comfyPromptId = comfyPromptId,
                promptId = promptId,
                promptTitle = promptTitle,
            )

            when (pollOutcome) {
                is PollOutcome.OutputsReady -> {
                    val savedPaths = downloadAndPersistOutputs(
                        deps = deps,
                        server = server,
                        comfyPromptId = comfyPromptId,
                        promptId = promptId,
                        promptTitle = promptTitle,
                        outputs = pollOutcome.images,
                        markOutputNsfw = markOutputNsfw,
                    )

                    if (writeBackSeed && !promptId.isNullOrBlank() && actualSeed.isNotBlank()) {
                        deps.promptRepository.updateSeed(promptId, actualSeed)
                    }

                    deps.generationOrchestrator.onWorkerSucceeded(
                        comfyPromptId = comfyPromptId,
                        savedImagePaths = savedPaths,
                        actualSeed = actualSeed,
                    )
                    GenerationNotificationHelper.showCompleted(
                        context = applicationContext,
                        promptTitle = promptTitle,
                        imageCount = savedPaths.size,
                        promptId = promptId,
                        comfyPromptId = comfyPromptId,
                    )
                    Result.success(
                        workDataOf(
                            KEY_SAVED_IMAGE_PATHS to savedPaths.toTypedArray(),
                            KEY_ACTUAL_SEED to actualSeed,
                        ),
                    )
                }

                PollOutcome.RetryLater -> Result.retry()

                PollOutcome.Interrupted -> {
                    deps.generationOrchestrator.onWorkerInterrupted(comfyPromptId)
                    GenerationNotificationHelper.showInterrupted(
                        context = applicationContext,
                        promptTitle = promptTitle,
                        promptId = promptId,
                        comfyPromptId = comfyPromptId,
                    )
                    Result.failure(workDataOf(KEY_ERROR_MESSAGE to "图像生成已中断"))
                }

                is PollOutcome.Failed -> {
                    deps.generationOrchestrator.onWorkerFailed(comfyPromptId, pollOutcome.message)
                    GenerationNotificationHelper.showError(
                        context = applicationContext,
                        promptTitle = promptTitle,
                        errorMessage = pollOutcome.message,
                        promptId = promptId,
                        comfyPromptId = comfyPromptId,
                    )
                    Result.failure(workDataOf(KEY_ERROR_MESSAGE to pollOutcome.message))
                }
            }
        } catch (ce: CancellationException) {
            GenerationNotificationHelper.cancelProgress(applicationContext)
            throw ce
        } catch (_: TransientDownloadRetryException) {
            Result.retry()
        } catch (t: Throwable) {
            val message = UserErrorMapper.toUserMessage(t)
            deps.generationOrchestrator.onWorkerFailed(comfyPromptId, message)
            GenerationNotificationHelper.showError(
                context = applicationContext,
                promptTitle = promptTitle,
                errorMessage = message,
                promptId = promptId,
                comfyPromptId = comfyPromptId,
            )
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to message))
        }
    }

    private class TransientDownloadRetryException(cause: Throwable) : Exception(cause)

    private sealed class PollOutcome {
        data class OutputsReady(val images: List<ComfyOutputImageRef>) : PollOutcome()
        data object RetryLater : PollOutcome()
        data object Interrupted : PollOutcome()
        data class Failed(val message: String) : PollOutcome()
    }

    private suspend fun pollUntilOutputsReady(
        deps: GenerationWorkerDependencies,
        server: com.mokidor.atelierp.domain.model.ComfyServerConfig,
        comfyPromptId: String,
        promptId: String?,
        promptTitle: String,
    ): PollOutcome {
        val deadlineMs = System.currentTimeMillis() + MAX_POLL_DURATION_MS
        var pollDelayMs = INITIAL_POLL_DELAY_MS
        var consecutiveNetworkErrors = 0
        var absentFromQueueCount = 0
        var lastKnownStatus = GenerationJobStatus.QUEUED

        while (System.currentTimeMillis() < deadlineMs) {
            currentCoroutineContext().ensureActive()

            // Respect interruption/error already observed via live WebSocket or user interrupt for this prompt.
            val currentState = deps.generationOrchestrator.activeJobState.value
            if (currentState.comfyPromptId == comfyPromptId) {
                if (currentState.status == GenerationJobStatus.INTERRUPTED) {
                    return PollOutcome.Interrupted
                }
                if (currentState.status == GenerationJobStatus.FAILED && !currentState.errorMessage.isNullOrBlank()) {
                    return PollOutcome.Failed(currentState.errorMessage)
                }
            }

            // Differentiate WorkManager system stop (e.g. 10-min budget / OS constraint) from explicit user interrupt.
            if (isStopped) {
                return PollOutcome.RetryLater
            }

            val historyResult = deps.comfyUiRepository.fetchHistoryImages(server, comfyPromptId)
            if (historyResult.isSuccess) {
                consecutiveNetworkErrors = 0
                val images = historyResult.getOrNull().orEmpty()
                if (images.isNotEmpty()) {
                    return PollOutcome.OutputsReady(images)
                }
            } else {
                val err = historyResult.exceptionOrNull()
                if (isTerminalError(err)) {
                    return PollOutcome.Failed(UserErrorMapper.toUserMessage(err ?: Exception()))
                }
                consecutiveNetworkErrors++
                if (consecutiveNetworkErrors >= MAX_CONSECUTIVE_NETWORK_ERRORS) {
                    return PollOutcome.Failed(
                        UserErrorMapper.toUserMessage(
                            err ?: AppError.NetworkUnavailable(),
                        ),
                    )
                }
                delay(pollDelayMs)
                pollDelayMs = nextBackoffDelay(pollDelayMs)
                continue
            }

            val queueResult = deps.comfyUiRepository.fetchQueueStatus(server)
            if (queueResult.isSuccess) {
                consecutiveNetworkErrors = 0
                val queue = queueResult.getOrThrow()
                val isRunning = comfyPromptId in queue.runningPromptIds
                val isPending = comfyPromptId in queue.pendingPromptIds

                when {
                    isRunning -> {
                        absentFromQueueCount = 0
                        if (lastKnownStatus != GenerationJobStatus.RUNNING) {
                            lastKnownStatus = GenerationJobStatus.RUNNING
                            pollDelayMs = INITIAL_POLL_DELAY_MS
                        }
                        updateProgressStatus(
                            deps = deps,
                            comfyPromptId = comfyPromptId,
                            promptId = promptId,
                            promptTitle = promptTitle,
                            status = GenerationJobStatus.RUNNING,
                            statusText = applicationContext.getString(R.string.notification_generation_running),
                        )
                    }

                    isPending -> {
                        absentFromQueueCount = 0
                        lastKnownStatus = GenerationJobStatus.QUEUED
                        updateProgressStatus(
                            deps = deps,
                            comfyPromptId = comfyPromptId,
                            promptId = promptId,
                            promptTitle = promptTitle,
                            status = GenerationJobStatus.QUEUED,
                            statusText = applicationContext.getString(R.string.notification_generation_queued),
                        )
                    }

                    else -> {
                        absentFromQueueCount++
                        if (absentFromQueueCount >= ABSENT_CONFIRMATION_POLLS) {
                            // Perform one final history check after leaving the queue to cover flush lag.
                            val finalHistory = deps.comfyUiRepository.fetchHistoryImages(server, comfyPromptId)
                            if (finalHistory.isSuccess) {
                                val finalImages = finalHistory.getOrNull().orEmpty()
                                if (finalImages.isNotEmpty()) {
                                    return PollOutcome.OutputsReady(finalImages)
                                }
                                // Workflows with non-image outputs (audio/text/no SaveImage) still succeed cleanly.
                                val completedSuccess = runCatching {
                                    deps.comfyUiRepository.isHistoryCompletedSuccessfully(server, comfyPromptId)
                                        .getOrDefault(false)
                                }.getOrDefault(false)
                                if (completedSuccess) {
                                    return PollOutcome.OutputsReady(emptyList())
                                }
                                val latestState = deps.generationOrchestrator.activeJobState.value
                                return if (latestState.comfyPromptId == comfyPromptId &&
                                    latestState.status == GenerationJobStatus.FAILED &&
                                    !latestState.errorMessage.isNullOrBlank()
                                ) {
                                    PollOutcome.Failed(latestState.errorMessage)
                                } else {
                                    PollOutcome.Interrupted
                                }
                            } else {
                                val finalErr = finalHistory.exceptionOrNull()
                                if (isTerminalError(finalErr)) {
                                    return PollOutcome.Failed(UserErrorMapper.toUserMessage(finalErr ?: Exception()))
                                }
                            }
                        }
                    }
                }
            } else {
                val err = queueResult.exceptionOrNull()
                if (isTerminalError(err)) {
                    return PollOutcome.Failed(UserErrorMapper.toUserMessage(err ?: Exception()))
                }
                consecutiveNetworkErrors++
                if (consecutiveNetworkErrors >= MAX_CONSECUTIVE_NETWORK_ERRORS) {
                    return PollOutcome.Failed(
                        UserErrorMapper.toUserMessage(err ?: AppError.NetworkUnavailable()),
                    )
                }
            }

            delay(pollDelayMs)
            pollDelayMs = nextBackoffDelay(pollDelayMs)
        }

        return PollOutcome.Failed("后台生成等待超时，请检查 ComfyUI 服务端队列状态。")
    }

    private suspend fun downloadAndPersistOutputs(
        deps: GenerationWorkerDependencies,
        server: com.mokidor.atelierp.domain.model.ComfyServerConfig,
        comfyPromptId: String,
        promptId: String?,
        promptTitle: String,
        outputs: List<ComfyOutputImageRef>,
        markOutputNsfw: Boolean,
    ): List<String> {
        if (outputs.isEmpty()) return emptyList()

        updateProgressStatus(
            deps = deps,
            comfyPromptId = comfyPromptId,
            promptId = promptId,
            promptTitle = promptTitle,
            status = GenerationJobStatus.DOWNLOADING,
            statusText = applicationContext.getString(R.string.notification_generation_downloading),
            progressCurrent = 0,
            progressMax = outputs.size,
        )

        val savedPaths = mutableListOf<String>()
        outputs.forEachIndexed { index, imgRef ->
            currentCoroutineContext().ensureActive()

            val sourceRef = buildComfySourceRef(comfyPromptId, imgRef)

            // Idempotent deduplication: skip downloading if this ComfyUI output was already imported.
            val existing = deps.promptRepository.findImageBySourceRef(sourceRef)
            if (existing != null) {
                savedPaths.add(existing.localPath)
            } else {
                val downloadResult = deps.comfyUiRepository.downloadImageBytes(server, imgRef)
                val bytes = downloadResult.getOrElse { err ->
                    if (!isTerminalError(err) && runAttemptCount < MAX_DOWNLOAD_RETRY_ATTEMPTS) {
                        throw TransientDownloadRetryException(err)
                    }
                    throw err
                }
                val stored = deps.localImageStore.saveGeneratedImage(
                    bytes = bytes,
                    fileNameHint = imgRef.filename,
                )
                savedPaths.add(stored.localPath)

                if (!promptId.isNullOrBlank()) {
                    val promptImage = PromptImage(
                        id = UUID.randomUUID().toString(),
                        promptId = promptId,
                        localPath = stored.localPath,
                        sourceRef = sourceRef,
                        width = stored.width,
                        height = stored.height,
                        fileSize = stored.fileSize,
                        isCover = false,
                        createdAt = System.currentTimeMillis(),
                        isNsfw = markOutputNsfw,
                    )
                    deps.promptRepository.addImageToPrompt(
                        promptId = promptId,
                        image = promptImage,
                        setAsCoverIfFirst = true,
                    )
                }
            }

            updateProgressStatus(
                deps = deps,
                comfyPromptId = comfyPromptId,
                promptId = promptId,
                promptTitle = promptTitle,
                status = GenerationJobStatus.DOWNLOADING,
                statusText = applicationContext.getString(R.string.notification_generation_downloading),
                progressCurrent = index + 1,
                progressMax = outputs.size,
            )
        }
        return savedPaths
    }

    private suspend fun updateProgressStatus(
        deps: GenerationWorkerDependencies,
        comfyPromptId: String,
        promptId: String?,
        promptTitle: String,
        status: GenerationJobStatus,
        statusText: String,
        progressCurrent: Int = 0,
        progressMax: Int = 0,
    ) {
        deps.generationOrchestrator.onWorkerProgressUpdate(
            comfyPromptId = comfyPromptId,
            status = status,
            progressCurrent = progressCurrent,
            progressMax = progressMax,
        )

        val liveState = deps.generationOrchestrator.activeJobState.value
        val effectiveCurrent = if (liveState.comfyPromptId == comfyPromptId &&
            status == GenerationJobStatus.RUNNING &&
            progressMax == 0 &&
            liveState.progressMax > 0
        ) {
            liveState.progressCurrent
        } else {
            progressCurrent
        }
        val effectiveMax = if (liveState.comfyPromptId == comfyPromptId &&
            status == GenerationJobStatus.RUNNING &&
            progressMax == 0 &&
            liveState.progressMax > 0
        ) {
            liveState.progressMax
        } else {
            progressMax
        }

        setProgress(
            workDataOf(
                KEY_COMFY_PROMPT_ID to comfyPromptId,
                KEY_PROGRESS_STATUS to status.name,
                KEY_PROGRESS_CURRENT to effectiveCurrent,
                KEY_PROGRESS_MAX to effectiveMax,
            ),
        )

        GenerationNotificationHelper.showProgress(
            context = applicationContext,
            promptTitle = promptTitle,
            statusText = statusText,
            current = effectiveCurrent,
            max = effectiveMax,
            promptId = promptId,
        )
    }

    private fun isTerminalError(error: Throwable?): Boolean {
        val appError = error as? AppError ?: return false
        return when (appError) {
            is AppError.Unauthorized401,
            is AppError.Forbidden403,
            is AppError.ComfyNodeErrors400,
            is AppError.InvalidWorkflowJson,
            is AppError.UiWorkflowFormatError,
            is AppError.Unknown,
            -> true
            is AppError.NetworkUnavailable,
            is AppError.Timeout,
            is AppError.BadGateway502,
            is AppError.HttpError,
            is AppError.ParseError,
            -> false
        }
    }

    private fun nextBackoffDelay(currentMs: Long): Long =
        (currentMs + BACKOFF_STEP_MS).coerceAtMost(MAX_POLL_DELAY_MS)

    companion object {
        const val KEY_PROMPT_ID = "promptId"
        const val KEY_COMFY_PROMPT_ID = "comfyPromptId"
        const val KEY_SERVER_ID = "serverId"
        const val KEY_ACTUAL_SEED = "actualSeed"
        const val KEY_WRITE_BACK_SEED = "writeBackSeed"
        const val KEY_PROMPT_TITLE = "promptTitle"
        const val KEY_MARK_OUTPUT_NSFW = "markOutputNsfw"

        const val KEY_PROGRESS_STATUS = "progressStatus"
        const val KEY_PROGRESS_CURRENT = "progressCurrent"
        const val KEY_PROGRESS_MAX = "progressMax"
        const val KEY_SAVED_IMAGE_PATHS = "savedImagePaths"
        const val KEY_ERROR_MESSAGE = "errorMessage"

        const val WORK_TAG = "atelierp_generation"

        private const val INITIAL_POLL_DELAY_MS = 1_500L
        private const val BACKOFF_STEP_MS = 500L
        private const val MAX_POLL_DELAY_MS = 4_000L
        private const val ABSENT_CONFIRMATION_POLLS = 2
        private const val MAX_CONSECUTIVE_NETWORK_ERRORS = 12
        private const val MAX_DOWNLOAD_RETRY_ATTEMPTS = 3
        private const val MAX_POLL_DURATION_MS = 45L * 60L * 1_000L

        internal fun buildComfySourceRef(
            comfyPromptId: String,
            imageRef: ComfyOutputImageRef,
        ): String {
            val cleanSubfolder = imageRef.subfolder.trim().trim('/')
            val subPrefix = if (cleanSubfolder.isNotEmpty()) "$cleanSubfolder/" else ""
            return "comfyui://$comfyPromptId/$subPrefix${imageRef.filename}"
        }
    }
}
