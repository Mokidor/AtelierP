package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerResources

/**
 * Compares workflow dependencies against a ComfyUI server's installed [ServerResources] and
 * active [RemoteDownloadTask] queue to classify each dependency as INSTALLED, QUEUED,
 * MISSING_WITH_URL, or UNRESOLVED.
 */
object ComfyDependencyComparator {

    private val modelExtensions = listOf(
        ".safetensors",
        ".ckpt",
        ".gguf",
        ".pt",
        ".pth",
        ".bin",
        ".onnx",
    )

    private val failedStatusKeywords = listOf(
        "fail",
        "error",
        "cancel",
        "abort",
        "reject",
        "timeout",
        "失败",
        "错误",
        "取消",
        "超时",
        "中止",
        "拒绝",
    )

    private val terminalCompletedStatusKeywords = listOf(
        "下载完成",
        "已存在",
        "completed",
        "done",
        "skipped",
    )

    fun classify(
        resources: List<PromptResource>,
        serverResources: ServerResources,
        activeTasks: List<RemoteDownloadTask> = emptyList(),
    ): ModelSyncSummary {
        val alreadyInstalled = mutableListOf<DependencyCheckItem>()
        val alreadyQueued = mutableListOf<DependencyCheckItem>()
        val missingWithUrl = mutableListOf<DependencyCheckItem>()
        val unresolved = mutableListOf<DependencyCheckItem>()

        val inFlightTasks = activeTasks.filter {
            !isFailedStatus(it.status) && !isTerminalCompletedStatus(it.status)
        }

        for (resource in resources) {
            val subdir = resolveSubdir(resource)
            val displayTypeZh = ModelDirMapper.displayTypeZh(
                type = resource.type,
                suggestedSubdir = subdir,
            )

            val installedPool = installedPoolForSubdir(subdir, serverResources)
            val matchedInstalled = findInstalledMatch(resource, installedPool)
            if (matchedInstalled != null) {
                alreadyInstalled.add(
                    DependencyCheckItem(
                        resource = resource,
                        subdir = subdir,
                        displayTypeZh = displayTypeZh,
                        status = DependencyInstallStatus.INSTALLED,
                        matchedInstalledName = matchedInstalled,
                    ),
                )
                continue
            }

            val matchedTask = findActiveTaskMatch(resource, inFlightTasks)
            if (matchedTask != null) {
                alreadyQueued.add(
                    DependencyCheckItem(
                        resource = resource,
                        subdir = subdir,
                        displayTypeZh = displayTypeZh,
                        status = DependencyInstallStatus.QUEUED,
                        activeTaskId = matchedTask.id,
                    ),
                )
                continue
            }

            if (!resource.downloadUrl.isNullOrBlank()) {
                missingWithUrl.add(
                    DependencyCheckItem(
                        resource = resource,
                        subdir = subdir,
                        displayTypeZh = displayTypeZh,
                        status = DependencyInstallStatus.MISSING_WITH_URL,
                    ),
                )
            } else {
                unresolved.add(
                    DependencyCheckItem(
                        resource = resource,
                        subdir = subdir,
                        displayTypeZh = displayTypeZh,
                        status = DependencyInstallStatus.UNRESOLVED,
                    ),
                )
            }
        }

        return ModelSyncSummary(
            alreadyInstalled = alreadyInstalled,
            alreadyQueued = alreadyQueued,
            triggered = missingWithUrl,
            unresolved = unresolved,
        )
    }

    fun resolveSubdir(resource: PromptResource): String {
        val inferred = ModelDirMapper.inferSubdirFromMetadata(
            type = resource.type,
            fileName = resource.fileName,
            modelName = resource.name,
            suggestedSubdir = resource.suggestedSubdir,
        )
        if (inferred != "checkpoints") return inferred

        val fromSuggested = resource.suggestedSubdir
            ?.takeIf { it.isNotBlank() }
            ?.let(ModelDirMapper::normalizeSubdir)
        if (fromSuggested != null) return fromSuggested

        val fromType = resource.type
            .takeIf { it.isNotBlank() }
            ?.let(ModelDirMapper::normalizeSubdir)
        if (fromType != null) return fromType

        return resource.suggestedSubdir?.trim()?.takeIf { it.isNotEmpty() }
            ?: inferred
    }

    fun isFailedStatus(status: String): Boolean {
        val norm = status.trim().lowercase()
        if (norm.isEmpty()) return false
        return failedStatusKeywords.any { keyword -> norm.contains(keyword) }
    }

    fun isTerminalCompletedStatus(status: String): Boolean {
        val norm = status.trim().lowercase()
        if (norm.isEmpty()) return false
        return terminalCompletedStatusKeywords.any { keyword -> norm.contains(keyword) }
    }

    fun normalizeBasename(raw: String): String =
        raw.trim().replace('\\', '/').substringAfterLast('/').trim().lowercase()

    fun normalizeStem(raw: String): String {
        val base = normalizeBasename(raw)
        for (ext in modelExtensions) {
            if (base.endsWith(ext) && base.length > ext.length) {
                return base.substring(0, base.length - ext.length)
            }
        }
        return base
    }

    private fun installedPoolForSubdir(subdir: String, server: ServerResources): List<String> =
        when (subdir) {
            "checkpoints" -> server.checkpoints + server.diffusionModels
            "diffusion_models" -> server.diffusionModels + server.checkpoints
            "text_encoders", "clip" -> server.textEncoders + server.clips
            "vae" -> server.vaes
            "loras" -> server.loras
            "controlnet" -> server.controlnets
            "upscale_models" -> server.upscaleModels
            "clip_vision" -> server.clipVisions
            "embeddings" -> server.embeddings
            else -> server.checkpoints + server.diffusionModels
        }

    private fun findInstalledMatch(
        resource: PromptResource,
        installedPool: List<String>,
    ): String? {
        if (installedPool.isEmpty()) return null
        val candidates = candidateNames(resource)
        if (candidates.isEmpty()) return null

        val nonBlankInstalled = installedPool.filter { it.isNotBlank() }
        if (nonBlankInstalled.isEmpty()) return null

        // Pass 1: exact normalized path (backslash == forward slash, case-insensitive)
        for (candidate in candidates) {
            val candPath = normalizePath(candidate)
            nonBlankInstalled.firstOrNull { normalizePath(it) == candPath }?.let { return it }
        }

        // Pass 2: exact normalized basename (ignoring directory prefixes & case)
        for (candidate in candidates) {
            val candBase = normalizeBasename(candidate)
            if (candBase.isEmpty()) continue
            nonBlankInstalled.firstOrNull { normalizeBasename(it) == candBase }?.let { return it }
        }

        // Pass 3: extension-less stem fallback for ComfyUI lists / extensionless metadata
        for (candidate in candidates) {
            val candStem = normalizeStem(candidate)
            if (candStem.isEmpty()) continue
            nonBlankInstalled.firstOrNull { normalizeStem(it) == candStem }?.let { return it }
        }

        return null
    }

    private fun findActiveTaskMatch(
        resource: PromptResource,
        activeTasks: List<RemoteDownloadTask>,
    ): RemoteDownloadTask? {
        if (activeTasks.isEmpty()) return null

        val resUrl = resource.downloadUrl?.let(::normalizeUrl).orEmpty()
        val resBasenames = candidateNames(resource)
            .map(::normalizeBasename)
            .filter { it.isNotEmpty() }
            .toSet()
        val resStems = candidateNames(resource)
            .map(::normalizeStem)
            .filter { it.isNotEmpty() }
            .toSet()

        // Pass 1: direct downloadUrl match
        if (resUrl.isNotEmpty()) {
            activeTasks.firstOrNull { task ->
                val taskUrl = normalizeUrl(task.url)
                taskUrl.isNotEmpty() && taskUrl == resUrl
            }?.let { return it }
        }

        // Pass 2: basename match against task.filename or URL path leaf
        if (resBasenames.isNotEmpty()) {
            activeTasks.firstOrNull { task ->
                val taskBase = extractTaskBasename(task)
                taskBase.isNotEmpty() && taskBase in resBasenames
            }?.let { return it }
        }

        // Pass 3: stem fallback against task.filename (when either lacks an extension)
        if (resStems.isNotEmpty()) {
            activeTasks.firstOrNull { task ->
                val taskRaw = task.filename.trim().ifBlank { extractFilenameFromUrl(task.url) }
                val taskStem = normalizeStem(taskRaw)
                taskStem.isNotEmpty() && taskStem in resStems
            }?.let { return it }
        }

        return null
    }

    private fun candidateNames(resource: PromptResource): List<String> =
        listOf(resource.fileName, resource.name)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun extractTaskBasename(task: RemoteDownloadTask): String {
        val raw = task.filename.trim().ifBlank { extractFilenameFromUrl(task.url) }
        return normalizeBasename(raw)
    }

    private fun extractFilenameFromUrl(url: String): String {
        val clean = url.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        if (clean.isEmpty()) return ""
        val leaf = clean.substringAfterLast('/')
        return if (hasModelExtension(leaf)) leaf else ""
    }

    private fun hasModelExtension(name: String): Boolean {
        val lower = name.trim().lowercase()
        return modelExtensions.any { lower.endsWith(it) }
    }

    private fun normalizePath(raw: String): String =
        raw.trim().replace('\\', '/').trimStart('/').lowercase()

    private fun normalizeUrl(raw: String): String =
        raw.trim().trimEnd('/')
}
