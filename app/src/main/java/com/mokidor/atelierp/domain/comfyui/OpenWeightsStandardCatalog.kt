package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry

data class ResolvedCatalogEntry(
    val entry: OpenWeightCatalogEntry,
    val downloadUrl: String,
    val suggestedSubdir: String = entry.suggestedSubdir,
    val resourceType: String = entry.resourceType,
    val fileName: String = entry.fileName,
    val isCustomOverride: Boolean = false,
)

/**
 * Tier 2 deterministic open-weights standard catalog for canonical ComfyUI companion models
 * (text encoders, VAEs, upscalers, and CLIP vision encoders).
 *
 * Resolves relative repository paths against [DependencySyncSettings.openWeightsHubBaseUrl]
 * (mirror-friendly), while giving [DependencySyncSettings.customCatalogOverrides] top priority.
 */
object OpenWeightsStandardCatalog {

    val builtInEntries: List<OpenWeightCatalogEntry> = listOf(
        // Text Encoders
        OpenWeightCatalogEntry(
            fileName = "qwen_3_4b.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "Comfy-Org/z_image_turbo/resolve/main/split_files/text_encoders/qwen_3_4b.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "clip_l.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "comfyanonymous/flux_text_encoders/resolve/main/clip_l.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "t5xxl_fp8_e4m3fn.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "comfyanonymous/flux_text_encoders/resolve/main/t5xxl_fp8_e4m3fn.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "t5xxl_fp8_e4m3fn_scaled.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "comfyanonymous/flux_text_encoders/resolve/main/t5xxl_fp8_e4m3fn_scaled.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "t5xxl_fp16.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "comfyanonymous/flux_text_encoders/resolve/main/t5xxl_fp16.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "umt5_xxl_fp8_e4m3fn_scaled.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/text_encoders/umt5_xxl_fp8_e4m3fn_scaled.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "qwen_2.5_vl_7b_fp8_scaled.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "Comfy-Org/Qwen-Image_ComfyUI/resolve/main/split_files/text_encoders/qwen_2.5_vl_7b_fp8_scaled.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "clip_g.safetensors",
            suggestedSubdir = "text_encoders",
            resourceType = "TextEncoder",
            repoPath = "Comfy-Org/stable-diffusion-3.5-fp8/resolve/main/text_encoders/clip_g.safetensors",
        ),
        // VAEs
        OpenWeightCatalogEntry(
            fileName = "ae.safetensors",
            suggestedSubdir = "vae",
            resourceType = "VAE",
            repoPath = "Comfy-Org/Lumina_Image_2.0_Repackaged/resolve/main/split_files/vae/ae.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "wan_2.1_vae.safetensors",
            suggestedSubdir = "vae",
            resourceType = "VAE",
            repoPath = "Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/vae/wan_2.1_vae.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "qwen_image_vae.safetensors",
            suggestedSubdir = "vae",
            resourceType = "VAE",
            repoPath = "Comfy-Org/Qwen-Image_ComfyUI/resolve/main/split_files/vae/qwen_image_vae.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "sdxl_vae.safetensors",
            suggestedSubdir = "vae",
            resourceType = "VAE",
            repoPath = "stabilityai/sdxl-vae/resolve/main/sdxl_vae.safetensors",
        ),
        // Upscale Models
        OpenWeightCatalogEntry(
            fileName = "4x-UltraSharp.pth",
            suggestedSubdir = "upscale_models",
            resourceType = "Upscaler",
            repoPath = "lokCX/4x-Ultrasharp/resolve/main/4x-UltraSharp.pth",
        ),
        OpenWeightCatalogEntry(
            fileName = "RealESRGAN_x4plus.pth",
            suggestedSubdir = "upscale_models",
            resourceType = "Upscaler",
            repoPath = "ai-forever/Real-ESRGAN/resolve/main/RealESRGAN_x4plus.pth",
        ),
        // CLIP Vision Companions
        OpenWeightCatalogEntry(
            fileName = "clip_vision_h.safetensors",
            suggestedSubdir = "clip_vision",
            resourceType = "CLIPVision",
            repoPath = "Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/clip_vision/clip_vision_h.safetensors",
        ),
        OpenWeightCatalogEntry(
            fileName = "sigclip_vision_patch14_384.safetensors",
            suggestedSubdir = "clip_vision",
            resourceType = "CLIPVision",
            repoPath = "Comfy-Org/sigclip_vision_384/resolve/main/sigclip_vision_patch14_384.safetensors",
        ),
    )

    private val builtInByBasename: Map<String, OpenWeightCatalogEntry> =
        builtInEntries.associateBy { normalizeBasename(it.fileName) }

    /**
     * Resolves [fileName] against user overrides first, then the built-in open-weights catalog.
     * Matches case-insensitively by basename (ignoring directory prefixes).
     */
    fun resolve(
        fileName: String,
        settings: DependencySyncSettings = DependencySyncSettings(),
    ): ResolvedCatalogEntry? {
        val targetBase = normalizeBasename(fileName)
        if (targetBase.isEmpty()) return null

        val overrideMatch = settings.customCatalogOverrides.firstOrNull { entry ->
            normalizeBasename(entry.fileName) == targetBase
        }
        if (overrideMatch != null) {
            return buildResolved(overrideMatch, settings, isCustomOverride = true)
        }

        val builtInMatch = builtInByBasename[targetBase] ?: return null
        return buildResolved(builtInMatch, settings, isCustomOverride = false)
    }

    fun normalizeBasename(rawFileName: String): String =
        rawFileName.trim().replace('\\', '/').substringAfterLast('/').trim().lowercase()

    private fun buildResolved(
        entry: OpenWeightCatalogEntry,
        settings: DependencySyncSettings,
        isCustomOverride: Boolean,
    ): ResolvedCatalogEntry? {
        val direct = entry.directUrl?.trim().orEmpty()
        val resolvedUrl = if (direct.isNotEmpty()) {
            direct
        } else {
            val base = settings.openWeightsHubBaseUrl.trim().trimEnd('/')
            val path = entry.repoPath.trim().trimStart('/')
            if (base.isEmpty() || path.isEmpty()) return null
            "$base/$path"
        }

        val canonicalSubdir = ModelDirMapper.normalizeSubdir(entry.suggestedSubdir)
            ?: entry.suggestedSubdir.trim().ifBlank {
                ModelDirMapper.defaultDirForModelType(entry.resourceType)
            }

        return ResolvedCatalogEntry(
            entry = entry,
            downloadUrl = resolvedUrl,
            suggestedSubdir = canonicalSubdir,
            resourceType = entry.resourceType,
            fileName = entry.fileName.trim(),
            isCustomOverride = isCustomOverride,
        )
    }
}
