package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

enum class DependencyInstallStatus {
    INSTALLED,
    QUEUED,
    MISSING_WITH_URL,
    UNRESOLVED,
}

data class DependencyCheckItem(
    val resource: PromptResource,
    val subdir: String,
    val displayTypeZh: String,
    val status: DependencyInstallStatus,
    val matchedInstalledName: String? = null,
    val activeTaskId: String? = null,
)

data class ModelSyncSummary(
    val alreadyInstalled: List<DependencyCheckItem> = emptyList(),
    val alreadyQueued: List<DependencyCheckItem> = emptyList(),
    val triggered: List<DependencyCheckItem> = emptyList(),
    val unresolved: List<DependencyCheckItem> = emptyList(),
    val skippedReason: String? = null,
    val failedToTrigger: List<DependencyCheckItem> = emptyList(),
) {
    val allItems: List<DependencyCheckItem>
        get() = alreadyInstalled + alreadyQueued + triggered + failedToTrigger + unresolved

    val totalCount: Int
        get() = alreadyInstalled.size +
            alreadyQueued.size +
            triggered.size +
            failedToTrigger.size +
            unresolved.size

    val missingCount: Int
        get() = triggered.size + failedToTrigger.size + unresolved.size

    val isAllInstalled: Boolean
        get() = alreadyInstalled.isNotEmpty() &&
            alreadyQueued.isEmpty() &&
            triggered.isEmpty() &&
            failedToTrigger.isEmpty() &&
            unresolved.isEmpty()

    fun toUserSummaryMessage(collectedWithWorkflow: Boolean = true): String {
        val prefix = if (collectedWithWorkflow) "已收录原工作流" else ""
        val parts = mutableListOf<String>()

        if (triggered.isNotEmpty()) {
            val typeBadges = triggered
                .map { it.displayTypeZh.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("/")
            if (typeBadges.isNotEmpty()) {
                parts.add("已自动下载 ${triggered.size} 个缺失依赖（$typeBadges）")
            } else {
                parts.add("已自动下载 ${triggered.size} 个缺失依赖")
            }
        }

        val reason = skippedReason?.trim().orEmpty()
        if (failedToTrigger.isNotEmpty()) {
            if (reason.isNotEmpty()) {
                parts.add(reason)
            } else {
                parts.add("${failedToTrigger.size} 个缺失依赖提交下载失败")
            }
        }

        if (alreadyQueued.isNotEmpty()) {
            parts.add("${alreadyQueued.size} 个下载中")
        }

        if (alreadyInstalled.isNotEmpty()) {
            parts.add("${alreadyInstalled.size} 个已安装")
        }

        if (unresolved.isNotEmpty()) {
            parts.add("${unresolved.size} 个未解析")
        }

        if (failedToTrigger.isEmpty() && reason.isNotEmpty()) {
            parts.add(reason)
        }

        if (parts.isEmpty()) {
            return prefix.ifEmpty { "未检测到模型依赖" }
        }

        val body = parts.joinToString("，")
        return if (prefix.isNotEmpty()) "$prefix；$body" else body
    }
}

@Serializable
data class OpenWeightCatalogEntry(
    val fileName: String,
    val suggestedSubdir: String,
    val resourceType: String,
    val repoPath: String = "",
    val directUrl: String? = null,
)

@Serializable
data class DependencySyncSettings(
    val autoDownloadOnCollect: Boolean = true,
    val openWeightsHubBaseUrl: String = DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL,
    val weightsIndexHubBaseUrl: String = "",
    val customCatalogOverrides: List<OpenWeightCatalogEntry> = emptyList(),
) {
    companion object {
        const val DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL: String = "https://huggingface.co"
    }
}

data class ModelSyncNotice(
    val promptId: String,
    val message: String,
    val summary: ModelSyncSummary,
    val timestamp: Long = System.currentTimeMillis(),
)
