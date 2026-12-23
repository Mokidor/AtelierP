package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoraFuzzyMatcherTest {

    @Test
    fun `matches LoRAs across directory prefixes, extensions, backslashes, casing, and detects missing downloads`() {
        val serverLoras = listOf(
            "anime/styles/Ink_Wash_v2.safetensors",
            "flux\\Lighting-Pro.safetensors",
            "general/detail_tweaker.pt",
        )

        val promptResources = listOf(
            // Non-LoRA resource should be ignored by LoRA matcher
            PromptResource(
                name = "flux1-krea",
                fileName = "flux1-krea.safetensors",
                type = "DiffusionModel",
                suggestedSubdir = "diffusion_models",
            ),
            // Matches via directory prefix + extension stripping + case-insensitive
            PromptResource(
                name = "ink_wash_v2",
                type = "LORA",
                weight = 0.8f,
            ),
            // Matches via backslash normalization & compact stem (- vs _)
            PromptResource(
                name = "lighting_pro",
                fileName = "flux/lighting_pro.safetensors",
                type = "LoCon",
                weight = 0.65f,
            ),
            // Matches .pt extension on server when prompt had .safetensors
            PromptResource(
                name = "detail_tweaker",
                fileName = "detail_tweaker.safetensors",
                type = "DoRA",
                weight = 0.5f,
            ),
            // Missing on server — must retain downloadUrl & suggestedSubdir
            PromptResource(
                name = "watercolor_magic",
                fileName = "watercolor_magic_v3.safetensors",
                type = "LORA",
                weight = 0.7f,
                modelVersionId = "98765",
                downloadUrl = "https://example.invalid/api/download/models/98765",
                suggestedSubdir = "loras",
            ),
        )

        val promptLoras = listOf(
            LoraSpec(name = "ink_wash_v2", strengthModel = 0.8f, strengthClip = 0.5f),
        )

        val result = LoraFuzzyMatcher.match(
            promptResources = promptResources,
            promptLoras = promptLoras,
            serverLoras = serverLoras,
        )

        assertEquals(3, result.matchedLoras.size)
        assertEquals(
            LoraSpec("anime/styles/Ink_Wash_v2.safetensors", strengthModel = 0.8f, strengthClip = 0.5f),
            result.matchedLoras[0],
        )
        assertEquals(
            LoraSpec("flux\\Lighting-Pro.safetensors", strengthModel = 0.65f, strengthClip = 0.65f),
            result.matchedLoras[1],
        )
        assertEquals(
            LoraSpec("general/detail_tweaker.pt", strengthModel = 0.5f, strengthClip = 0.5f),
            result.matchedLoras[2],
        )

        assertEquals(1, result.missingResources.size)
        val missing = result.missingResources.single()
        assertEquals("watercolor_magic", missing.name)
        assertEquals("98765", missing.modelVersionId)
        assertEquals("https://example.invalid/api/download/models/98765", missing.downloadUrl)
        assertEquals("loras", missing.suggestedSubdir)
    }

    @Test
    fun `matches promptLoras when promptResources is empty`() {
        val result = LoraFuzzyMatcher.match(
            promptResources = emptyList(),
            promptLoras = listOf(
                LoraSpec("film_grain", 0.4f, 0.4f),
                LoraSpec("missing_style", 0.9f, 0.9f),
            ),
            serverLoras = listOf("photo/Film_Grain.safetensors"),
        )

        assertEquals(listOf(LoraSpec("photo/Film_Grain.safetensors", 0.4f, 0.4f)), result.matchedLoras)
        assertEquals(1, result.missingResources.size)
        assertEquals("missing_style", result.missingResources.single().name)
        assertEquals("loras", result.missingResources.single().suggestedSubdir)
        assertTrue(result.missingResources.single().weight == 0.9f)
    }
}
