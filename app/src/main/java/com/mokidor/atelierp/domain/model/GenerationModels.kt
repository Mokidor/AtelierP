package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class GenerationMode {
    Z_IMAGE_TURBO,
    FLUX_KREA,
    ANIME_SDXL_CHECKPOINT,
    GENERIC_DIT,
    CUSTOM_TEMPLATE,
}

@Serializable
data class WorkflowTemplate(
    val id: String,
    val name: String,
    val description: String = "",
    val apiPromptJson: String,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val contentFingerprint: String? = null,
)

@Serializable
data class GenerationRequest(
    val promptId: String? = null,
    val serverId: String,
    val mode: GenerationMode,
    val positivePrompt: String,
    val negativePrompt: String = "",
    val useNegativePrompt: Boolean = true,
    val unetName: String = "",
    val checkpointName: String = "",
    val clipName1: String = "",
    val clipName2: String = "",
    val useDualClip: Boolean = false,
    val clipType: String = "sd3",
    val vaeName: String = "",
    val clipSkip: Int = -1,
    val loras: List<LoraSpec> = emptyList(),
    val seed: String = "",
    val steps: Int = 20,
    val cfg: Double = 7.0,
    val sampler: String = "euler",
    val scheduler: String = "normal",
    val width: Int = 1024,
    val height: Int = 1024,
    val batchSize: Int = 1,
    val shift: Float? = null,
    val guidance: Float? = null,
    val inputImageLocalPath: String? = null,
    val uploadedImageName: String? = null,
    val denoise: Float = 0.75f,
    val customTemplateId: String? = null,
    val customTemplateJson: String? = null,
    val writeBackSeed: Boolean = false,
    val patchOriginalWorkflow: Boolean = true,
    val markOutputNsfw: Boolean = false,
)

@Serializable
enum class GenerationJobStatus {
    IDLE,
    UPLOADING,
    QUEUED,
    RUNNING,
    DOWNLOADING,
    SUCCEEDED,
    FAILED,
    INTERRUPTED,
}

@Serializable
data class GenerationJobState(
    val workId: String = "",
    val promptId: String? = null,
    val comfyPromptId: String? = null,
    val serverId: String = "",
    val status: GenerationJobStatus = GenerationJobStatus.IDLE,
    val progressCurrent: Int = 0,
    val progressMax: Int = 0,
    val currentNode: String = "",
    val savedImagePaths: List<String> = emptyList(),
    val actualSeed: String = "",
    val errorMessage: String? = null,
)

@Serializable
data class ComfyOutputImageRef(
    val filename: String,
    val subfolder: String = "",
    val type: String = "output",
)

@Serializable
data class UploadedImageRef(
    val name: String,
    val subfolder: String = "",
    val type: String = "input",
)

@Serializable
data class ComfyPromptSubmitResult(
    val promptId: String,
    val number: Int = 0,
)

sealed class ComfyWsEvent {
    data class Connected(val clientId: String) : ComfyWsEvent()
    data class Status(val queueRemaining: Int) : ComfyWsEvent()
    data class ExecutionStart(val promptId: String) : ComfyWsEvent()
    data class Executing(val promptId: String, val nodeId: String?) : ComfyWsEvent()
    data class Progress(
        val promptId: String,
        val nodeId: String,
        val value: Int,
        val max: Int,
    ) : ComfyWsEvent()
    data class Executed(
        val promptId: String,
        val nodeId: String,
        val images: List<ComfyOutputImageRef>,
    ) : ComfyWsEvent()
    data class ExecutionSuccess(val promptId: String) : ComfyWsEvent()
    data class ExecutionInterrupted(val promptId: String) : ComfyWsEvent()
    data class ExecutionError(
        val promptId: String,
        val nodeId: String = "",
        val nodeType: String = "",
        val exceptionMessage: String = "",
    ) : ComfyWsEvent()
    data class Disconnected(val reason: String? = null) : ComfyWsEvent()
}
