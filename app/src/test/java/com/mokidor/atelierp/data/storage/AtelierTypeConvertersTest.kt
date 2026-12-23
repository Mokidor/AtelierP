package com.mokidor.atelierp.data.storage

import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ServerCapabilities
import org.junit.Assert.assertEquals
import org.junit.Test

class AtelierTypeConvertersTest {

    private val converters = AtelierTypeConverters()

    @Test
    fun stringList_roundTrip_andCorruptedFallback() {
        val tags = listOf("赛博朋克", "anime", "high-detail, 8k", "portrait/studio")
        val encoded = converters.fromStringList(tags)
        assertEquals(tags, converters.toStringList(encoded))

        val emptyEncoded = converters.fromStringList(emptyList())
        assertEquals(emptyList<String>(), converters.toStringList(emptyEncoded))

        assertEquals(emptyList<String>(), converters.toStringList(null))
        assertEquals(emptyList<String>(), converters.toStringList(""))
        assertEquals(emptyList<String>(), converters.toStringList("not-a-json-array"))
    }

    @Test
    fun loraSpecList_roundTrip_andCorruptedFallback() {
        val loras = listOf(
            LoraSpec(name = "styles/watercolor_v2.safetensors", strengthModel = 0.75f, strengthClip = 0.5f),
            LoraSpec(name = "detail_slider.safetensors", strengthModel = -0.35f, strengthClip = 1.25f),
        )
        val encoded = converters.fromLoraSpecList(loras)
        assertEquals(loras, converters.toLoraSpecList(encoded))

        val emptyEncoded = converters.fromLoraSpecList(emptyList())
        assertEquals(emptyList<LoraSpec>(), converters.toLoraSpecList(emptyEncoded))

        assertEquals(emptyList<LoraSpec>(), converters.toLoraSpecList(null))
        assertEquals(emptyList<LoraSpec>(), converters.toLoraSpecList("{bad json"))
    }

    @Test
    fun promptResourceList_roundTrip_andCorruptedFallback() {
        val resources = listOf(
            PromptResource(
                name = "Neon Lighting LoRA",
                fileName = "styles/neon_lighting_v2.safetensors",
                type = "LORA",
                weight = 0.85f,
                modelVersionId = "456789",
                hash = "A1B2C3D4E5",
                downloadUrl = "https://cdn.example/models/456789",
                suggestedSubdir = "loras",
                resolutionTier = 1,
            ),
            PromptResource(
                name = "Illustrious Base",
                fileName = "illustrious_v1.safetensors",
                type = "Checkpoint",
                weight = null,
                modelVersionId = null,
                hash = null,
                downloadUrl = null,
                suggestedSubdir = "checkpoints",
                resolutionTier = null,
            ),
        )
        val encoded = converters.fromPromptResourceList(resources)
        assertEquals(resources, converters.toPromptResourceList(encoded))

        // Legacy v1 JSON without resolutionTier decodes cleanly with resolutionTier = null
        val legacyJson = """[{"name":"Old VAE","fileName":"ae.safetensors","type":"VAE","suggestedSubdir":"vae"}]"""
        val decodedLegacy = converters.toPromptResourceList(legacyJson)
        assertEquals(1, decodedLegacy.size)
        assertEquals(null, decodedLegacy.first().resolutionTier)

        val emptyEncoded = converters.fromPromptResourceList(emptyList())
        assertEquals(emptyList<PromptResource>(), converters.toPromptResourceList(emptyEncoded))

        assertEquals(emptyList<PromptResource>(), converters.toPromptResourceList(null))
        assertEquals(emptyList<PromptResource>(), converters.toPromptResourceList(""))
        assertEquals(emptyList<PromptResource>(), converters.toPromptResourceList("{corrupt"))
    }

    @Test
    fun serverCapabilities_roundTrip_andCorruptedFallback() {
        val caps = ServerCapabilities(
            supportsModelsEndpoint = true,
            supportsObjectInfo = true,
            supportsUserdata = false,
            supportsColabDownloader = true,
            colabDownloadDirs = listOf("checkpoints", "loras", "diffusion_models", "vae"),
        )
        val encoded = converters.fromServerCapabilities(caps)
        assertEquals(caps, converters.toServerCapabilities(encoded))

        val defaultEncoded = converters.fromServerCapabilities(ServerCapabilities())
        assertEquals(ServerCapabilities(), converters.toServerCapabilities(defaultEncoded))

        assertEquals(ServerCapabilities(), converters.toServerCapabilities(null))
        assertEquals(ServerCapabilities(), converters.toServerCapabilities("invalid"))
    }

    @Test
    fun authType_roundTrip_allEntries_andResilientFallback() {
        for (type in AuthType.entries) {
            val encoded = converters.fromAuthType(type)
            assertEquals("Round-trip failed for $type", type, converters.toAuthType(encoded))
        }

        // Resilient decoding of unquoted enum names and invalid inputs
        assertEquals(AuthType.BEARER, converters.toAuthType("BEARER"))
        assertEquals(AuthType.CUSTOM_HEADER, converters.toAuthType("custom_header"))
        assertEquals(AuthType.NONE, converters.toAuthType(null))
        assertEquals(AuthType.NONE, converters.toAuthType(""))
        assertEquals(AuthType.NONE, converters.toAuthType("UNKNOWN_AUTH"))
    }
}
