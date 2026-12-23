package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.data.repository.DiscoveryRepositoryImpl
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPage
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException

/**
 * JUnit 5 test suite for the Smart Multi-Page Cursor Auto-Backfill Engine in
 * [DiscoveryRepositoryImpl] and API `type` / `.mov` video detection in [DiscoveryApiClient].
 */
class DiscoveryBackfillEngineTest {

    private fun sampleImage(
        id: Long,
        hasWorkflow: Boolean = false,
        hasPrompt: Boolean = false,
        hasLora: Boolean = false,
        isVideo: Boolean = false,
        mediaType: String = if (isVideo) "video" else "image",
    ): DiscoveryImageItem {
        val url = if (isVideo) "http://127.0.0.1/media/$id.mp4" else "http://127.0.0.1/media/$id.png"
        val resources = if (hasLora) {
            listOf(PromptResource(name = "lora_$id", fileName = "lora_$id.safetensors", type = "LORA", weight = 0.8f))
        } else {
            emptyList()
        }
        val meta = if (hasPrompt || hasWorkflow || hasLora) {
            ParsedMetadata(
                positivePrompt = if (hasPrompt) "masterpiece portrait $id" else "",
                workflowApiJson = if (hasWorkflow) """{"1":{"class_type":"KSampler","inputs":{}}}""" else null,
                workflowNodeCount = if (hasWorkflow) 1 else 0,
                resources = resources,
            )
        } else {
            null
        }
        return DiscoveryImageItem(
            id = id.toString(),
            url = url,
            width = 1024,
            height = 1024,
            isVideo = isVideo,
            nsfwLevel = "PG",
            isNsfw = false,
            username = "tester",
            statsLikes = 10,
            meta = meta,
            sourcePageUrl = "http://127.0.0.1/images/$id",
            hasWorkflow = hasWorkflow,
            workflowNodeCount = if (hasWorkflow) 1 else 0,
            resources = resources,
            loraCount = if (hasLora) 1 else 0,
            mediaType = mediaType,
        )
    }

    @Test
    fun crossThreePageBackfillScansUntilTargetAndScalesUpstreamLimit() = runTest {
        val observedLimits = mutableListOf<Int>()
        val observedCursors = mutableListOf<String?>()

        // 3 pages of 100 raw items each: 8 + 9 + 10 = 27 matches >= target 24
        val pages = listOf(
            DiscoveryPage(
                items = (1L..100L).map { id -> sampleImage(id = id, hasWorkflow = id <= 8L) },
                nextCursor = "cursor_page_2",
                nextPageUrl = "http://127.0.0.1/api/v1/images?cursor=cursor_page_2",
            ),
            DiscoveryPage(
                items = (101L..200L).map { id -> sampleImage(id = id, hasWorkflow = id <= 109L) },
                nextCursor = "cursor_page_3",
                nextPageUrl = "http://127.0.0.1/api/v1/images?cursor=cursor_page_3",
            ),
            DiscoveryPage(
                items = (201L..300L).map { id -> sampleImage(id = id, hasWorkflow = id <= 210L) },
                nextCursor = "cursor_page_4",
                nextPageUrl = "http://127.0.0.1/api/v1/images?cursor=cursor_page_4",
            ),
            DiscoveryPage(
                items = (301L..400L).map { id -> sampleImage(id = id, hasWorkflow = true) },
                nextCursor = "cursor_page_5",
            ),
        )

        var callIdx = 0
        val result = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithWorkflow = true),
            ),
        ) { pageQuery ->
            observedLimits.add(pageQuery.limit)
            observedCursors.add(pageQuery.cursor)
            Result.success(pages[callIdx++])
        }

        assertTrue(result.isSuccess)
        val page = result.getOrThrow()
        assertEquals(3, page.scannedPages)
        assertEquals(300, page.scannedCount)
        assertEquals(27, page.items.size)
        assertEquals("cursor_page_4", page.nextCursor)
        assertEquals(listOf(100, 100, 100), observedLimits)
        assertEquals(listOf(null, "cursor_page_2", "cursor_page_3"), observedCursors)
    }

    @Test
    fun finalPageMatchesAreNeverTruncatedSoCursorAlignsWithoutDroppedItems() = runTest {
        // Page 1 yields 18 matches (< 24), Page 2 yields 12 matches -> 18 + 12 = 30 (>= 24).
        // ALL 30 items MUST be returned (zero truncation) with nextCursor pointing to page 3.
        val page1 = DiscoveryPage(
            items = (1L..60L).map { id -> sampleImage(id = id, hasPrompt = id <= 18L) },
            nextCursor = "c_page_2",
        )
        val page2 = DiscoveryPage(
            items = (61L..120L).map { id -> sampleImage(id = id, hasPrompt = id <= 72L) },
            nextCursor = "c_page_3",
        )
        val observedLimits = mutableListOf<Int>()
        var call = 0

        val result = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        ) { pageQuery ->
            observedLimits.add(pageQuery.limit)
            Result.success(if (call++ == 0) page1 else page2)
        }

        assertTrue(result.isSuccess)
        val page = result.getOrThrow()
        assertEquals(30, page.items.size, "Tail of final page must NEVER be truncated")
        assertEquals("c_page_3", page.nextCursor)
        assertEquals(2, page.scannedPages)
        assertEquals(120, page.scannedCount)
        // Non-sparse image filter (onlyWithPrompt) scales upstream limit to 60
        assertEquals(listOf(60, 60), observedLimits)
    }

    @Test
    fun pageTwoFailurePreservesPageOneResultsAndLastValidCursor() = runTest {
        val page1 = DiscoveryPage(
            items = (1L..60L).map { id -> sampleImage(id = id, hasPrompt = id <= 10L) },
            nextCursor = "cursor_resume_p2",
            nextPageUrl = "http://127.0.0.1/api/v1/images?cursor=cursor_resume_p2",
        )

        // Scenario A: HTTP 429 rate-limit on Page 2 -> graceful partial success
        var callA = 0
        val res429 = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        ) {
            if (callA++ == 0) {
                Result.success(page1)
            } else {
                Result.failure(AppError.HttpError(statusCode = 429, userMessage = "请求过于频繁（HTTP 429）"))
            }
        }
        assertTrue(res429.isSuccess)
        val partialA = res429.getOrThrow()
        assertEquals(10, partialA.items.size)
        assertEquals("cursor_resume_p2", partialA.nextCursor)
        assertEquals(1, partialA.scannedPages)
        assertEquals(60, partialA.scannedCount)

        // Scenario B: Thrown SocketTimeoutException on Page 2 -> graceful partial success
        var callB = 0
        val resTimeout = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        ) {
            if (callB++ == 0) Result.success(page1) else throw SocketTimeoutException("read timed out")
        }
        assertTrue(resTimeout.isSuccess)
        assertEquals(10, resTimeout.getOrThrow().items.size)
        assertEquals("cursor_resume_p2", resTimeout.getOrThrow().nextCursor)

        // Scenario C: Page 1 failure itself still propagates Result.failure
        val resPage1Fail = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        ) {
            Result.failure(AppError.HttpError(statusCode = 429, userMessage = "429"))
        }
        assertTrue(resPage1Fail.isFailure)
    }

    @Test
    fun repeatedCursorAndEmptyPageTerminateImmediatelyAndDeduplicateSeenIds() = runTest {
        // 1. Repeated nextCursor == currentCursor + HashSet<Long> dedup across seenIds and duplicates
        var repeatedCalls = 0
        val repeatedRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                cursor = "stuck_cursor",
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithWorkflow = true),
                seenIds = setOf(1L, 2L),
            ),
        ) {
            repeatedCalls++
            Result.success(
                DiscoveryPage(
                    items = listOf(
                        sampleImage(id = 1L, hasWorkflow = true), // already in seenIds
                        sampleImage(id = 2L, hasWorkflow = true), // already in seenIds
                        sampleImage(id = 3L, hasWorkflow = true),
                        sampleImage(id = 3L, hasWorkflow = true), // duplicate within page
                        sampleImage(id = 4L, hasWorkflow = true),
                    ),
                    nextCursor = "stuck_cursor", // equals currentCursor -> must break immediately!
                ),
            )
        }
        assertTrue(repeatedRes.isSuccess)
        val repeatedPage = repeatedRes.getOrThrow()
        assertEquals(1, repeatedCalls)
        assertEquals(listOf("3", "4"), repeatedPage.items.map { it.id })
        assertNull(repeatedPage.nextCursor)
        assertEquals(1, repeatedPage.scannedPages)
        assertEquals(5, repeatedPage.scannedCount)

        // 2. Empty upstream page immediately terminates loop (even if upstream sends a nextCursor)
        var emptyCalls = 0
        val emptyRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithWorkflow = true),
            ),
        ) {
            emptyCalls++
            if (emptyCalls == 1) {
                Result.success(
                    DiscoveryPage(
                        items = listOf(sampleImage(id = 10L, hasWorkflow = true)),
                        nextCursor = "page_2_empty",
                    ),
                )
            } else {
                Result.success(
                    DiscoveryPage(
                        items = emptyList(),
                        nextCursor = "bogus_page_3",
                    ),
                )
            }
        }
        assertTrue(emptyRes.isSuccess)
        val emptyPage = emptyRes.getOrThrow()
        assertEquals(2, emptyCalls)
        assertEquals(listOf("10"), emptyPage.items.map { it.id })
        assertNull(emptyPage.nextCursor)
        assertEquals(2, emptyPage.scannedPages)
        assertEquals(1, emptyPage.scannedCount)

        // 3. Visited cursor cycle (null -> c2 -> c3 -> c2) stops immediately
        var cycleCalls = 0
        val cycleRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithWorkflow = true),
            ),
        ) {
            cycleCalls++
            when (cycleCalls) {
                1 -> Result.success(
                    DiscoveryPage(items = listOf(sampleImage(20L, hasWorkflow = true)), nextCursor = "c2"),
                )
                2 -> Result.success(
                    DiscoveryPage(items = listOf(sampleImage(21L, hasWorkflow = true)), nextCursor = "c3"),
                )
                else -> Result.success(
                    DiscoveryPage(items = listOf(sampleImage(22L, hasWorkflow = true)), nextCursor = "c2"),
                )
            }
        }
        assertTrue(cycleRes.isSuccess)
        assertEquals(3, cycleCalls)
        assertNull(cycleRes.getOrThrow().nextCursor)
    }

    @Test
    fun mockWebServerEndToEndVerifiesVideoTypeMovSparseLimitZeroBrowsingLevelAndModelEightPreviewSelection() = runTest {
        val mockServer = MockWebServer()
        mockServer.start()
        try {
            val baseUrl = mockServer.url("/").toString().trimEnd('/')
            val site = DiscoverySiteConfig(
                id = "site-backfill",
                name = "Backfill Test Site",
                baseUrl = baseUrl,
                secretKeyId = "",
            )
            val apiClient = DiscoveryApiClient(baseClient = AtelierHttpClientFactory.createBaseClient())
            val noSecretStore = object : SecretStore {
                override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) = Unit
                override suspend fun getServerSecret(secretKeyId: String): ServerSecret? = null
                override suspend fun deleteServerSecret(secretKeyId: String) = Unit
                override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) = Unit
                override suspend fun getSiteApiKey(secretKeyId: String): String? = null
                override suspend fun deleteSiteApiKey(secretKeyId: String) = Unit
            }
            val repo = DiscoveryRepositoryImpl(apiClient = apiClient, secretStore = noSecretStore)

            val rawComfy = Json.encodeToString(
                """{"prompt":{"1":{"class_type":"KSampler","inputs":{"seed":1,"steps":20,"cfg":7.0}}}}""",
            )

            // Enqueue 2 pages of images: Page 1 has a video marked only by API `type="video"` AND a `.mov` clip
            mockServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "items": [
                        {
                          "id": 501,
                          "url": "$baseUrl/media/stream_without_ext",
                          "type": "video",
                          "width": 720,
                          "height": 1280,
                          "meta": {"prompt": "cinematic ocean", "comfy": $rawComfy}
                        },
                        {
                          "id": 502,
                          "url": "$baseUrl/media/clip.MOV?quality=high",
                          "type": "image",
                          "width": 720,
                          "height": 1280,
                          "meta": {"prompt": "quicktime clip"}
                        },
                        {
                          "id": 503,
                          "url": "$baseUrl/media/still.png",
                          "type": "image",
                          "width": 1024,
                          "height": 1024,
                          "meta": {"prompt": "still frame"}
                        }
                      ],
                      "metadata": {"nextCursor": "p2"}
                    }
                    """.trimIndent(),
                ),
            )
            mockServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "items": [
                        {
                          "id": 504,
                          "url": "$baseUrl/media/loop.webm",
                          "type": "video",
                          "width": 1024,
                          "height": 1024,
                          "meta": {"prompt": "webm loop"}
                        }
                      ],
                      "metadata": {}
                    }
                    """.trimIndent(),
                ),
            )

            val videoPage = repo.fetchImages(
                site = site,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.IMAGES,
                    limit = 24,
                    filters = DiscoveryContentFilters(mediaFilter = MediaFilter.VIDEO),
                ),
            ).getOrThrow()

            assertEquals(3, videoPage.items.size)
            assertEquals(listOf("501", "502", "504"), videoPage.items.map { it.id })
            assertEquals("video", videoPage.items[0].mediaType)
            assertTrue(videoPage.items.all { it.isVideo })
            assertEquals(2, videoPage.scannedPages)
            assertEquals(4, videoPage.scannedCount)
            assertNull(videoPage.nextCursor)

            val req1 = mockServer.takeRequest()
            assertEquals("100", req1.requestUrl?.queryParameter("limit"))
            assertEquals("true", req1.requestUrl?.queryParameter("withMeta"))
            assertNull(req1.requestUrl?.queryParameter("browsingLevel"))

            val req2 = mockServer.takeRequest()
            assertEquals("p2", req2.requestUrl?.queryParameter("cursor"))
            assertEquals("100", req2.requestUrl?.queryParameter("limit"))
            assertNull(req2.requestUrl?.queryParameter("browsingLevel"))

            // Also verify Models tab 8-preview selection + limit=50 + max 3 scan pages
            val previewsModelA = (1L..8L).map { idx ->
                sampleImage(
                    id = 8000L + idx,
                    hasPrompt = idx == 5L,
                    hasWorkflow = idx == 5L,
                )
            }
            val previewsModelB = (1L..9L).map { idx ->
                // Only preview #9 matches -> MUST be rejected because maxPreviews = 8
                sampleImage(
                    id = 9000L + idx,
                    hasPrompt = idx == 9L,
                    hasWorkflow = idx == 9L,
                )
            }
            val modelA = DiscoveryModelItem(
                id = "1001",
                name = "Model With Match At Preview 5",
                type = "Checkpoint",
                nsfw = false,
                nsfwLevel = "PG",
                creatorName = "author",
                downloadCount = 100,
                rating = 5.0,
                tags = emptyList(),
                versions = listOf(
                    DiscoveryModelVersion(
                        id = "v1",
                        name = "v1",
                        baseModel = "SDXL 1.0",
                        trainedWords = listOf("trigger_only_not_prompt"),
                        downloadUrl = "$baseUrl/dl/1",
                        files = emptyList(),
                        previewImages = previewsModelA,
                    ),
                ),
                sourcePageUrl = "$baseUrl/models/1001",
            )
            val modelB = modelA.copy(
                id = "1002",
                name = "Model With Match Only At Preview 9",
                versions = listOf(
                    modelA.versions[0].copy(id = "v2", previewImages = previewsModelB),
                ),
            )

            val observedModelLimits = mutableListOf<Int>()
            val modelResult = DiscoveryRepositoryImpl.fetchModelsWithBackfill(
                query = DiscoveryQuery(
                    tab = DiscoveryTab.MODELS,
                    limit = 24,
                    filters = DiscoveryContentFilters(onlyWithPrompt = true, onlyWithWorkflow = true),
                ),
            ) { pageQuery ->
                observedModelLimits.add(pageQuery.limit)
                Result.success(
                    DiscoveryPage(
                        items = listOf(modelA, modelB),
                        nextCursor = null,
                    ),
                )
            }.getOrThrow()

            assertEquals(listOf(50), observedModelLimits)
            assertEquals(1, modelResult.items.size)
            assertEquals("1001", modelResult.items[0].id)
            assertNotNull(modelResult.items[0].selectedPreview)
            assertEquals("8005", modelResult.items[0].selectedPreview?.id)
            assertTrue(modelResult.items[0].hasWorkflow)
            assertTrue(modelResult.items[0].hasPrompt)
            assertFalse(modelResult.items[0].hasVideo)
        } finally {
            mockServer.shutdown()
        }
    }

    @Test
    fun safetyPageCapsAndUnfilteredSinglePageBehavior() = runTest {
        // 1. Images filtered sparse scan caps strictly at 4 pages even if fewer than 24 matches found
        var imageCalls = 0
        val cappedImages = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithLora = true),
            ),
        ) {
            imageCalls++
            Result.success(
                DiscoveryPage(
                    items = listOf(sampleImage(id = imageCalls.toLong(), hasLora = true)),
                    nextCursor = "img_cursor_${imageCalls + 1}",
                ),
            )
        }.getOrThrow()
        assertEquals(4, imageCalls)
        assertEquals(4, cappedImages.scannedPages)
        assertEquals(4, cappedImages.scannedCount)
        assertEquals(4, cappedImages.items.size)
        assertEquals("img_cursor_5", cappedImages.nextCursor)

        // 2. Models filtered scan caps strictly at 3 pages
        var modelCalls = 0
        val cappedModels = DiscoveryRepositoryImpl.fetchModelsWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.MODELS,
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        ) {
            modelCalls++
            val preview = sampleImage(id = 7000L + modelCalls, hasPrompt = true)
            val m = DiscoveryModelItem(
                id = "${modelCalls * 100}",
                name = "M$modelCalls",
                type = "Checkpoint",
                nsfw = false,
                nsfwLevel = "PG",
                creatorName = "c",
                downloadCount = 1,
                rating = 4.0,
                tags = emptyList(),
                versions = listOf(
                    DiscoveryModelVersion(
                        id = "v$modelCalls",
                        name = "v1",
                        baseModel = "SDXL",
                        trainedWords = emptyList(),
                        downloadUrl = "",
                        files = emptyList(),
                        previewImages = listOf(preview),
                    ),
                ),
                sourcePageUrl = "http://127.0.0.1/models/$modelCalls",
            )
            Result.success(DiscoveryPage(items = listOf(m), nextCursor = "m_cursor_${modelCalls + 1}"))
        }.getOrThrow()
        assertEquals(3, modelCalls)
        assertEquals(3, cappedModels.scannedPages)
        assertEquals("m_cursor_4", cappedModels.nextCursor)

        // 3. Unfiltered query runs exactly 1 request with query.limit (24) and annotates model badges
        var unfilteredLimit = 0
        var unfilteredCalls = 0
        val unfilteredModels = DiscoveryRepositoryImpl.fetchModelsWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.MODELS,
                limit = 24,
                filters = DiscoveryContentFilters(),
            ),
        ) { q ->
            unfilteredCalls++
            unfilteredLimit = q.limit
            val preview = sampleImage(id = 6001L, hasWorkflow = true, hasPrompt = true, hasLora = true)
            val m = DiscoveryModelItem(
                id = "600",
                name = "Annotated Unfiltered Model",
                type = "LORA",
                nsfw = false,
                nsfwLevel = "PG",
                creatorName = "c",
                downloadCount = 50,
                rating = 4.8,
                tags = emptyList(),
                versions = listOf(
                    DiscoveryModelVersion(
                        id = "v600",
                        name = "v1",
                        baseModel = "Flux.1 D",
                        trainedWords = emptyList(),
                        downloadUrl = "",
                        files = emptyList(),
                        previewImages = listOf(preview),
                    ),
                ),
                sourcePageUrl = "http://127.0.0.1/models/600",
            )
            Result.success(DiscoveryPage(items = listOf(m), nextCursor = "next_24"))
        }.getOrThrow()
        assertEquals(1, unfilteredCalls)
        assertEquals(24, unfilteredLimit)
        assertEquals(1, unfilteredModels.scannedPages)
        assertEquals(1, unfilteredModels.scannedCount)
        assertEquals("next_24", unfilteredModels.nextCursor)
        assertTrue(unfilteredModels.items[0].hasWorkflow)
        assertTrue(unfilteredModels.items[0].hasPrompt)
        assertEquals(1, unfilteredModels.items[0].loraCount)
        assertEquals("6001", unfilteredModels.items[0].selectedPreview?.id)
    }

    @Test
    fun imagesKeywordAndGenreScanRunsFivePagesByHundredAndHandlesPartialFailureAndNativeSyntax() = runTest {
        // 1. Keyword search scans up to 5 pages x limit=100, matching prompt/baseModel/username/resources + filters
        val observedLimits = mutableListOf<Int>()
        var pageCall = 0
        val keywordRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                query = "moss portrait",
                limit = 24,
                filters = DiscoveryContentFilters(onlyWithPrompt = true),
            ),
        ) { pageQuery ->
            observedLimits.add(pageQuery.limit)
            pageCall++
            val baseId = (pageCall - 1) * 100L
            val items = (1L..100L).map { offset ->
                val id = baseId + offset
                val matches = offset <= 2L
                sampleImage(id = id, hasPrompt = true).copy(
                    baseModel = if (matches) "MOSS Image" else "SD 1.5",
                    meta = ParsedMetadata(
                        positivePrompt = if (matches) "studio portrait lighting $id" else "empty landscape $id",
                    ),
                )
            }
            Result.success(
                DiscoveryPage(
                    items = items,
                    nextCursor = "kw_cursor_${pageCall + 1}",
                ),
            )
        }.getOrThrow()

        assertEquals(5, pageCall)
        assertEquals(5, keywordRes.scannedPages)
        assertEquals(500, keywordRes.scannedCount)
        assertEquals(10, keywordRes.items.size)
        assertEquals(listOf(100, 100, 100, 100, 100), observedLimits)
        assertEquals("kw_cursor_6", keywordRes.nextCursor)

        // 2. Genre category scan ("anime") runs up to 5 pages x 100, excludes negativePrompt-only hits,
        //    and preserves pages 1..2 matches when page 3 fails (partial-failure resilience)
        val genreLimits = mutableListOf<Int>()
        var genreCall = 0
        val genreRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                genreCategoryId = "anime",
                limit = 24,
            ),
        ) { pageQuery ->
            genreLimits.add(pageQuery.limit)
            genreCall++
            when (genreCall) {
                1 -> Result.success(
                    DiscoveryPage(
                        items = listOf(
                            sampleImage(id = 1001L, hasPrompt = true).copy(
                                meta = ParsedMetadata(positivePrompt = "1girl, anime cel shading, vibrant"),
                            ),
                            sampleImage(id = 1002L, hasPrompt = true).copy(
                                meta = ParsedMetadata(
                                    positivePrompt = "raw photo realistic studio headshot",
                                    negativePrompt = "anime, 2d, manga",
                                ),
                            ),
                        ),
                        nextCursor = "genre_p2",
                    ),
                )
                2 -> Result.success(
                    DiscoveryPage(
                        items = listOf(
                            sampleImage(id = 2001L, hasPrompt = true).copy(
                                baseModel = "Illustrious",
                                meta = ParsedMetadata(positivePrompt = "fantasy knight"),
                            ),
                        ),
                        nextCursor = "genre_p3",
                    ),
                )
                else -> Result.failure(SocketTimeoutException("page 3 timeout"))
            }
        }.getOrThrow()

        assertEquals(listOf(100, 100, 100), genreLimits)
        assertEquals(2, genreRes.scannedPages)
        assertEquals(listOf("1001", "2001"), genreRes.items.map { it.id })
        assertEquals("genre_p3", genreRes.nextCursor)

        // 3. Native @author and #modelId without genre/filters stay on single-page native upstream fetch
        var authorCalls = 0
        var authorLimit = 0
        val authorRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                query = "@atelier_artist",
                limit = 24,
            ),
        ) { pageQuery ->
            authorCalls++
            authorLimit = pageQuery.limit
            Result.success(
                DiscoveryPage(
                    items = listOf(sampleImage(id = 3001L)),
                    nextCursor = "author_next",
                ),
            )
        }.getOrThrow()
        assertEquals(1, authorCalls)
        assertEquals(24, authorLimit)
        assertEquals("author_next", authorRes.nextCursor)

        var modelIdCalls = 0
        val modelIdRes = DiscoveryRepositoryImpl.fetchImagesWithBackfill(
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                query = "#998877",
                limit = 24,
            ),
        ) {
            modelIdCalls++
            Result.success(
                DiscoveryPage(
                    items = listOf(sampleImage(id = 4001L)),
                    nextCursor = "model_next",
                ),
            )
        }.getOrThrow()
        assertEquals(1, modelIdCalls)
        assertEquals("model_next", modelIdRes.nextCursor)
    }
}
