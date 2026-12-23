package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DuplicateMatchReason(val displayLabel: String) {
    CANONICAL_SOURCE_KEY("相同来源条目（跨镜像/NSFW 域名一致）"),
    NORMALIZED_SOURCE_URL("相同来源链接"),
    WORKFLOW_FINGERPRINT("相同 ComfyUI 工作流指纹"),
    TITLE_AND_POSITIVE("相同标题与正向提示词"),
}

data class DuplicateMatch(
    val existingPrompt: PromptEntry,
    val reason: DuplicateMatchReason,
)

@Serializable
enum class DuplicateResolutionAction {
    OPEN_EXISTING,
    OVERWRITE_AND_ENRICH,
    DELETE_EXISTING,
    INSERT_AS_NEW,
}

@Serializable
data class PromptDedupIndex(
    val id: String,
    val title: String,
    val canonicalSourceKey: String? = null,
    val normalizedSourceUrl: String = "",
    val workflowFingerprint: String? = null,
)

@Serializable
data class ComfyRemoteWorkflowInfo(
    val name: String,
    val path: String,
    val sizeBytes: Long = 0L,
    val modifiedAtEpochSec: Double? = null,
)

data class RemoteWorkflowConflict(
    val existingFiles: List<ComfyRemoteWorkflowInfo>,
    val targetFileName: String,
    val remoteItemId: String,
)
