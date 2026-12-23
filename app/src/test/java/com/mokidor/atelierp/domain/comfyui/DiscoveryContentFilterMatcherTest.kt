package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.parser.ParameterTextParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryContentFilterMatcherTest {

    @Test
    fun `handles non-standard undefined and NaN in meta comfy for workflow and LoRA filter judgment`() {
        val rawComfy = """{"prompt":{"1":{"class_type":"UNETLoader","inputs":{"unet_name":"z_turbo.safetensors"}},"2":{"class_type":"Power Lora Loader (rgthree)","inputs":{"model":["1",0],"lora_1":{"on":true,"lora":"ink_style.safetensors","strength":0.8}}},"3":{"class_type":"KSampler","inputs":{"model":["2",0],"seed":12345,"steps":8,"cfg":1.0,"extra":NaN}}},"workflow":undefined}"""
        val metaObj = Json.parseToJsonElement(
            """{"prompt": "ink landscape", "comfy": ${Json.encodeToString(kotlinx.serialization.serializer(), rawComfy)}}""",
        ).jsonObject

        val parsed = ParameterTextParser.parseMetaJson(metaObj)
        val item = makeImage(
            id = "img-comfy",
            url = "https://example.invalid/media/img.png",
            meta = parsed,
            hasWorkflow = !parsed.workflowApiJson.isNullOrBlank(),
            workflowNodeCount = parsed.workflowNodeCount,
            resources = parsed.resources,
        )

        assertTrue(DiscoveryContentFilterMatcher.hasWorkflow(item))
        assertTrue(DiscoveryContentFilterMatcher.hasPrompt(item))
        assertTrue(DiscoveryContentFilterMatcher.hasLora(item))
        assertEquals(1, DiscoveryContentFilterMatcher.loraCount(item))

        val combined = DiscoveryContentFilters(
            mediaFilter = MediaFilter.IMAGE,
            onlyWithWorkflow = true,
            onlyWithPrompt = true,
            onlyWithLora = true,
        )
        assertTrue(combined.isActive)
        assertTrue(combined.isSparseImageFilter)
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(item, combined))
    }

    @Test
    fun `evaluates all combinations of MediaFilter, onlyWithWorkflow, onlyWithPrompt, and onlyWithLora`() {
        val videoByExtMp4 = makeImage(id = "v1", url = "https://example.invalid/a.mp4?token=1")
        val videoByExtWebm = makeImage(id = "v2", url = "https://example.invalid/b.WEBM")
        val videoByExtMov = makeImage(id = "v3", url = "https://example.invalid/c.mov#t=2")
        val videoByTypeField = makeImage(
            id = "v4",
            url = "https://example.invalid/stream/999",
            mediaType = "video",
        )
        val staticImage = makeImage(
            id = "i1",
            url = "https://example.invalid/photo.png",
            mediaType = "image",
            meta = ParsedMetadata(
                positivePrompt = "mountain sunrise",
                loras = listOf(LoraSpec("landscape_lora", 0.7f, 0.7f)),
                workflowApiJson = """{"1":{"class_type":"KSampler","inputs":{}}}""",
                workflowNodeCount = 1,
            ),
            hasWorkflow = true,
            workflowNodeCount = 1,
        )
        val bareImage = makeImage(
            id = "i2",
            url = "https://example.invalid/bare.webp",
            mediaType = "image",
            meta = null,
        )

        // MediaFilter.VIDEO detects .mp4, .webm, .mov, and API mediaType="video"
        val videoOnly = DiscoveryContentFilters(mediaFilter = MediaFilter.VIDEO)
        assertTrue(videoOnly.isSparseImageFilter)
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(videoByExtMp4, videoOnly))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(videoByExtWebm, videoOnly))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(videoByExtMov, videoOnly))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(videoByTypeField, videoOnly))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(staticImage, videoOnly))

        // MediaFilter.IMAGE rejects all videos and accepts images
        val imageOnly = DiscoveryContentFilters(mediaFilter = MediaFilter.IMAGE)
        assertFalse(imageOnly.isSparseImageFilter)
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(videoByExtMp4, imageOnly))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(videoByExtMov, imageOnly))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(videoByTypeField, imageOnly))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(staticImage, imageOnly))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(bareImage, imageOnly))

        // Prompt / Workflow / LoRA combinations
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(staticImage, DiscoveryContentFilters(onlyWithPrompt = true)))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(bareImage, DiscoveryContentFilters(onlyWithPrompt = true)))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(staticImage, DiscoveryContentFilters(onlyWithWorkflow = true)))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(bareImage, DiscoveryContentFilters(onlyWithWorkflow = true)))
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(staticImage, DiscoveryContentFilters(onlyWithLora = true)))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(bareImage, DiscoveryContentFilters(onlyWithLora = true)))

        // Video with workflow + prompt + LoRA passes all 4 dimensions simultaneously
        val richVideo = videoByExtMov.copy(
            meta = ParsedMetadata(
                positivePrompt = "orbiting camera shot",
                workflowApiJson = """{"1":{"class_type":"KSampler","inputs":{}}}""",
                workflowNodeCount = 1,
                resources = listOf(PromptResource(name = "motion_lora", type = "LORA", weight = 0.8f)),
            ),
            hasWorkflow = true,
            workflowNodeCount = 1,
            resources = listOf(PromptResource(name = "motion_lora", type = "LORA", weight = 0.8f)),
        )
        val strictVideoAll = DiscoveryContentFilters(
            mediaFilter = MediaFilter.VIDEO,
            onlyWithWorkflow = true,
            onlyWithPrompt = true,
            onlyWithLora = true,
        )
        assertTrue(DiscoveryContentFilterMatcher.matchesImage(richVideo, strictVideoAll))
        assertFalse(DiscoveryContentFilterMatcher.matchesImage(staticImage, strictVideoAll))
    }

    @Test
    fun `onlyWithPrompt strictly rejects models whose previews lack positivePrompt even when trainedWords exist`() {
        val modelWithOnlyTrainedWords = makeModel(
            id = "m-trained",
            type = "LORA",
            trainedWords = listOf("trigger_word_alpha", "style_beta"),
            previews = listOf(
                makeImage(id = "p1", url = "https://example.invalid/p1.png", meta = null),
                makeImage(id = "p2", url = "https://example.invalid/p2.png", meta = ParsedMetadata(positivePrompt = "   ")),
            ),
        )

        val promptFilter = DiscoveryContentFilters(onlyWithPrompt = true)
        assertNull(
            "trainedWords MUST NEVER satisfy onlyWithPrompt",
            DiscoveryContentFilterMatcher.matchAndSelectModel(modelWithOnlyTrainedWords, promptFilter),
        )
    }

    @Test
    fun `model multi-preview selection picks first matching preview within first 8 and ignores preview 9`() {
        // Previews #1..#4 have no workflow/prompt; preview #5 matches all filters!
        val previewsWithMatchAt5 = (1..4).map { idx ->
            makeImage(id = "p$idx", url = "https://example.invalid/p$idx.png", meta = null)
        } + makeImage(
            id = "p5",
            url = "https://example.invalid/p5.png",
            meta = ParsedMetadata(
                positivePrompt = "cyberpunk atelier",
                workflowApiJson = """{"1":{"class_type":"KSampler","inputs":{}}}""",
                workflowNodeCount = 1,
                resources = listOf(PromptResource(name = "neon_lora", type = "LORA", weight = 0.7f)),
            ),
            hasWorkflow = true,
            workflowNodeCount = 1,
            resources = listOf(PromptResource(name = "neon_lora", type = "LORA", weight = 0.7f)),
        )

        val model5 = makeModel(id = "m-5", type = "Checkpoint", previews = previewsWithMatchAt5)
        val strictFilters = DiscoveryContentFilters(
            mediaFilter = MediaFilter.IMAGE,
            onlyWithWorkflow = true,
            onlyWithPrompt = true,
            onlyWithLora = true,
        )
        val matched = DiscoveryContentFilterMatcher.matchAndSelectModel(model5, strictFilters)
        assertNotNull(matched)
        matched!!
        assertEquals("p5", matched.selectedPreview?.id)
        assertTrue(matched.hasWorkflow)
        assertTrue(matched.hasPrompt)
        assertEquals(1, matched.loraCount)
        assertFalse(matched.hasVideo)

        // Previews #1..#8 have no prompt; preview #9 HAS prompt -> must be ignored beyond cap of 8!
        val previewsWithMatchAt9 = (1..8).map { idx ->
            makeImage(id = "p$idx", url = "https://example.invalid/p$idx.png", meta = null)
        } + makeImage(
            id = "p9",
            url = "https://example.invalid/p9.png",
            meta = ParsedMetadata(positivePrompt = "too far at index 9"),
        )
        val model9 = makeModel(id = "m-9", type = "Checkpoint", previews = previewsWithMatchAt9)
        assertNull(
            "Preview #9 must be ignored when maxPreviews defaults to 8",
            DiscoveryContentFilterMatcher.matchAndSelectModel(
                model9,
                DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        )
    }

    @Test
    fun `model intrinsic workflow and lora exceptions work with zero previews and inactive filter enriches metadata`() {
        val workflowNoPreviews = makeModel(id = "wf-0", type = "Workflows", previews = emptyList())
        val matchedWf = DiscoveryContentFilterMatcher.matchAndSelectModel(
            workflowNoPreviews,
            DiscoveryContentFilters(onlyWithWorkflow = true),
        )
        assertNotNull(matchedWf)
        assertTrue(matchedWf!!.hasWorkflow)
        assertNull(matchedWf.selectedPreview)

        // But if onlyWithPrompt or mediaFilter != ALL is requested with 0 previews, must reject
        assertNull(
            DiscoveryContentFilterMatcher.matchAndSelectModel(
                workflowNoPreviews,
                DiscoveryContentFilters(onlyWithWorkflow = true, onlyWithPrompt = true),
            ),
        )
        assertNull(
            DiscoveryContentFilterMatcher.matchAndSelectModel(
                workflowNoPreviews,
                DiscoveryContentFilters(mediaFilter = MediaFilter.IMAGE, onlyWithWorkflow = true),
            ),
        )

        val loraNoPreviews = makeModel(id = "lora-0", type = "DoRA", previews = emptyList())
        val matchedLora = DiscoveryContentFilterMatcher.matchAndSelectModel(
            loraNoPreviews,
            DiscoveryContentFilters(onlyWithLora = true),
        )
        assertNotNull(matchedLora)
        assertEquals(1, matchedLora!!.loraCount)

        // Inactive filters still populate selectedPreview and capability flags
        val modelWithVideoFirst = makeModel(
            id = "m-idle",
            type = "LORA",
            previews = listOf(makeImage(id = "vid1", url = "https://example.invalid/demo.mp4")),
        )
        val enriched = DiscoveryContentFilterMatcher.matchAndSelectModel(
            modelWithVideoFirst,
            DiscoveryContentFilters(),
        )
        assertNotNull(enriched)
        assertEquals("vid1", enriched!!.selectedPreview?.id)
        assertTrue(enriched.hasVideo)
        assertEquals(1, enriched.loraCount)
    }

    @Test
    fun `NsfwContentDetector filters marked NSFW sites, NSFW prompts and tags, and generated NSFW images`() {
        val safeSite = DiscoverySiteConfig(
            id = "s1",
            name = "General Site",
            baseUrl = "https://example.invalid",
            secretKeyId = "k1",
            isNsfwSite = false,
        )
        val nsfwSite = DiscoverySiteConfig(
            id = "s2",
            name = "Adult Site",
            baseUrl = "https://mock.test",
            secretKeyId = "k2",
            isNsfwSite = true,
        )

        assertFalse(NsfwContentDetector.isSiteHiddenBySafeMode(safeSite, hideNsfw = true))
        assertTrue(NsfwContentDetector.isSiteHiddenBySafeMode(nsfwSite, hideNsfw = true))
        assertFalse(NsfwContentDetector.isSiteHiddenBySafeMode(nsfwSite, hideNsfw = false))

        assertTrue(NsfwContentDetector.isPromptLikelyNsfw("landscape", emptyList(), explicitFlag = true))
        assertTrue(NsfwContentDetector.isPromptLikelyNsfw("portrait", listOf("anime", "R-18")))
        assertTrue(NsfwContentDetector.isPromptLikelyNsfw("portrait", listOf("18+")))
        assertTrue(NsfwContentDetector.isPromptLikelyNsfw("1girl, NSFW, detailed lighting", emptyList()))
        assertTrue(NsfwContentDetector.isPromptLikelyNsfw("artistic nude sculpture", emptyList()))
        // Whole-word guard: "denude" or "explicitly" should NOT false-positive
        assertFalse(NsfwContentDetector.isPromptLikelyNsfw("sunlit castle, explicitly vibrant colors", listOf("scenery")))

        val safeImg = PromptImage(id = "img1", promptId = "p1", localPath = "/tmp/a.png", isNsfw = false)
        val nsfwImg = PromptImage(id = "img2", promptId = "p1", localPath = "/tmp/b.png", isNsfw = true)

        assertFalse(NsfwContentDetector.isImageHiddenBySafeMode(safeImg, parentPromptIsNsfw = false, hideNsfw = true))
        assertTrue(NsfwContentDetector.isImageHiddenBySafeMode(nsfwImg, parentPromptIsNsfw = false, hideNsfw = true))
        assertTrue(NsfwContentDetector.isImageHiddenBySafeMode(safeImg, parentPromptIsNsfw = true, hideNsfw = true))
        assertFalse(NsfwContentDetector.isImageHiddenBySafeMode(nsfwImg, parentPromptIsNsfw = true, hideNsfw = false))
    }

    private fun makeImage(
        id: String,
        url: String,
        mediaType: String = "",
        meta: ParsedMetadata? = null,
        hasWorkflow: Boolean = false,
        workflowNodeCount: Int = 0,
        resources: List<PromptResource> = emptyList(),
        loraCount: Int = 0,
    ): DiscoveryImageItem = DiscoveryImageItem(
        id = id,
        url = url,
        width = 1024,
        height = 1024,
        isVideo = DiscoveryUrlBuilder.isVideoMedia(mediaType, url),
        nsfwLevel = "PG",
        isNsfw = false,
        username = "tester",
        statsLikes = 10,
        meta = meta,
        sourcePageUrl = "https://example.invalid/images/$id",
        hasWorkflow = hasWorkflow,
        workflowNodeCount = workflowNodeCount,
        resources = resources,
        loraCount = loraCount,
        mediaType = mediaType,
    )

    private fun makeModel(
        id: String,
        type: String,
        trainedWords: List<String> = emptyList(),
        previews: List<DiscoveryImageItem> = emptyList(),
    ): DiscoveryModelItem = DiscoveryModelItem(
        id = id,
        name = "Model $id",
        type = type,
        nsfw = false,
        nsfwLevel = "PG",
        creatorName = "creator",
        downloadCount = 100,
        rating = 4.8,
        tags = emptyList(),
        versions = listOf(
            DiscoveryModelVersion(
                id = "${id}_v1",
                name = "v1.0",
                baseModel = "SDXL 1.0",
                trainedWords = trainedWords,
                downloadUrl = "https://example.invalid/download/$id",
                files = emptyList(),
                previewImages = previews,
            ),
        ),
        sourcePageUrl = "https://example.invalid/models/$id",
    )
}
