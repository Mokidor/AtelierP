package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.data.repository.DiscoveryRepositoryImpl
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.DiscoveryCatalogDefaults
import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.WorkflowTypeFilter
import com.mokidor.atelierp.domain.repository.DiscoveryCatalogCacheStore
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DiscoveryApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: DiscoveryApiClient
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        client = DiscoveryApiClient(baseClient = AtelierHttpClientFactory.createBaseClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testSite(nsfwEnabled: Boolean = false): DiscoverySiteConfig = DiscoverySiteConfig(
        id = "site-1",
        name = "Local Discovery Site",
        baseUrl = baseUrl,
        secretKeyId = "site-key-1",
        nsfwEnabled = nsfwEnabled,
    )

    @Test
    fun fetchImagesNeverSendsBrowsingLevelAndEnforcesNsfwAndWithMeta() = runTest {
        val sampleResponse = """
            {
              "items": [
                {
                  "id": 1001,
                  "url": "$baseUrl/media/sample_art.png",
                  "width": 1024,
                  "height": 1536,
                  "nsfw": false,
                  "nsfwLevel": "PG",
                  "username": "alice",
                  "stats": {"likeCount": 42, "heartCount": 8},
                  "meta": {
                    "prompt": "1girl, studio lighting, <lora:detail_v1:0.8>",
                    "negativePrompt": "lowres, blurry",
                    "seed": 9007199254740995,
                    "steps": 28,
                    "cfgScale": 6.5,
                    "sampler": "Euler a",
                    "Model": "anime_xl_v2",
                    "Size": "1024x1536"
                  }
                },
                {
                  "id": 1002,
                  "url": "$baseUrl/media/preview_clip.mp4?width=450",
                  "width": 720,
                  "height": 1280,
                  "nsfw": true,
                  "nsfwLevel": "Mature",
                  "username": "bob",
                  "stats": {"likeCount": 10},
                  "meta": null
                },
                {
                  "id": 1003,
                  "url": "$baseUrl/media/loop.WEBM",
                  "width": 512,
                  "height": 512,
                  "nsfwLevel": 8,
                  "username": "carol"
                }
              ],
              "metadata": {
                "nextCursor": "1003|555",
                "nextPage": "$baseUrl/api/v1/images?cursor=1003%7C555"
              }
            }
        """.trimIndent()

        // Test nsfw=false
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleResponse))
        val pageOff = client.fetchImages(
            site = testSite(nsfwEnabled = false),
            apiKey = "disc-secret-key",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                period = DiscoveryPeriod.WEEK,
                sort = DiscoverySort.MOST_REACTIONS,
                limit = 20,
                nsfw = false,
            ),
        ).getOrThrow()

        val reqOff = server.takeRequest()
        assertEquals(AtelierHttpClientFactory.BROWSER_USER_AGENT, reqOff.getHeader("User-Agent"))
        assertEquals("Bearer disc-secret-key", reqOff.getHeader("Authorization"))
        assertEquals("/api/v1/images", reqOff.requestUrl?.encodedPath)
        assertNull("browsingLevel must NEVER be sent", reqOff.requestUrl?.queryParameter("browsingLevel"))
        assertEquals("false", reqOff.requestUrl?.queryParameter("nsfw"))
        assertEquals("true", reqOff.requestUrl?.queryParameter("withMeta"))

        // Verify parsed items, video detection, nsfwLevel, meta, and nextCursor
        assertEquals(3, pageOff.items.size)
        assertEquals("1003|555", pageOff.nextCursor)
        assertEquals("$baseUrl/api/v1/images?cursor=1003%7C555", pageOff.nextPageUrl)

        val img1 = pageOff.items[0]
        assertEquals("1001", img1.id)
        assertFalse(img1.isVideo)
        assertFalse(img1.isNsfw)
        assertEquals("PG", img1.nsfwLevel)
        assertEquals("alice", img1.username)
        assertEquals(50, img1.statsLikes)
        assertNotNull(img1.meta)
        assertEquals("9007199254740995", img1.meta?.seed)
        assertEquals(28, img1.meta?.steps)
        assertEquals(6.5, img1.meta?.cfg ?: 0.0, 0.001)
        assertEquals("anime_xl_v2", img1.meta?.baseModel)
        assertEquals(1, img1.meta?.loras?.size)
        assertEquals("detail_v1", img1.meta?.loras?.first()?.name)

        val img2 = pageOff.items[1]
        assertTrue(img2.isVideo)
        assertTrue(img2.isNsfw)
        assertEquals("Mature", img2.nsfwLevel)
        assertNull(img2.meta)

        val img3 = pageOff.items[2]
        assertTrue(img3.isVideo)
        assertTrue(img3.isNsfw)
        assertEquals("X", img3.nsfwLevel)

        // Test nsfw=true
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        assertTrue(
            client.fetchImages(
                site = testSite(nsfwEnabled = true),
                apiKey = null,
                query = DiscoveryQuery(tab = DiscoveryTab.IMAGES, nsfw = true),
            ).isSuccess,
        )
        val reqOn = server.takeRequest()
        assertNull(reqOn.getHeader("Authorization"))
        assertNull("browsingLevel must NEVER be sent", reqOn.requestUrl?.queryParameter("browsingLevel"))
        assertEquals("true", reqOn.requestUrl?.queryParameter("nsfw"))
        assertEquals("true", reqOn.requestUrl?.queryParameter("withMeta"))
    }

    @Test
    fun fetchModelsOmitsPeriodWhenQueryPresentAndUsesTypesWorkflows() = runTest {
        val modelResponse = """
            {
              "items": [
                {
                  "id": 2001,
                  "name": "Flux Studio Workflow",
                  "type": "Workflows",
                  "nsfw": false,
                  "nsfwLevel": 1,
                  "creator": {"username": "maker"},
                  "stats": {"downloadCount": 3210, "rating": 4.95},
                  "tags": ["flux", "workflow"],
                  "modelVersions": [
                    {
                      "id": 9001,
                      "name": "v2.0",
                      "baseModel": "Flux.1 D",
                      "trainedWords": ["studio_look"],
                      "downloadUrl": "$baseUrl/api/download/models/9001",
                      "files": [
                        {
                          "id": 7001,
                          "name": "flux_studio_api.json",
                          "sizeKB": 12.5,
                          "primary": true,
                          "downloadUrl": "$baseUrl/api/download/models/9001?type=Workflow"
                        }
                      ],
                      "images": [
                        {
                          "id": 8001,
                          "url": "$baseUrl/preview/demo.webm",
                          "width": 1024,
                          "height": 1024,
                          "nsfwLevel": "PG13"
                        }
                      ]
                    }
                  ]
                }
              ],
              "metadata": {
                "nextCursor": "next-wf-cursor"
              }
            }
        """.trimIndent()

        // 1. Models search WITH query -> period MUST be omitted, browsingLevel MUST be absent
        server.enqueue(MockResponse().setResponseCode(200).setBody(modelResponse))
        val searchPage = client.fetchModels(
            site = testSite(),
            apiKey = null,
            query = DiscoveryQuery(
                tab = DiscoveryTab.MODELS,
                period = DiscoveryPeriod.MONTH,
                sort = DiscoverySort.MOST_DOWNLOADED,
                query = "flux lora",
                baseModel = "Flux.1 D",
                nsfw = false,
            ),
        ).getOrThrow()

        val reqSearch = server.takeRequest()
        assertEquals("/api/v1/models", reqSearch.requestUrl?.encodedPath)
        assertNull("browsingLevel must NEVER be sent", reqSearch.requestUrl?.queryParameter("browsingLevel"))
        assertNull("period must be omitted when query is non-blank", reqSearch.requestUrl?.queryParameter("period"))
        assertEquals("flux lora", reqSearch.requestUrl?.queryParameter("query"))
        assertEquals("Flux.1 D", reqSearch.requestUrl?.queryParameter("baseModels"))
        assertEquals("false", reqSearch.requestUrl?.queryParameter("nsfw"))

        assertEquals(1, searchPage.items.size)
        assertEquals("next-wf-cursor", searchPage.nextCursor)
        val model = searchPage.items[0]
        assertEquals("2001", model.id)
        assertEquals("Flux Studio Workflow", model.name)
        assertEquals("maker", model.creatorName)
        assertEquals(3210, model.downloadCount)
        assertEquals(1, model.versions.size)
        assertEquals("flux_studio_api.json", model.versions[0].files[0].name)
        assertTrue(model.versions[0].previewImages[0].isVideo)
        assertEquals("PG13", model.versions[0].previewImages[0].nsfwLevel)
        assertFalse(model.versions[0].previewImages[0].isNsfw)

        // 2. Workflows tab WITHOUT query -> types=Workflows and period MUST be included
        server.enqueue(MockResponse().setResponseCode(200).setBody(modelResponse))
        assertTrue(
            client.fetchModels(
                site = testSite(),
                apiKey = null,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.WORKFLOWS,
                    period = DiscoveryPeriod.WEEK,
                    sort = DiscoverySort.NEWEST,
                    query = "",
                    nsfw = false,
                ),
            ).isSuccess,
        )
        val reqWorkflows = server.takeRequest()
        assertNull("browsingLevel must NEVER be sent", reqWorkflows.requestUrl?.queryParameter("browsingLevel"))
        assertEquals("Workflows", reqWorkflows.requestUrl?.queryParameter("types"))
        assertEquals("Week", reqWorkflows.requestUrl?.queryParameter("period"))
        assertNull(reqWorkflows.requestUrl?.queryParameter("query"))
    }

    @Test
    fun downloadsRawAndZippedWorkflowJsonAndMediaBytes() = runTest {
        val rawWorkflow = """{"1":{"class_type":"KSampler","inputs":{}}}"""

        // Raw JSON workflow
        server.enqueue(MockResponse().setResponseCode(200).setBody(rawWorkflow))
        val downloadedRaw = client.downloadWorkflowJson(
            site = testSite(),
            apiKey = "wf-key",
            downloadUrl = "$baseUrl/api/download/models/9001",
        ).getOrThrow()
        assertEquals(rawWorkflow, downloadedRaw)
        val wfReq = server.takeRequest()
        assertEquals("Bearer wf-key", wfReq.getHeader("Authorization"))

        // ZIP archive containing JSON workflow
        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("workflow_api.json"))
                zos.write(rawWorkflow.toByteArray())
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(okio.Buffer().write(zipBytes)),
        )
        val downloadedZip = client.downloadWorkflowJson(
            site = testSite(),
            apiKey = null,
            downloadUrl = "$baseUrl/api/download/models/9002",
        ).getOrThrow()
        assertEquals(rawWorkflow, downloadedZip)

        // Media bytes
        val media = byteArrayOf(1, 2, 3, 4, 5)
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(media)))
        val gotMedia = client.downloadMediaBytes(testSite(), null, "$baseUrl/media/img.png").getOrThrow()
        assertArrayEquals(media, gotMedia)
    }

    @Test
    fun mapsHttp403ToForbiddenAppError() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"Forbidden"}"""))
        val res = client.fetchImages(testSite(), null, DiscoveryQuery(tab = DiscoveryTab.IMAGES))
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is AppError.Forbidden403)
    }

    @Test
    fun parsesNonStandardComfyUndefinedWithRgthreePowerLoraAndCivitaiResources() = runTest {
        val rawComfyWithUndefined = """
            {
              "prompt": {
                "1": {
                  "class_type": "UNETLoader",
                  "inputs": {"unet_name": "flux_krea_dev.safetensors"}
                },
                "2": {
                  "class_type": "Power Lora Loader (rgthree)",
                  "inputs": {
                    "model": ["1", 0],
                    "lora_1": {"on": true, "lora": "styles/neon_cyber.safetensors", "strength": 0.85},
                    "lora_2": {"on": false, "lora": "disabled_lora.safetensors", "strength": 1.0}
                  }
                },
                "3": {
                  "class_type": "CLIPTextEncode",
                  "inputs": {"text": "cinematic neon rain portrait"}
                },
                "4": {
                  "class_type": "KSampler",
                  "inputs": {
                    "model": ["2", 0],
                    "positive": ["3", 0],
                    "seed": 42424242,
                    "steps": 24,
                    "cfg": 1.0,
                    "sampler_name": "euler",
                    "scheduler": "simple"
                  }
                }
              },
              "workflow": undefined
            }
        """.trimIndent()
        val encodedComfy = Json.encodeToString(rawComfyWithUndefined)

        val responseBody = """
            {
              "items": [
                {
                  "id": 77701,
                  "postId": 88802,
                  "url": "$baseUrl/media/comfy_art.png",
                  "width": 1024,
                  "height": 1536,
                  "nsfw": false,
                  "nsfwLevel": "PG",
                  "username": "comfy_author",
                  "stats": {"likeCount": 120},
                  "meta": {
                    "comfy": $encodedComfy,
                    "civitaiResources": [
                      {"type": "lora", "modelVersionId": 55001, "weight": 0.7}
                    ]
                  }
                }
              ],
              "metadata": {}
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(responseBody))
        val page = client.fetchImages(
            site = testSite(),
            apiKey = null,
            query = DiscoveryQuery(tab = DiscoveryTab.IMAGES),
        ).getOrThrow()

        assertEquals(1, page.items.size)
        val item = page.items[0]
        assertEquals("77701", item.id)
        assertEquals("88802", item.postId)
        assertTrue("Expected workflow captured despite 'workflow: undefined'", item.hasWorkflow)
        assertEquals(4, item.workflowNodeCount)
        assertNotNull(item.meta?.workflowApiJson)
        assertNull(item.meta?.workflowUiJson)
        assertEquals(2, item.loraCount)
        assertTrue(item.resources.any { it.fileName.contains("neon_cyber.safetensors") && it.weight == 0.85f })
        assertFalse(item.resources.any { it.fileName.contains("disabled_lora.safetensors") })
        assertTrue(item.resources.any { it.modelVersionId == "55001" && it.weight == 0.7f })
        assertTrue(item.resources.any { it.fileName.contains("flux_krea_dev.safetensors") })
    }

    @Test
    fun fetchImageByPostIdFallsBackFromNsfwTrueEmptyToNsfwFalseWithoutBrowsingLevel() = runTest {
        val rawComfy = Json.encodeToString(
            """{"prompt":{"1":{"class_type":"KSampler","inputs":{"seed":123,"steps":20,"cfg":7.0}},"2":{"class_type":"SaveImage","inputs":{}}}}""",
        )

        // 1st attempt (nsfw=true) returns empty items
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        // 2nd attempt (nsfw=false) returns the post's images
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "items": [
                    {
                      "id": 9001,
                      "postId": 50001,
                      "url": "$baseUrl/media/other.png",
                      "width": 512,
                      "height": 512,
                      "meta": null
                    },
                    {
                      "id": 9002,
                      "postId": 50001,
                      "url": "$baseUrl/media/target.png",
                      "width": 1024,
                      "height": 1024,
                      "meta": {
                        "prompt": "sunlit garden",
                        "comfy": $rawComfy
                      }
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val resolved = client.fetchImageByPostId(
            site = testSite(),
            apiKey = "post-key",
            postId = "50001",
            targetImageId = "9002",
        ).getOrThrow()

        assertNotNull(resolved)
        assertEquals("9002", resolved?.id)
        assertEquals("50001", resolved?.postId)
        assertTrue(resolved?.hasWorkflow == true)
        assertEquals(2, resolved?.workflowNodeCount)

        val req1 = server.takeRequest()
        assertEquals("/api/v1/images", req1.requestUrl?.encodedPath)
        assertEquals("50001", req1.requestUrl?.queryParameter("postId"))
        assertEquals("true", req1.requestUrl?.queryParameter("withMeta"))
        assertEquals("true", req1.requestUrl?.queryParameter("nsfw"))
        assertNull("browsingLevel must NEVER be sent", req1.requestUrl?.queryParameter("browsingLevel"))
        assertEquals("Bearer post-key", req1.getHeader("Authorization"))

        val req2 = server.takeRequest()
        assertEquals("/api/v1/images", req2.requestUrl?.encodedPath)
        assertEquals("50001", req2.requestUrl?.queryParameter("postId"))
        assertEquals("true", req2.requestUrl?.queryParameter("withMeta"))
        assertEquals("false", req2.requestUrl?.queryParameter("nsfw"))
        assertNull("browsingLevel must NEVER be sent", req2.requestUrl?.queryParameter("browsingLevel"))
    }

    @Test
    fun resolveModelVersionByIdAndHashAndEnrichResourcesConcurrently() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/v1/model-versions/55001" -> MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "id": 55001,
                      "name": "v2.0",
                      "baseModel": "Flux.1 D",
                      "trainedWords": ["cyber_neon", "rain_glow"],
                      "downloadUrl": "$baseUrl/api/download/models/55001",
                      "model": {
                        "name": "Neon Cyber Style",
                        "type": "LORA"
                      },
                      "files": [
                        {
                          "name": "neon_cyber.safetensors",
                          "primary": true,
                          "downloadUrl": "$baseUrl/api/download/models/55001?type=Model",
                          "hashes": {
                            "AutoV2": "ABCD123456",
                            "SHA256": "ABCD1234567890FEDCBA"
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                "/api/v1/model-versions/by-hash/DEADBEEF99" -> MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "id": 66002,
                      "name": "v1.5",
                      "baseModel": "SDXL 1.0",
                      "trainedWords": [],
                      "downloadUrl": "$baseUrl/api/download/models/66002",
                      "model": {
                        "name": "Studio Anime XL",
                        "type": "Checkpoint"
                      },
                      "files": [
                        {
                          "name": "studio_anime_xl_v15.safetensors",
                          "primary": true,
                          "downloadUrl": "$baseUrl/api/download/models/66002?type=Model",
                          "hashes": {
                            "AutoV2": "DEADBEEF99"
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                "/api/v1/model-versions/99999" -> MockResponse().setResponseCode(404)
                else -> MockResponse().setResponseCode(404)
            }
        }

        val fakeSecretStore = object : SecretStore {
            override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) = Unit
            override suspend fun getServerSecret(secretKeyId: String): ServerSecret? = null
            override suspend fun deleteServerSecret(secretKeyId: String) = Unit
            override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) = Unit
            override suspend fun getSiteApiKey(secretKeyId: String): String? = "enrich-api-key"
            override suspend fun deleteSiteApiKey(secretKeyId: String) = Unit
        }

        val repo = DiscoveryRepositoryImpl(apiClient = client, secretStore = fakeSecretStore)
        val site = testSite()

        // Direct lookups
        val byId = repo.resolveModelVersionById(site, "55001").getOrThrow()
        assertNotNull(byId)
        assertEquals("Neon Cyber Style", byId?.modelName)
        assertEquals("v2.0", byId?.versionName)
        assertEquals("LORA", byId?.modelType)
        assertEquals("Flux.1 D", byId?.baseModel)
        assertEquals("neon_cyber.safetensors", byId?.fileName)
        assertEquals("$baseUrl/api/download/models/55001?type=Model", byId?.downloadUrl)
        assertEquals("ABCD123456", byId?.sha256OrAutoV2Hash)
        assertEquals("loras", byId?.suggestedSubdir)
        assertEquals(listOf("cyber_neon", "rain_glow"), byId?.trainedWords)

        val byHash = repo.resolveModelVersionByHash(site, "DEADBEEF99").getOrThrow()
        assertNotNull(byHash)
        assertEquals("Studio Anime XL", byHash?.modelName)
        assertEquals("Checkpoint", byHash?.modelType)
        assertEquals("checkpoints", byHash?.suggestedSubdir)

        val missing = repo.resolveModelVersionById(site, "99999").getOrThrow()
        assertNull(missing)

        // Concurrent enrichment including versionId lookup, hash fallback, duplicate collapse, and non-fatal 404
        val rawResources = listOf(
            PromptResource(
                name = "LORA #55001",
                type = "LORA",
                weight = 0.75f,
                modelVersionId = "55001",
            ),
            PromptResource(
                name = "neon_cyber",
                fileName = "styles/neon_cyber.safetensors",
                type = "LORA",
                weight = 0.75f,
            ),
            PromptResource(
                name = "Checkpoint #DEADBEEF99",
                type = "Checkpoint",
                modelVersionId = "99999",
                hash = "DEADBEEF99",
            ),
            PromptResource(
                name = "LORA #99999",
                type = "LORA",
                weight = 0.5f,
                modelVersionId = "99999",
            ),
        )

        val enriched = repo.enrichResources(site, rawResources)
        assertEquals(3, enriched.size)

        val lora = enriched.first { it.modelVersionId == "55001" }
        assertEquals("Neon Cyber Style", lora.name)
        assertEquals("neon_cyber.safetensors", lora.fileName.substringAfterLast('/'))
        assertEquals(0.75f, lora.weight)
        assertEquals("$baseUrl/api/download/models/55001?type=Model", lora.downloadUrl)
        assertEquals("ABCD123456", lora.hash)
        assertEquals("loras", lora.suggestedSubdir)

        val checkpoint = enriched.first { it.hash == "DEADBEEF99" }
        assertEquals("Studio Anime XL", checkpoint.name)
        assertEquals("studio_anime_xl_v15.safetensors", checkpoint.fileName)
        assertEquals("$baseUrl/api/download/models/66002?type=Model", checkpoint.downloadUrl)
        assertEquals("checkpoints", checkpoint.suggestedSubdir)

        val unresolved = enriched.first { it.modelVersionId == "99999" }
        assertEquals("LORA #99999", unresolved.name)
        assertNull(unresolved.downloadUrl)
    }

    @Test
    fun searchModelsByFilenameEnforcesStrictV1QueryRulesAndRanksExactBasenameFirst() = runTest {
        val responseBody = """
            {
              "items": [
                {
                  "id": 3001,
                  "name": "Neon Cyber Style",
                  "type": "LORA",
                  "modelVersions": [
                    {
                      "id": 4001,
                      "name": "v2.0 ckpt",
                      "baseModel": "Flux.1 D",
                      "downloadUrl": "$baseUrl/api/download/models/4001",
                      "files": [
                        {
                          "name": "neon-cyber-v2.ckpt",
                          "primary": true,
                          "downloadUrl": "$baseUrl/api/download/models/4001?type=Model"
                        }
                      ]
                    },
                    {
                      "id": 4002,
                      "name": "v2.0 safetensors",
                      "baseModel": "Flux.1 D",
                      "downloadUrl": "$baseUrl/api/download/models/4002",
                      "files": [
                        {
                          "name": "neon_cyber_v2.safetensors",
                          "primary": true,
                          "downloadUrl": "$baseUrl/api/download/models/4002?type=Model",
                          "hashes": {"AutoV2": "FACE123456"}
                        },
                        {
                          "name": "completely_unrelated.safetensors",
                          "primary": false,
                          "downloadUrl": "$baseUrl/api/download/models/4002?type=Other"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(responseBody))
        val matches = client.searchModelsByFilename(
            site = testSite(nsfwEnabled = true),
            apiKey = "search-key-1",
            fileName = "styles/neon_cyber_v2.safetensors",
        ).getOrThrow()

        val req = server.takeRequest()
        assertEquals("/api/v1/models", req.requestUrl?.encodedPath)
        assertEquals("neon_cyber_v2", req.requestUrl?.queryParameter("query"))
        assertEquals("true", req.requestUrl?.queryParameter("nsfw"))
        assertNull("browsingLevel must NEVER be sent", req.requestUrl?.queryParameter("browsingLevel"))
        assertNull("period must NEVER be sent with query", req.requestUrl?.queryParameter("period"))
        assertEquals("Bearer search-key-1", req.getHeader("Authorization"))

        assertEquals(2, matches.size)
        // Exact basename match ranks first ahead of normalized stem match; unrelated file excluded
        assertEquals("neon_cyber_v2.safetensors", matches[0].fileName)
        assertEquals("4002", matches[0].modelVersionId)
        assertEquals("$baseUrl/api/download/models/4002?type=Model", matches[0].downloadUrl)
        assertEquals("FACE123456", matches[0].sha256OrAutoV2Hash)
        assertEquals("loras", matches[0].suggestedSubdir)
        assertEquals("neon-cyber-v2.ckpt", matches[1].fileName)
    }

    @Test
    fun fetchEnumsAndTagsWithCatalogCacheTtlForceRefreshAndOfflineFallback() = runTest {
        val fakeSecretStore = object : SecretStore {
            override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) = Unit
            override suspend fun getServerSecret(secretKeyId: String): ServerSecret? = null
            override suspend fun deleteServerSecret(secretKeyId: String) = Unit
            override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) = Unit
            override suspend fun getSiteApiKey(secretKeyId: String): String? = "catalog-api-key"
            override suspend fun deleteSiteApiKey(secretKeyId: String) = Unit
        }
        val cacheMap = LinkedHashMap<String, DiscoverySiteCatalog>()
        val fakeCacheStore = object : DiscoveryCatalogCacheStore {
            override suspend fun getCachedCatalog(siteId: String): DiscoverySiteCatalog? = cacheMap[siteId]
            override suspend fun saveCatalog(catalog: DiscoverySiteCatalog) {
                cacheMap[catalog.siteId] = catalog
            }
            override suspend fun clearCatalog(siteId: String) {
                cacheMap.remove(siteId)
            }
        }
        val repo = DiscoveryRepositoryImpl(
            apiClient = client,
            secretStore = fakeSecretStore,
            catalogCacheStore = fakeCacheStore,
        )
        val site = testSite()

        var enumsHits = 0
        var tagsHits = 0
        // 1. Live fetch with mixed array + object-map enum schemas and /api/v1/tags?limit=40
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/api/v1/enums" -> {
                    enumsHits++
                    assertEquals("Bearer catalog-api-key", request.getHeader("Authorization"))
                    MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "ActiveBaseModel": ["MOSS Image", "Flux.1 D", "Anima"],
                          "BaseModel": {
                            "MOSSImage": "MOSS Image",
                            "Flux1D": "Flux.1 D",
                            "Anima": "Anima",
                            "SD15": "SD 1.5"
                          },
                          "ModelType": {
                            "Checkpoint": "Checkpoint",
                            "LORA": "LORA",
                            "Workflows": "Workflows",
                            "ComfyWorkflows": "ComfyWorkflows"
                          }
                        }
                        """.trimIndent(),
                    )
                }
                "/api/v1/tags" -> {
                    tagsHits++
                    assertEquals("40", request.requestUrl?.queryParameter("limit"))
                    assertEquals("Bearer catalog-api-key", request.getHeader("Authorization"))
                    MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "items": [
                            {"name": " anime "},
                            {"name": "cyberpunk"},
                            {"name": "ANIME"},
                            {"name": "portrait"}
                          ]
                        }
                        """.trimIndent(),
                    )
                }
                else -> MockResponse().setResponseCode(404)
            }
        }

        val fresh = repo.fetchSiteCatalog(site, forceRefresh = false)
        assertFalse(fresh.isFallback)
        assertEquals(listOf("MOSS Image", "Flux.1 D", "Anima"), fresh.activeBaseModels)
        assertEquals(listOf("MOSS Image", "Flux.1 D", "Anima", "SD 1.5"), fresh.allBaseModels)
        assertEquals(listOf("Checkpoint", "LORA", "Workflows", "ComfyWorkflows"), fresh.modelTypes)
        assertEquals(listOf("anime", "cyberpunk", "portrait"), fresh.popularTags)
        assertEquals(1, enumsHits)
        assertEquals(1, tagsHits)

        // 2. Within 30-min TTL: returns cached catalog with ZERO additional network requests
        val cachedHit = repo.fetchSiteCatalog(site, forceRefresh = false)
        assertEquals(fresh, cachedHit)
        assertEquals(1, enumsHits)
        assertEquals(1, tagsHits)

        // 3. forceRefresh=true bypasses valid TTL cache and re-fetches
        val refreshed = repo.fetchSiteCatalog(site, forceRefresh = true)
        assertFalse(refreshed.isFallback)
        assertEquals(2, enumsHits)
        assertEquals(2, tagsHits)

        // 4. Offline / 500 with stale cache present -> returns stale cache safely
        cacheMap[site.id] = fresh.copy(fetchedAtMs = System.currentTimeMillis() - DiscoverySiteCatalog.DEFAULT_TTL_MS - 60_000L)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setResponseCode(500)
        }
        val staleFallback = repo.fetchSiteCatalog(site, forceRefresh = false)
        assertFalse(staleFallback.isFallback)
        assertEquals(fresh.activeBaseModels, staleFallback.activeBaseModels)

        // 5. Offline / 500 with NO cache -> returns built-in fallbackCatalog
        cacheMap.clear()
        val offlineFallback = repo.fetchSiteCatalog(site, forceRefresh = false)
        assertTrue(offlineFallback.isFallback)
        assertEquals(DiscoveryCatalogDefaults.defaultActiveBaseModels, offlineFallback.activeBaseModels)
    }

    @Test
    fun fetchImagesPassesBaseModelsParsesBaseModelAndRoutesAuthorAndModelIdWithoutPeriodOrBrowsingLevel() = runTest {
        val sampleBody = """
            {
              "items": [
                {
                  "id": 601,
                  "url": "$baseUrl/media/moss_art.png",
                  "width": 1024,
                  "height": 1024,
                  "baseModel": "MOSS Image",
                  "username": "alice_creator",
                  "meta": {"prompt": "celestial palace"}
                },
                {
                  "id": 602,
                  "url": "$baseUrl/media/meta_fallback.png",
                  "width": 1024,
                  "height": 1024,
                  "username": "bob_creator",
                  "meta": {"prompt": "forest", "baseModel": "Flux.2"}
                }
              ],
              "metadata": {}
            }
        """.trimIndent()

        // 1. baseModels passthrough + parsing both top-level and meta.baseModel
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleBody))
        val page = client.fetchImages(
            site = testSite(),
            apiKey = null,
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                baseModel = "MOSS Image",
                period = DiscoveryPeriod.WEEK,
            ),
        ).getOrThrow()

        val reqBaseModel = server.takeRequest()
        assertEquals("/api/v1/images", reqBaseModel.requestUrl?.encodedPath)
        assertEquals("MOSS Image", reqBaseModel.requestUrl?.queryParameter("baseModels"))
        assertEquals("Week", reqBaseModel.requestUrl?.queryParameter("period"))
        assertNull("browsingLevel must NEVER be sent", reqBaseModel.requestUrl?.queryParameter("browsingLevel"))
        assertEquals("MOSS Image", page.items[0].baseModel)
        assertEquals("Flux.2", page.items[1].baseModel)

        // 2. @author smart search -> username=alice_creator, period OMITTED, ZERO browsingLevel
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        assertTrue(
            client.fetchImages(
                site = testSite(),
                apiKey = null,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.IMAGES,
                    query = "@alice_creator",
                    period = DiscoveryPeriod.MONTH,
                ),
            ).isSuccess,
        )
        val reqAuthor = server.takeRequest()
        assertEquals("alice_creator", reqAuthor.requestUrl?.queryParameter("username"))
        assertNull("period must be omitted when username is set", reqAuthor.requestUrl?.queryParameter("period"))
        assertNull("browsingLevel must NEVER be sent", reqAuthor.requestUrl?.queryParameter("browsingLevel"))

        // 3. #modelId smart search -> modelId=98765, period OMITTED, ZERO browsingLevel
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        assertTrue(
            client.fetchImages(
                site = testSite(),
                apiKey = null,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.IMAGES,
                    query = "#98765",
                    period = DiscoveryPeriod.WEEK,
                ),
            ).isSuccess,
        )
        val reqModelId = server.takeRequest()
        assertEquals("98765", reqModelId.requestUrl?.queryParameter("modelId"))
        assertNull("period must be omitted when modelId is set", reqModelId.requestUrl?.queryParameter("period"))
        assertNull("browsingLevel must NEVER be sent", reqModelId.requestUrl?.queryParameter("browsingLevel"))
    }

    @Test
    fun fetchModelsPassesTagAndWorkflowsDualTypesWithoutBrowsingLevel() = runTest {
        // 1. Models tab with tag + username
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        assertTrue(
            client.fetchModels(
                site = testSite(),
                apiKey = null,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.MODELS,
                    tag = "cyberpunk",
                    username = "neon_maker",
                    baseModel = "MOSS Image",
                ),
            ).isSuccess,
        )
        val reqTag = server.takeRequest()
        assertEquals("/api/v1/models", reqTag.requestUrl?.encodedPath)
        assertEquals("cyberpunk", reqTag.requestUrl?.queryParameter("tag"))
        assertEquals("neon_maker", reqTag.requestUrl?.queryParameter("username"))
        assertEquals("MOSS Image", reqTag.requestUrl?.queryParameter("baseModels"))
        assertNull("browsingLevel must NEVER be sent", reqTag.requestUrl?.queryParameter("browsingLevel"))

        // 2. Workflows tab ALL -> repeated types=Workflows&types=ComfyWorkflows
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        assertTrue(
            client.fetchModels(
                site = testSite(),
                apiKey = null,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.WORKFLOWS,
                    workflowTypeFilter = WorkflowTypeFilter.ALL,
                ),
            ).isSuccess,
        )
        val reqDualWf = server.takeRequest()
        assertEquals(
            listOf("Workflows", "ComfyWorkflows"),
            reqDualWf.requestUrl?.queryParameterValues("types"),
        )
        assertNull("browsingLevel must NEVER be sent", reqDualWf.requestUrl?.queryParameter("browsingLevel"))

        // 3. Workflows tab COMFY_WORKFLOWS -> single types=ComfyWorkflows
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items":[],"metadata":{}}"""))
        assertTrue(
            client.fetchModels(
                site = testSite(),
                apiKey = null,
                query = DiscoveryQuery(
                    tab = DiscoveryTab.WORKFLOWS,
                    workflowTypeFilter = WorkflowTypeFilter.COMFY_WORKFLOWS,
                ),
            ).isSuccess,
        )
        val reqComfyWf = server.takeRequest()
        assertEquals(listOf("ComfyWorkflows"), reqComfyWf.requestUrl?.queryParameterValues("types"))
        assertNull("browsingLevel must NEVER be sent", reqComfyWf.requestUrl?.queryParameter("browsingLevel"))
    }

    @Test
    fun rejectsOversizedZipBombOversizedMediaAndRedactsInvalidApiKey() = runTest {
        // 1. P0 #2: Discovery API key with zero-width space throws redacted error NOT leaking key
        val poisonedKey = "disc_secret_key_\u200B_leakcheck"
        val authFail = client.fetchImages(
            site = testSite(),
            apiKey = poisonedKey,
            query = DiscoveryQuery(tab = DiscoveryTab.IMAGES),
        )
        assertTrue(authFail.isFailure)
        val authErr = authFail.exceptionOrNull() as? AppError
        assertNotNull(authErr)
        assertFalse(
            "Error must NOT leak discovery API key: ${authErr?.userMessage}",
            authErr!!.userMessage.contains("disc_secret_key") || authErr.userMessage.contains("leakcheck"),
        )

        // 2. P1 #5: ZIP archive whose .json entry expands > 10 MB is rejected cleanly without OOM
        val zipBombBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("bomb.json"))
                val chunk = ByteArray(64 * 1024) { ' '.code.toByte() }
                // 11 MB of spaces compresses to ~12 KB in ZIP but exceeds the 10 MB extraction cap
                repeat(176) { zos.write(chunk) }
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(okio.Buffer().write(zipBombBytes)),
        )
        val zipRes = client.downloadWorkflowJson(
            site = testSite(),
            apiKey = null,
            downloadUrl = "$baseUrl/api/download/models/bomb",
        )
        assertTrue("Expected ZIP bomb to be rejected", zipRes.isFailure)
        assertTrue(zipRes.exceptionOrNull() is AppError.ParseError)
        assertTrue((zipRes.exceptionOrNull() as AppError).userMessage.contains("10 MB"))
        server.takeRequest()

        // 3. P1 #5: Media download with Content-Length > 50 MB is rejected cleanly before reading body
        val oversizedHeader = (DiscoveryApiClient.MAX_MEDIA_DOWNLOAD_BYTES + 1024L).toString()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("tiny")
                .setHeader("Content-Length", oversizedHeader),
        )
        val mediaRes = client.downloadMediaBytes(
            site = testSite(),
            apiKey = null,
            url = "$baseUrl/media/huge_video.mp4",
        )
        assertTrue("Expected >50 MB media download to be rejected", mediaRes.isFailure)
        assertTrue((mediaRes.exceptionOrNull() as AppError).userMessage.contains("50 MB"))
    }
}
