package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DiscoveryTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryUrlBuilderTest {

    @Test
    fun `normalizes root URLs with or without trailing slash and api v1 suffix`() {
        assertEquals("https://example.invalid", DiscoveryUrlBuilder.normalizeRootUrl("https://example.invalid/"))
        assertEquals("https://example.invalid", DiscoveryUrlBuilder.normalizeRootUrl("https://example.invalid/api/v1"))
        assertEquals("https://example.invalid", DiscoveryUrlBuilder.normalizeRootUrl("https://example.invalid/api/v1/"))
        assertEquals("https://mock.test/api/v1", DiscoveryUrlBuilder.apiV1BaseUrl("https://mock.test/api/v1/"))
        assertEquals("https://mock.test/images/42", DiscoveryUrlBuilder.buildImagePageUrl("https://mock.test/api/v1", "42"))
        assertEquals("https://mock.test/models/99", DiscoveryUrlBuilder.buildModelPageUrl("https://mock.test/", "99"))
    }

    @Test
    fun `images endpoint never sends browsingLevel and always sends withMeta=true and boolean nsfw`() {
        val safeReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                period = DiscoveryPeriod.WEEK,
                sort = DiscoverySort.MOST_REACTIONS,
                limit = 20,
                nsfw = false,
                cursor = "abc123",
            ),
        )

        assertEquals("https://example.invalid/api/v1/images", safeReq.endpoint)
        assertFalse(safeReq.queryParams.containsKey("browsingLevel"))
        assertFalse(safeReq.fullUrl.contains("browsingLevel", ignoreCase = true))
        assertEquals("true", safeReq.queryParams["withMeta"])
        assertEquals("false", safeReq.queryParams["nsfw"])
        assertEquals("Week", safeReq.queryParams["period"])
        assertEquals("Most Reactions", safeReq.queryParams["sort"])
        assertEquals("abc123", safeReq.queryParams["cursor"])
        assertTrue(safeReq.fullUrl.contains("withMeta=true"))
        assertTrue(safeReq.fullUrl.contains("nsfw=false"))

        val nsfwReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid/api/v1",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                nsfw = true,
            ),
        )
        assertFalse(nsfwReq.queryParams.containsKey("browsingLevel"))
        assertEquals("true", nsfwReq.queryParams["nsfw"])
        assertEquals("true", nsfwReq.queryParams["withMeta"])
    }

    @Test
    fun `models endpoint omits period when query is non-blank and never sends browsingLevel`() {
        val browseReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://mock.test",
            query = DiscoveryQuery(
                tab = DiscoveryTab.MODELS,
                period = DiscoveryPeriod.MONTH,
                sort = DiscoverySort.MOST_DOWNLOADED,
                baseModel = "Illustrious",
                modelType = "LORA",
                query = "",
                nsfw = false,
            ),
        )
        assertEquals("https://mock.test/api/v1/models", browseReq.endpoint)
        assertFalse(browseReq.queryParams.containsKey("browsingLevel"))
        assertEquals("Month", browseReq.queryParams["period"])
        assertNull(browseReq.queryParams["query"])
        assertEquals("LORA", browseReq.queryParams["types"])
        assertEquals("Illustrious", browseReq.queryParams["baseModels"])
        assertEquals("false", browseReq.queryParams["nsfw"])

        val searchReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://mock.test",
            query = DiscoveryQuery(
                tab = DiscoveryTab.MODELS,
                period = DiscoveryPeriod.MONTH,
                sort = DiscoverySort.HIGHEST_RATED,
                query = "watercolor",
                nsfw = true,
            ),
        )
        assertFalse(searchReq.queryParams.containsKey("browsingLevel"))
        assertFalse(searchReq.queryParams.containsKey("period"))
        assertFalse(searchReq.fullUrl.contains("period="))
        assertEquals("watercolor", searchReq.queryParams["query"])
        assertEquals("true", searchReq.queryParams["nsfw"])
    }

    @Test
    fun `workflows tab forces types=Workflows on models endpoint`() {
        val workflowReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://example.invalid/",
            query = DiscoveryQuery(
                tab = DiscoveryTab.WORKFLOWS,
                period = DiscoveryPeriod.ALL_TIME,
                sort = DiscoverySort.NEWEST,
                modelType = "Checkpoint", // overridden by WORKFLOWS tab
            ),
        )
        assertEquals("Workflows", workflowReq.queryParams["types"])
        assertFalse(workflowReq.queryParams.containsKey("browsingLevel"))
        assertEquals("AllTime", workflowReq.queryParams["period"])
    }

    @Test
    fun `isVideoUrl detects mp4, webm, and mov ignoring query parameters and casing`() {
        assertTrue(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/clip.mp4"))
        assertTrue(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/clip.MP4?token=xyz#t=2"))
        assertTrue(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/anim.webm?width=512"))
        assertTrue(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/reel.MOV?dl=1"))
        assertFalse(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/image.png"))
        assertFalse(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/image.webp?ext=.mp4"))
        assertFalse(DiscoveryUrlBuilder.isVideoUrl("https://example.invalid/media/image.jpeg"))

        assertTrue(DiscoveryUrlBuilder.isVideoMedia("video", "https://example.invalid/media/no-ext"))
        assertTrue(DiscoveryUrlBuilder.isVideoMedia("VIDEO", "https://example.invalid/media/no-ext"))
        assertTrue(DiscoveryUrlBuilder.isVideoMedia("image", "https://example.invalid/media/clip.mov"))
        assertFalse(DiscoveryUrlBuilder.isVideoMedia("image", "https://example.invalid/media/still.png"))
    }

    @Test
    fun `ModelDirMapper maps canonical types and fuzzy-matches server downloader dirs`() {
        assertEquals("loras", ModelDirMapper.defaultDirForModelType("LORA"))
        assertEquals("loras", ModelDirMapper.defaultDirForModelType("LoCon"))
        assertEquals("loras", ModelDirMapper.defaultDirForModelType("DoRA"))
        assertEquals("checkpoints", ModelDirMapper.defaultDirForModelType("Checkpoint"))
        assertEquals("diffusion_models", ModelDirMapper.defaultDirForModelType("UNET"))
        assertEquals("diffusion_models", ModelDirMapper.defaultDirForModelType("Diffusion"))
        assertEquals("vae", ModelDirMapper.defaultDirForModelType("VAE"))
        assertEquals("controlnet", ModelDirMapper.defaultDirForModelType("Controlnet"))
        assertEquals("embeddings", ModelDirMapper.defaultDirForModelType("TextualInversion"))
        assertEquals("upscale_models", ModelDirMapper.defaultDirForModelType("Upscaler"))

        val serverDirs = listOf(
            "models/loras",
            "models/unet",
            "models/upscale-models",
            "models/VAE",
            "models/controlnet",
        )
        assertEquals("models/loras", ModelDirMapper.resolveTargetDir("DoRA", serverDirs))
        assertEquals("models/unet", ModelDirMapper.resolveTargetDir("Diffusion", serverDirs))
        assertEquals("models/upscale-models", ModelDirMapper.resolveTargetDir("Upscaler", serverDirs))
        assertEquals("models/VAE", ModelDirMapper.resolveTargetDir("VAE", serverDirs))
        assertEquals("models/controlnet", ModelDirMapper.resolveTargetDir("ControlNet", serverDirs))
        // Fallback to canonical dir when server list has no match
        assertEquals("embeddings", ModelDirMapper.resolveTargetDir("TextualInversion", serverDirs))
    }

    @Test
    fun `builds postId images request and model-version resolution URLs without browsingLevel`() {
        val postReq = DiscoveryUrlBuilder.buildPostImagesRequest(
            baseUrl = "https://example.invalid/api/v1/",
            postId = "987654",
            nsfw = true,
        )
        assertEquals("https://example.invalid/api/v1/images", postReq.endpoint)
        assertEquals("987654", postReq.queryParams["postId"])
        assertEquals("true", postReq.queryParams["withMeta"])
        assertEquals("true", postReq.queryParams["nsfw"])
        assertFalse(postReq.queryParams.containsKey("browsingLevel"))
        assertFalse(postReq.fullUrl.contains("browsingLevel", ignoreCase = true))

        val safePostReq = DiscoveryUrlBuilder.buildPostImagesRequest(
            baseUrl = "https://mock.test",
            postId = "112233",
            nsfw = false,
        )
        assertEquals("false", safePostReq.queryParams["nsfw"])
        assertEquals("true", safePostReq.queryParams["withMeta"])

        assertEquals(
            "https://example.invalid/api/v1/model-versions/456789",
            DiscoveryUrlBuilder.buildModelVersionByIdUrl("https://example.invalid/", "456789"),
        )
        assertEquals(
            "https://mock.test/api/v1/model-versions/by-hash/ABCDEF1234",
            DiscoveryUrlBuilder.buildModelVersionByHashUrl("https://mock.test/api/v1", "ABCDEF1234"),
        )
    }
}
