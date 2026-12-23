package com.mokidor.atelierp.domain.comfyui

/**
 * Maps discovery/model type names to standard ComfyUI model directories,
 * with fuzzy matching against a server's reported downloader directory list.
 */
object ModelDirMapper {

    private data class DirRule(
        val canonicalDir: String,
        val typeKeywords: Set<String>,
        val dirAliases: List<String>,
    )

    private val rules = listOf(
        DirRule(
            canonicalDir = "loras",
            typeKeywords = setOf("lora", "locon", "dora", "lycoris", "loha", "lokr"),
            dirAliases = listOf("loras", "lora"),
        ),
        DirRule(
            canonicalDir = "checkpoints",
            typeKeywords = setOf("checkpoint", "checkpoints", "ckpt"),
            dirAliases = listOf("checkpoints", "checkpoint", "ckpt"),
        ),
        DirRule(
            canonicalDir = "diffusion_models",
            typeKeywords = setOf("unet", "diffusion", "diffusionmodel", "diffusionmodels", "dit"),
            dirAliases = listOf("diffusion_models", "unet", "unets", "diffusion"),
        ),
        DirRule(
            canonicalDir = "vae",
            typeKeywords = setOf("vae", "vaes"),
            dirAliases = listOf("vae", "vaes"),
        ),
        DirRule(
            canonicalDir = "controlnet",
            typeKeywords = setOf("controlnet", "controlnets", "t2iadapter"),
            dirAliases = listOf("controlnet", "controlnets"),
        ),
        DirRule(
            canonicalDir = "embeddings",
            typeKeywords = setOf("textualinversion", "embedding", "embeddings", "embed", "ti"),
            dirAliases = listOf("embeddings", "textual_inversion", "embedding"),
        ),
        DirRule(
            canonicalDir = "upscale_models",
            typeKeywords = setOf("upscaler", "upscalers", "upscale", "upscalemodel", "upscalemodels", "esrgan"),
            dirAliases = listOf("upscale_models", "upscalers", "upscale", "esrgan"),
        ),
        DirRule(
            canonicalDir = "text_encoders",
            typeKeywords = setOf("textencoder", "textencoders", "clip", "t5", "encoder"),
            dirAliases = listOf("text_encoders", "clip", "clips"),
        ),
        DirRule(
            canonicalDir = "hypernetworks",
            typeKeywords = setOf("hypernetwork", "hypernetworks"),
            dirAliases = listOf("hypernetworks", "hypernetwork"),
        ),
    )

    /**
     * Returns the canonical ComfyUI model directory name for a given [modelType].
     */
    fun defaultDirForModelType(modelType: String): String {
        val rule = findRule(modelType)
        return rule?.canonicalDir ?: "checkpoints"
    }

    /**
     * Resolves the best target directory for [modelType], preferring a fuzzy match inside
     * [availableDirs] (from the server's Colab Downloader capability) and falling back to
     * [defaultDirForModelType].
     */
    fun resolveTargetDir(
        modelType: String,
        availableDirs: List<String> = emptyList(),
    ): String {
        val rule = findRule(modelType)
        val aliases = rule?.dirAliases ?: listOf("checkpoints")
        val fallback = rule?.canonicalDir ?: "checkpoints"

        if (availableDirs.isEmpty()) return fallback
        return matchAvailableDir(aliases, availableDirs) ?: fallback
    }

    /**
     * Attempts to match [modelType] to one of the server's [availableDirs], or returns `null` if none match.
     */
    fun matchAvailableDir(
        modelType: String,
        availableDirs: List<String>,
    ): String? {
        if (availableDirs.isEmpty()) return null
        val rule = findRule(modelType) ?: return null
        return matchAvailableDir(rule.dirAliases, availableDirs)
    }

    private fun matchAvailableDir(aliases: List<String>, availableDirs: List<String>): String? {
        val cleanDirs = availableDirs.filter { it.isNotBlank() }
        if (cleanDirs.isEmpty()) return null

        // Pass 1: exact case-insensitive match on full dir string or last path segment.
        for (alias in aliases) {
            val aliasLower = alias.lowercase()
            cleanDirs.firstOrNull { dir ->
                val trimmed = dir.trim().trimEnd('/', '\\')
                val leaf = trimmed.substringAfterLast('/').substringAfterLast('\\')
                trimmed.equals(aliasLower, ignoreCase = true) ||
                    leaf.equals(aliasLower, ignoreCase = true)
            }?.let { return it }
        }

        // Pass 2: normalized token match (ignoring underscores, hyphens, spaces).
        for (alias in aliases) {
            val aliasNorm = normalizeToken(alias)
            cleanDirs.firstOrNull { dir ->
                val leaf = dir.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                normalizeToken(leaf) == aliasNorm
            }?.let { return it }
        }

        // Pass 3: substring containment on normalized leaf.
        for (alias in aliases) {
            val aliasNorm = normalizeToken(alias)
            if (aliasNorm.length < 3) continue
            cleanDirs.firstOrNull { dir ->
                val leafNorm = normalizeToken(
                    dir.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\'),
                )
                leafNorm.contains(aliasNorm) || aliasNorm.contains(leafNorm)
            }?.let { return it }
        }

        return null
    }

    private fun findRule(modelType: String): DirRule? {
        val norm = normalizeToken(modelType)
        if (norm.isEmpty()) return null

        // Exact keyword match first
        rules.firstOrNull { norm in it.typeKeywords }?.let { return it }

        // Substring fallback (e.g. "Diffusion Model (FP8)", "ControlNet Union", "RealESRGAN Upscaler")
        return rules.firstOrNull { rule ->
            rule.typeKeywords.any { kw -> kw.length >= 3 && norm.contains(kw) }
        }
    }

    private fun normalizeToken(raw: String): String =
        raw.lowercase().replace(Regex("""[^a-z0-9]"""), "")
}
