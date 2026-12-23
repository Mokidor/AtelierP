package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OpenWeightsStandardCatalogTest {

    @Test
    fun `resolves all canonical built-in open weights with default hub base URL`() {
        val defaults = DependencySyncSettings()
        val expected = mapOf(
            "qwen_3_4b.safetensors" to ("text_encoders" to "https://huggingface.co/Comfy-Org/z_image_turbo/resolve/main/split_files/text_encoders/qwen_3_4b.safetensors"),
            "clip_l.safetensors" to ("text_encoders" to "https://huggingface.co/comfyanonymous/flux_text_encoders/resolve/main/clip_l.safetensors"),
            "t5xxl_fp8_e4m3fn.safetensors" to ("text_encoders" to "https://huggingface.co/comfyanonymous/flux_text_encoders/resolve/main/t5xxl_fp8_e4m3fn.safetensors"),
            "t5xxl_fp8_e4m3fn_scaled.safetensors" to ("text_encoders" to "https://huggingface.co/comfyanonymous/flux_text_encoders/resolve/main/t5xxl_fp8_e4m3fn_scaled.safetensors"),
            "t5xxl_fp16.safetensors" to ("text_encoders" to "https://huggingface.co/comfyanonymous/flux_text_encoders/resolve/main/t5xxl_fp16.safetensors"),
            "umt5_xxl_fp8_e4m3fn_scaled.safetensors" to ("text_encoders" to "https://huggingface.co/Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/text_encoders/umt5_xxl_fp8_e4m3fn_scaled.safetensors"),
            "qwen_2.5_vl_7b_fp8_scaled.safetensors" to ("text_encoders" to "https://huggingface.co/Comfy-Org/Qwen-Image_ComfyUI/resolve/main/split_files/text_encoders/qwen_2.5_vl_7b_fp8_scaled.safetensors"),
            "clip_g.safetensors" to ("text_encoders" to "https://huggingface.co/Comfy-Org/stable-diffusion-3.5-fp8/resolve/main/text_encoders/clip_g.safetensors"),
            "ae.safetensors" to ("vae" to "https://huggingface.co/Comfy-Org/Lumina_Image_2.0_Repackaged/resolve/main/split_files/vae/ae.safetensors"),
            "wan_2.1_vae.safetensors" to ("vae" to "https://huggingface.co/Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/vae/wan_2.1_vae.safetensors"),
            "qwen_image_vae.safetensors" to ("vae" to "https://huggingface.co/Comfy-Org/Qwen-Image_ComfyUI/resolve/main/split_files/vae/qwen_image_vae.safetensors"),
            "sdxl_vae.safetensors" to ("vae" to "https://huggingface.co/stabilityai/sdxl-vae/resolve/main/sdxl_vae.safetensors"),
            "4x-UltraSharp.pth" to ("upscale_models" to "https://huggingface.co/lokCX/4x-Ultrasharp/resolve/main/4x-UltraSharp.pth"),
            "RealESRGAN_x4plus.pth" to ("upscale_models" to "https://huggingface.co/ai-forever/Real-ESRGAN/resolve/main/RealESRGAN_x4plus.pth"),
            "clip_vision_h.safetensors" to ("clip_vision" to "https://huggingface.co/Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/clip_vision/clip_vision_h.safetensors"),
            "sigclip_vision_patch14_384.safetensors" to ("clip_vision" to "https://huggingface.co/Comfy-Org/sigclip_vision_384/resolve/main/sigclip_vision_patch14_384.safetensors"),
        )

        for ((fileName, pair) in expected) {
            val resolved = OpenWeightsStandardCatalog.resolve(fileName, defaults)
            assertNotNull(resolved, "Expected built-in catalog entry for $fileName")
            assertEquals(pair.first, resolved!!.suggestedSubdir, "Subdir mismatch for $fileName")
            assertEquals(pair.second, resolved.downloadUrl, "URL mismatch for $fileName")
            assertFalse(resolved.isCustomOverride)
        }
    }

    @Test
    fun `matches case-insensitively and ignores subdirectory prefixes`() {
        val resolvedUnix = OpenWeightsStandardCatalog.resolve("flux/text_encoders/T5XXL_FP8_E4M3FN.safetensors")
        val resolvedWin = OpenWeightsStandardCatalog.resolve("vae\\AE.SAFETENSORS")

        assertNotNull(resolvedUnix)
        assertEquals("text_encoders", resolvedUnix!!.suggestedSubdir)
        assertTrue(resolvedUnix.downloadUrl.endsWith("/t5xxl_fp8_e4m3fn.safetensors"))

        assertNotNull(resolvedWin)
        assertEquals("vae", resolvedWin!!.suggestedSubdir)
        assertTrue(resolvedWin.downloadUrl.endsWith("/ae.safetensors"))
    }

    @Test
    fun `applies custom mirror openWeightsHubBaseUrl and returns null when hub base URL is blank`() {
        val mirrorSettings = DependencySyncSettings(
            openWeightsHubBaseUrl = "https://hf-mirror.example.org///",
        )
        val mirrored = OpenWeightsStandardCatalog.resolve("qwen_3_4b.safetensors", mirrorSettings)
        assertNotNull(mirrored)
        assertEquals(
            "https://hf-mirror.example.org/Comfy-Org/z_image_turbo/resolve/main/split_files/text_encoders/qwen_3_4b.safetensors",
            mirrored!!.downloadUrl,
        )

        val disabledHubSettings = DependencySyncSettings(openWeightsHubBaseUrl = "   ")
        assertNull(OpenWeightsStandardCatalog.resolve("qwen_3_4b.safetensors", disabledHubSettings))
        assertNull(OpenWeightsStandardCatalog.resolve("unknown_private_model.safetensors", mirrorSettings))
    }

    @Test
    fun `customCatalogOverrides take priority over built-in entries and support directUrl plus new files`() {
        val customSettings = DependencySyncSettings(
            openWeightsHubBaseUrl = "https://mirror.example.org",
            customCatalogOverrides = listOf(
                OpenWeightCatalogEntry(
                    fileName = "ae.safetensors",
                    suggestedSubdir = "vae",
                    resourceType = "VAE",
                    directUrl = "https://cdn.example.org/custom/ae.safetensors",
                ),
                OpenWeightCatalogEntry(
                    fileName = "my_custom_encoder.safetensors",
                    suggestedSubdir = "text_encoders",
                    resourceType = "TextEncoder",
                    repoPath = "my-org/my-repo/resolve/main/my_custom_encoder.safetensors",
                ),
            ),
        )

        val overriddenAe = OpenWeightsStandardCatalog.resolve("sub/AE.safetensors", customSettings)
        assertNotNull(overriddenAe)
        assertTrue(overriddenAe!!.isCustomOverride)
        assertEquals("https://cdn.example.org/custom/ae.safetensors", overriddenAe.downloadUrl)

        val addedEntry = OpenWeightsStandardCatalog.resolve("my_custom_encoder.safetensors", customSettings)
        assertNotNull(addedEntry)
        assertTrue(addedEntry!!.isCustomOverride)
        assertEquals(
            "https://mirror.example.org/my-org/my-repo/resolve/main/my_custom_encoder.safetensors",
            addedEntry.downloadUrl,
        )

        // DirectUrl override still works even when openWeightsHubBaseUrl is blank
        val directWithBlankHub = OpenWeightsStandardCatalog.resolve(
            "ae.safetensors",
            customSettings.copy(openWeightsHubBaseUrl = ""),
        )
        assertNotNull(directWithBlankHub)
        assertEquals("https://cdn.example.org/custom/ae.safetensors", directWithBlankHub!!.downloadUrl)
    }
}
