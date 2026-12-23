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
            canonicalDir = "clip_vision",
            typeKeywords = setOf("clipvision", "clipvisions", "sigclip", "siglip", "visionencoder"),
            dirAliases = listOf("clip_vision", "clipvision", "clip_visions"),
        ),
        DirRule(
            canonicalDir = "text_encoders",
            typeKeywords = setOf("textencoder", "textencoders", "clip", "clips", "t5", "umt5", "encoder"),
            dirAliases = listOf("text_encoders", "text_encoder", "clip", "clips"),
        ),
        DirRule(
            canonicalDir = "hypernetworks",
            typeKeywords = setOf("hypernetwork", "hypernetworks"),
            dirAliases = listOf("hypernetworks", "hypernetwork"),
        ),
    )

    private val clipVisionRegex = Regex(
        """(?i)(?:clip[-_ ]?vision|siglip|sigclip|vision[-_ ]?encoder)""",
    )

    private val textEncoderRegex = Regex(
        """(?i)(?:text[-_ ]?encoder|umt5|t5[-_ ]?xxl|t5[-_ ]?fp(?:8|16|32)|flan[-_ ]?t5|pile[-_ ]?t5|google[-_ ]?t5|qwen[-_ ]?3(?:\b|[^a-z0-9]|[_-]|b)|qwen[-_ ]?2(?:\.5)?(?:[-_ ]?vl)?|qwen[-_ ]?vl|qwen[-_ ]?encoder|(?:^|[^a-z])gemma(?:$|[^a-z]|\d)|(?:^|[^a-z])llama(?:$|[^a-z]|\d)|clip[-_ ]?[lgh](?:$|[^a-z])|open[-_ ]?clip|long[-_ ]?clip|(?:^|[^a-z])clip(?:$|[^a-z]))""",
    )

    private val bakedVaeStripRegex = Regex("""(?i)(?:baked|with|no)[-_ ]?vae""")
    private val vaeWordRegex = Regex("""(?i)(?:(?:^|[^a-z])vaes?(?:$|[^a-z]|\d)|[-_]vae|vae[-_])""")
    private val vaeCamelRegex = Regex("""VAE""")
    private val aeExactBasenames = setOf(
        "ae.safetensors",
        "ae.pt",
        "ae.ckpt",
        "ae.bin",
        "ae.gguf",
    )

    private val loraWordRegex = Regex("""(?i)(?:^|[^a-z])(?:loras?|locon|dora|lycoris)(?:$|[^a-z]|\d)""")
    private val loraCamelRegex = Regex("""(?:LoRA|LoCon|DoRA|LyCORIS)""")
    private val controlNetRegex = Regex("""(?i)(?:control[-_ ]?net|t2i[-_ ]?adapter)""")
    private val upscalerRegex = Regex("""(?i)(?:upscal|esrgan|ultrasharp|remacri|nmkd|swinir)""")
    private val embeddingRegex = Regex("""(?i)(?:embedding|textual[-_ ]?inversion)""")

    private val newArchDiffusionRegexes: List<Regex> = listOf(
        Regex("""(?i)(?:^|[^a-z])moss(?:$|[^a-z]|image|dit|gen|v\d|\d)"""),
        Regex("""(?i)(?:^|[^a-z])anima(?!te|ti|l)"""),
        Regex("""(?i)(?:^|[^a-z])chroma(?:$|[^a-z]|unlocked|hd|v\d|\d)"""),
        Regex("""(?i)(?:^|[^a-z])hidream"""),
        Regex("""(?i)(?:^|[^a-z])lumina(?:$|[^a-z]|image|\d)"""),
        Regex("""(?i)(?:^|[^a-z])ltx(?:v|[-_ ]?video|[-_ ]?2)"""),
        Regex("""(?i)(?:^|[^a-z])minimax"""),
        Regex("""(?i)(?:^|[^a-z])ernie(?:$|[^a-z]|image|gen|\d)"""),
        Regex("""(?i)(?:^|[^a-z])flux[.\-_ ]?[23](?:$|[^0-9])"""),
        Regex("""(?i)(?:^|[^a-z])krea(?:$|[^a-z]|\d)"""),
        Regex("""(?i)(?:^|[^a-z])z[-_ ]?image"""),
        Regex("""(?i)(?:^|[^a-z])wan(?:[\s._-]*(?:video|2|1|t2v|i2v|fun|vace|animate|14b|1\.3b|5b)|$|[^a-z])"""),
        Regex("""(?i)(?:^|[^a-z])qwen[-_ ]?image"""),
    )

    private val unetOrDiffusionFileRegex = Regex(
        """(?i)(?:(?:^|[^a-z])unet(?:$|[^a-z]|\d)|diffusion[-_ ]?model)""",
    )

    /**
     * Infers the canonical ComfyUI `models/<subdir>` directory using rich metadata
     * (`type`, `fileName`, `modelName`, `baseModel`, and optional `suggestedSubdir`) with
     * new-architecture routing for modern DiT/video/LLM-encoded models:
     * 1. `clip_vision` / `siglip` / `sigclip` -> `"clip_vision"`
     * 2. `text_encoder` / `umt5` / `t5xxl` / `t5_xxl` / `qwen_3` / `qwen_2.5_vl` / `qwen2` /
     *    `gemma` / `llama` / `clip_l` / `clip_g` / `TextEncoder` / `CLIP` -> `"text_encoders"`
     * 3. `vae` / `_vae` / `ae.safetensors` -> `"vae"`
     * 4. `lora` / `locon` / `dora` -> `"loras"`
     * 5. `controlnet` -> `"controlnet"`
     * 6. `upscale` / `esrgan` / `ultrasharp` -> `"upscale_models"`
     * 7. `embedding` / `textualinversion` -> `"embeddings"`
     * 8. New-architecture diffusion weights (`MOSS`, `Anima`, `Chroma`, `HiDream`, `Lumina`,
     *    `LTXV`, `MiniMax`, `Ernie`, `Flux.2`, `Flux.3`, `Krea`, `ZImage`, `Wan`, `Qwen-Image`,
     *    `UNET`, `Diffusion`) -> `"diffusion_models"`
     * 9. Standard `Checkpoint` -> `"checkpoints"`
     */
    fun inferSubdirFromMetadata(
        type: String,
        fileName: String = "",
        modelName: String = "",
        baseModel: String = "",
        suggestedSubdir: String? = null,
    ): String {
        val cleanType = type.trim()
        val cleanFileName = fileName.trim()
        val cleanModelName = modelName.trim()
        val cleanBaseModel = baseModel.trim()

        val normalizedSuggested = suggestedSubdir
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::normalizeSubdir)
        if (normalizedSuggested != null && normalizedSuggested != "checkpoints") {
            return normalizedSuggested
        }

        val typeRuleDir = cleanType.takeIf { it.isNotEmpty() }?.let(::findRule)?.canonicalDir
        val fileAndModelText = listOf(cleanFileName, cleanModelName)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val fullText = listOf(cleanFileName, cleanModelName, cleanBaseModel, cleanType)
            .filter { it.isNotEmpty() }
            .joinToString(" ")

        // 1. CLIP Vision
        if (typeRuleDir == "clip_vision" || clipVisionRegex.containsMatchIn(fullText)) {
            return "clip_vision"
        }

        // 2. Text Encoders
        if (typeRuleDir == "text_encoders" || textEncoderRegex.containsMatchIn(fullText)) {
            return "text_encoders"
        }

        // 3. VAE
        if (typeRuleDir == "vae" || isVaeMetadata(cleanFileName, cleanModelName)) {
            return "vae"
        }

        // 4. LoRA / LoCon / DoRA
        if (typeRuleDir == "loras" || isLoraMetadata(fileAndModelText)) {
            return "loras"
        }

        // 5. ControlNet
        if (typeRuleDir == "controlnet" || controlNetRegex.containsMatchIn(fileAndModelText)) {
            return "controlnet"
        }

        // 6. Upscale Models
        if (typeRuleDir == "upscale_models" || upscalerRegex.containsMatchIn(fileAndModelText)) {
            return "upscale_models"
        }

        // 7. Embeddings / TextualInversion
        if (typeRuleDir == "embeddings" || embeddingRegex.containsMatchIn(fileAndModelText)) {
            return "embeddings"
        }

        // 8. New-architecture diffusion weights -> diffusion_models
        if (
            typeRuleDir == "diffusion_models" ||
            isNewArchDiffusionMetadata(cleanFileName, cleanModelName, cleanBaseModel)
        ) {
            return "diffusion_models"
        }

        // 9. Preserve hypernetworks or fall back to standard checkpoints
        if (typeRuleDir == "hypernetworks") {
            return "hypernetworks"
        }
        return "checkpoints"
    }

    /**
     * Returns the canonical ComfyUI model directory name for a given [modelType].
     */
    fun defaultDirForModelType(modelType: String): String {
        val rule = findRule(modelType)
        return rule?.canonicalDir ?: "checkpoints"
    }

    /**
     * Normalizes a raw directory or model-type hint (including paths such as `models/text_encoders`
     * or aliases such as `clip` / `unet`) into a canonical ComfyUI `models/<subdir>` name,
     * or returns `null` if [rawDirOrType] does not match a known category.
     */
    fun normalizeSubdir(rawDirOrType: String): String? {
        val trimmed = rawDirOrType.trim().trimEnd('/', '\\')
        if (trimmed.isEmpty()) return null
        val leaf = trimmed.substringAfterLast('/').substringAfterLast('\\')
        return findRule(leaf)?.canonicalDir ?: findRule(trimmed)?.canonicalDir
    }

    /**
     * Returns the standardized Chinese UI badge for a dependency's [type] and/or [suggestedSubdir].
     */
    fun displayTypeZh(type: String, suggestedSubdir: String? = null): String {
        val canonicalDir = suggestedSubdir?.takeIf { it.isNotBlank() }?.let(::normalizeSubdir)
            ?: normalizeSubdir(type)
        return when (canonicalDir) {
            "checkpoints" -> "底模"
            "diffusion_models" -> "扩散模型"
            "text_encoders" -> "文本编码器"
            "vae" -> "VAE"
            "loras" -> "LoRA"
            "controlnet" -> "ControlNet"
            "upscale_models" -> "放大模型"
            "clip_vision" -> "CLIP Vision"
            "embeddings" -> "Embedding"
            "hypernetworks" -> "Hypernetwork"
            else -> type.trim().ifBlank { "模型" }
        }
    }

    /**
     * Resolves the best target directory for [modelType] (and optional [fileName], [modelName],
     * [baseModel], [suggestedSubdir]), preferring a fuzzy match inside [availableDirs] (from the
     * server's Colab Downloader capability) and falling back to the inferred canonical subdir.
     */
    fun resolveTargetDir(
        modelType: String,
        availableDirs: List<String> = emptyList(),
        fileName: String = "",
        modelName: String = "",
        baseModel: String = "",
        suggestedSubdir: String? = null,
    ): String {
        val hasExtraMetadata = fileName.isNotBlank() ||
            modelName.isNotBlank() ||
            baseModel.isNotBlank() ||
            !suggestedSubdir.isNullOrBlank()
        val inferredSubdir = if (hasExtraMetadata) {
            inferSubdirFromMetadata(
                type = modelType,
                fileName = fileName,
                modelName = modelName,
                baseModel = baseModel,
                suggestedSubdir = suggestedSubdir,
            )
        } else {
            findRule(modelType)?.canonicalDir ?: inferSubdirFromMetadata(
                type = modelType,
                modelName = modelType,
            )
        }

        val rule = findRule(inferredSubdir) ?: findRule(modelType)
        val aliases = rule?.dirAliases ?: listOf(inferredSubdir)
        val fallback = rule?.canonicalDir ?: inferredSubdir

        if (availableDirs.isEmpty()) return fallback
        return matchAvailableDir(aliases, availableDirs, expectedCanonicalDir = rule?.canonicalDir) ?: fallback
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
        return matchAvailableDir(rule.dirAliases, availableDirs, expectedCanonicalDir = rule.canonicalDir)
    }

    val CANONICAL_SUBDIRS: Set<String> = setOf(
        "checkpoints",
        "diffusion_models",
        "text_encoders",
        "clip",
        "vae",
        "loras",
        "controlnet",
        "upscale_models",
        "clip_vision",
        "embeddings",
    )

    val ALLOWED_MODEL_EXTENSIONS: Set<String> = setOf(
        "safetensors",
        "ckpt",
        "gguf",
        "pt",
        "pth",
        "bin",
        "sft",
        "onnx",
    )

    private val NORMALIZE_REGEX = Regex("""[^a-z0-9]""")

    /**
     * Returns `true` only when [raw] is a single safe directory token (no path separators,
     * traversal segments, colons, or control characters) whose lowercase name is in [CANONICAL_SUBDIRS].
     */
    fun isSafeSubdirToken(raw: String): Boolean {
        if (raw.any { it.isISOControl() }) return false
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed == "." || trimmed == ".." || trimmed.contains("..")) return false
        if (trimmed.any { ch -> ch == '/' || ch == '\\' || ch == ':' }) {
            return false
        }
        return trimmed.lowercase() in CANONICAL_SUBDIRS
    }

    /**
     * Validates and normalizes [raw] into a safe ComfyUI model subdirectory.
     *
     * Never returns `..` or raw untrusted paths: rejects traversal segments, colons, control
     * characters, and non-canonical directories. When [availableDirs] is non-empty, requires a
     * match against sanitized entries in [availableDirs].
     */
    fun sanitizeSafeSubdir(
        raw: String?,
        availableDirs: List<String> = emptyList(),
    ): String? {
        if (raw == null || raw.any { it.isISOControl() }) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val canonical = extractSafeCanonicalSubdir(trimmed) ?: return null

        if (availableDirs.isEmpty()) {
            return canonical
        }

        val safeAvailable = availableDirs
            .filterNot { it.any(Char::isISOControl) }
            .map { it.trim() }
            .filter { entry -> extractSafeCanonicalSubdir(entry) != null }
        if (safeAvailable.isEmpty()) return null

        val rule = findRule(canonical)
        val aliases = rule?.dirAliases ?: listOf(canonical)
        return matchAvailableDir(aliases, safeAvailable, expectedCanonicalDir = rule?.canonicalDir)
    }

    /**
     * Returns `true` only when [raw] is a safe bare model filename (no `/`, `\`, `..`, `:`, or
     * control characters) with an extension in [ALLOWED_MODEL_EXTENSIONS].
     */
    fun isSafeModelFileName(raw: String?): Boolean {
        if (raw == null || raw.any { it.isISOControl() }) return false
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed == "." || trimmed == ".." || trimmed.contains("..")) return false
        if (trimmed.any { ch -> ch == '/' || ch == '\\' || ch == ':' }) {
            return false
        }
        val lastDot = trimmed.lastIndexOf('.')
        if (lastDot <= 0 || lastDot == trimmed.lastIndex) return false
        val ext = trimmed.substring(lastDot + 1).lowercase()
        return ext in ALLOWED_MODEL_EXTENSIONS
    }

    private fun extractSafeCanonicalSubdir(raw: String): String? {
        if (raw.any { it.isISOControl() }) return null
        val trimmed = raw.trim().trimEnd('/', '\\')
        if (trimmed.isEmpty()) return null
        if (trimmed.any { ch -> ch == ':' }) return null
        val segments = trimmed.split('/', '\\')
        if (segments.any { seg -> seg.isEmpty() || seg == "." || seg == ".." || seg.contains("..") }) {
            return null
        }
        val leaf = when (segments.size) {
            1 -> segments[0]
            2 -> if (segments[0].equals("models", ignoreCase = true)) segments[1] else return null
            else -> return null
        }
        val normalized = normalizeSubdir(leaf)?.takeIf { it in CANONICAL_SUBDIRS }
        if (normalized != null) return normalized
        return leaf.lowercase().takeIf { it in CANONICAL_SUBDIRS }
    }

    private fun isVaeMetadata(fileName: String, modelName: String): Boolean {
        val base = fileName.replace('\\', '/').substringAfterLast('/').trim().lowercase()
        if (base in aeExactBasenames) return true
        val combined = listOf(fileName, modelName).filter { it.isNotEmpty() }.joinToString(" ")
        if (combined.isEmpty()) return false
        val stripped = bakedVaeStripRegex.replace(combined, " ")
        return vaeWordRegex.containsMatchIn(stripped) || vaeCamelRegex.containsMatchIn(stripped)
    }

    private fun isLoraMetadata(fileAndModelText: String): Boolean {
        if (fileAndModelText.isEmpty()) return false
        return loraWordRegex.containsMatchIn(fileAndModelText) ||
            loraCamelRegex.containsMatchIn(fileAndModelText)
    }

    private fun isNewArchDiffusionMetadata(
        fileName: String,
        modelName: String,
        baseModel: String,
    ): Boolean {
        if (baseModel.equals("Qwen", ignoreCase = true)) return true
        val fileAndModelText = listOf(fileName, modelName).filter { it.isNotEmpty() }.joinToString(" ")
        if (fileAndModelText.isNotEmpty() && unetOrDiffusionFileRegex.containsMatchIn(fileAndModelText)) {
            return true
        }
        val combined = listOf(fileName, modelName, baseModel)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (combined.isEmpty()) return false
        return newArchDiffusionRegexes.any { it.containsMatchIn(combined) }
    }

    private fun matchAvailableDir(
        aliases: List<String>,
        availableDirs: List<String>,
        expectedCanonicalDir: String? = null,
    ): String? {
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
            if (aliasNorm.isEmpty()) continue
            cleanDirs.firstOrNull { dir ->
                val leaf = dir.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                val leafNorm = normalizeToken(leaf)
                leafNorm.isNotEmpty() && leafNorm == aliasNorm
            }?.let { return it }
        }

        // Pass 3: substring containment on normalized leaf (never hijacking a dir owned by another canonical category).
        for (alias in aliases) {
            val aliasNorm = normalizeToken(alias)
            if (aliasNorm.length < 3) continue
            cleanDirs.firstOrNull { dir ->
                val leaf = dir.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                val leafNorm = normalizeToken(leaf)
                if (leafNorm.isEmpty()) return@firstOrNull false
                if (expectedCanonicalDir != null) {
                    val exactOwner = rules.firstOrNull { leafNorm in it.typeKeywords }?.canonicalDir
                    if (exactOwner != null && exactOwner != expectedCanonicalDir) {
                        return@firstOrNull false
                    }
                }
                leafNorm.contains(aliasNorm) || aliasNorm.contains(leafNorm)
            }?.let { return it }
        }

        return null
    }

    private fun findRule(modelType: String): DirRule? {
        val trimmed = modelType.trim().trimEnd('/', '\\')
        if (trimmed.isEmpty()) return null
        val leaf = trimmed.substringAfterLast('/').substringAfterLast('\\')
        val normLeaf = normalizeToken(leaf)
        if (normLeaf.isNotEmpty()) {
            rules.firstOrNull { normLeaf in it.typeKeywords }?.let { return it }
        }

        val norm = normalizeToken(trimmed)
        if (norm.isEmpty()) return null

        // Exact keyword match first
        rules.firstOrNull { norm in it.typeKeywords }?.let { return it }

        // Substring fallback (e.g. "Diffusion Model (FP8)", "ControlNet Union", "RealESRGAN Upscaler")
        return rules.firstOrNull { rule ->
            rule.typeKeywords.any { kw -> kw.length >= 3 && norm.contains(kw) }
        }
    }

    private fun normalizeToken(raw: String): String =
        raw.lowercase().replace(NORMALIZE_REGEX, "")
}
