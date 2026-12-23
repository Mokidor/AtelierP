package com.mokidor.atelierp.data.sync

import com.mokidor.atelierp.data.network.AtelierHttpClientFactory
import com.mokidor.atelierp.data.network.DiscoveryApiClient
import com.mokidor.atelierp.data.repository.DiscoveryRepositoryImpl
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class ModelDownloadUrlResolverTest {

    private lateinit var discoveryServer: MockWebServer
    private lateinit var hubServer: MockWebServer
    private lateinit var discoveryBaseUrl: String
    private lateinit var hubBaseUrl: String

    @BeforeEach
    fun setUp() {
        discoveryServer = MockWebServer().apply { start() }
        hubServer = MockWebServer().apply { start() }
        discoveryBaseUrl = discoveryServer.url("/").toString().trimEnd('/')
        hubBaseUrl = hubServer.url("/").toString().trimEnd('/')
    }

    @AfterEach
    fun tearDown() {
        discoveryServer.shutdown()
        hubServer.shutdown()
    }

    private class FakeSettingsStore(
        initial: DependencySyncSettings = DependencySyncSettings(),
    ) : DependencySettingsStore {
        val state = MutableStateFlow(initial)
        override val settings: Flow<DependencySyncSettings> = state
        override suspend fun setAutoDownloadOnCollect(enabled: Boolean) {
            state.value = state.value.copy(autoDownloadOnCollect = enabled)
        }
        override suspend fun setOpenWeightsHubBaseUrl(url: String) {
            state.value = state.value.copy(openWeightsHubBaseUrl = url)
        }
        override suspend fun setWeightsIndexHubBaseUrl(url: String) {
            state.value = state.value.copy(weightsIndexHubBaseUrl = url)
        }
        override suspend fun upsertCatalogOverride(entry: OpenWeightCatalogEntry) {
            state.value = state.value.copy(
                customCatalogOverrides = state.value.customCatalogOverrides.filterNot {
                    it.fileName.equals(entry.fileName, ignoreCase = true)
                } + entry,
            )
        }
        override suspend fun removeCatalogOverride(fileName: String) {
            state.value = state.value.copy(
                customCatalogOverrides = state.value.customCatalogOverrides.filterNot {
                    it.fileName.equals(fileName, ignoreCase = true)
                },
            )
        }
    }

    private val fakeSecretStore = object : SecretStore {
        override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) = Unit
        override suspend fun getServerSecret(secretKeyId: String): ServerSecret? = null
        override suspend fun deleteServerSecret(secretKeyId: String) = Unit
        override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) = Unit
        override suspend fun getSiteApiKey(secretKeyId: String): String? = "resolver-site-key"
        override suspend fun deleteSiteApiKey(secretKeyId: String) = Unit
    }

    private fun testDiscoverySite(): DiscoverySiteConfig = DiscoverySiteConfig(
        id = "site-local-1",
        name = "Local Discovery",
        baseUrl = discoveryBaseUrl,
        secretKeyId = "key-1",
        nsfwEnabled = false,
        isActive = true,
    )

    private fun buildResolver(
        settings: DependencySyncSettings = DependencySyncSettings(),
        perItemTimeoutMs: Long = 3_000L,
    ): ModelDownloadUrlResolver {
        val okHttp = AtelierHttpClientFactory.createBaseClient()
        val discoveryApi = DiscoveryApiClient(baseClient = okHttp)
        val discoveryRepo = DiscoveryRepositoryImpl(apiClient = discoveryApi, secretStore = fakeSecretStore)
        return ModelDownloadUrlResolver(
            discoveryRepository = discoveryRepo,
            dependencySettingsStore = FakeSettingsStore(settings),
            httpClient = okHttp,
            perItemTimeoutMs = perItemTimeoutMs,
        )
    }

    @Test
    fun `strict 4-tier priority resolves Tier 1 embedded, Tier 2 catalog and override, Tier 3 ID and hash, and Tier 4a discovery and Tier 4b hub siblings`() =
        runBlocking {
            discoveryServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                    "/api/v1/model-versions/7001" -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "id": 7001,
                          "name": "v1.0",
                          "downloadUrl": "$discoveryBaseUrl/api/download/models/7001",
                          "model": {"name": "Flux Turbo UNET", "type": "Checkpoint"},
                          "files": [
                            {
                              "name": "flux_turbo_unet.safetensors",
                              "primary": true,
                              "downloadUrl": "$discoveryBaseUrl/api/download/models/7001?type=Model",
                              "hashes": {"AutoV2": "AAA1112223"}
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                    "/api/v1/model-versions/by-hash/BBB4445556" -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "id": 7002,
                          "name": "v2.0",
                          "downloadUrl": "$discoveryBaseUrl/api/download/models/7002",
                          "model": {"name": "Studio Ink LoRA", "type": "LORA"},
                          "files": [
                            {
                              "name": "studio_ink_v2.safetensors",
                              "primary": true,
                              "downloadUrl": "$discoveryBaseUrl/api/download/models/7002?type=Model",
                              "hashes": {"AutoV2": "BBB4445556"}
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                    "/api/v1/models" -> {
                        val query = request.requestUrl?.queryParameter("query").orEmpty()
                        assertNull(request.requestUrl?.queryParameter("browsingLevel"))
                        assertNull(request.requestUrl?.queryParameter("period"))
                        when (query) {
                            "exact_discovery_lora" -> MockResponse().setResponseCode(200).setBody(
                                """
                                {
                                  "items": [
                                    {
                                      "id": 8001,
                                      "name": "Exact Discovery LoRA",
                                      "type": "LORA",
                                      "modelVersions": [
                                        {
                                          "id": 8101,
                                          "name": "v1",
                                          "files": [
                                            {
                                              "name": "exact_discovery_lora.safetensors",
                                              "primary": true,
                                              "downloadUrl": "$discoveryBaseUrl/api/download/models/8101"
                                            }
                                          ]
                                        }
                                      ]
                                    }
                                  ]
                                }
                                """.trimIndent(),
                            )
                            else -> MockResponse().setResponseCode(200).setBody("""{"items":[]}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }

            hubServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl?.encodedPath
                    val search = request.requestUrl?.queryParameter("search").orEmpty()
                    val expand = request.requestUrl?.queryParameter("expand[]")
                    if (path == "/api/models" && search == "custom_hub_controlnet" && expand == "siblings") {
                        return MockResponse().setResponseCode(200).setBody(
                            """
                            [
                              {
                                "id": "OpenOrg/Custom-ControlNets",
                                "siblings": [
                                  {"rfilename": "README.md"},
                                  {"rfilename": "weights/Custom_Hub_ControlNet.safetensors"}
                                ]
                              }
                            ]
                            """.trimIndent(),
                        )
                    }
                    return MockResponse().setResponseCode(200).setBody("[]")
                }
            }

            val settings = DependencySyncSettings(
                openWeightsHubBaseUrl = "https://mirror.weights.example.test",
                weightsIndexHubBaseUrl = hubBaseUrl,
                customCatalogOverrides = listOf(
                    OpenWeightCatalogEntry(
                        fileName = "ae.safetensors",
                        suggestedSubdir = "vae",
                        resourceType = "VAE",
                        directUrl = "https://custom.override.example.test/ae.safetensors",
                    ),
                ),
            )
            val resolver = buildResolver(settings = settings)

            val inputs = listOf(
                // Tier 1: embedded URL wins even though qwen_3_4b is in Tier 2 catalog and has versionId
                PromptResource(
                    name = "qwen_3_4b",
                    fileName = "qwen_3_4b.safetensors",
                    type = "TextEncoder",
                    modelVersionId = "7099",
                    downloadUrl = "https://embedded.example.test/qwen_3_4b.safetensors",
                    suggestedSubdir = "text_encoders",
                ),
                // Tier 2 (built-in catalog against custom mirror baseUrl)
                PromptResource(
                    name = "clip_l",
                    fileName = "flux/clip_l.safetensors",
                    type = "TextEncoder",
                    suggestedSubdir = "text_encoders",
                ),
                // Tier 2 (user custom catalog override takes precedence over built-in ae.safetensors)
                PromptResource(
                    name = "ae",
                    fileName = "ae.safetensors",
                    type = "VAE",
                    suggestedSubdir = "vae",
                ),
                // Tier 3 (discovery modelVersionId, preserving workflow DiffusionModel / diffusion_models)
                PromptResource(
                    name = "flux_turbo_unet",
                    fileName = "flux_turbo_unet.safetensors",
                    type = "DiffusionModel",
                    modelVersionId = "7001",
                    suggestedSubdir = "diffusion_models",
                ),
                // Tier 3 (discovery hash lookup)
                PromptResource(
                    name = "LORA #BBB4445556",
                    fileName = "",
                    type = "LORA",
                    hash = "BBB4445556",
                ),
                // Tier 4a (discovery site filename search matching exact basename)
                PromptResource(
                    name = "exact_discovery_lora",
                    fileName = "styles/exact_discovery_lora.safetensors",
                    type = "LORA",
                    suggestedSubdir = "loras",
                ),
                // Tier 4b (configurable Hub expand[]=siblings exact case-insensitive basename match)
                PromptResource(
                    name = "custom_hub_controlnet",
                    fileName = "custom_hub_controlnet.safetensors",
                    type = "ControlNet",
                    suggestedSubdir = "controlnet",
                ),
                // Unresolved (missing everywhere)
                PromptResource(
                    name = "private_secret_model",
                    fileName = "private_secret_model.safetensors",
                    type = "Checkpoint",
                    suggestedSubdir = "checkpoints",
                ),
            )

            val resolved = resolver.resolveAll(inputs, discoverySite = testDiscoverySite())
            assertEquals(8, resolved.size)

            // Tier 1
            val tier1 = resolved.first { it.fileName == "qwen_3_4b.safetensors" }
            assertEquals("https://embedded.example.test/qwen_3_4b.safetensors", tier1.downloadUrl)
            assertEquals(1, tier1.resolutionTier)

            // Tier 2 built-in with mirror base URL
            val tier2BuiltIn = resolved.first { it.fileName == "flux/clip_l.safetensors" }
            assertEquals(
                "https://mirror.weights.example.test/comfyanonymous/flux_text_encoders/resolve/main/clip_l.safetensors",
                tier2BuiltIn.downloadUrl,
            )
            assertEquals("text_encoders", tier2BuiltIn.suggestedSubdir)
            assertEquals(2, tier2BuiltIn.resolutionTier)

            // Tier 2 custom override
            val tier2Override = resolved.first { it.fileName == "ae.safetensors" }
            assertEquals("https://custom.override.example.test/ae.safetensors", tier2Override.downloadUrl)
            assertEquals(2, tier2Override.resolutionTier)

            // Tier 3 by modelVersionId (DiffusionModel preserved despite site saying Checkpoint)
            val tier3ById = resolved.first { it.modelVersionId == "7001" }
            assertEquals("$discoveryBaseUrl/api/download/models/7001?type=Model", tier3ById.downloadUrl)
            assertEquals("DiffusionModel", tier3ById.type)
            assertEquals("diffusion_models", tier3ById.suggestedSubdir)
            assertEquals("AAA1112223", tier3ById.hash)
            assertEquals(3, tier3ById.resolutionTier)

            // Tier 3 by hash
            val tier3ByHash = resolved.first { it.hash == "BBB4445556" }
            assertEquals("Studio Ink LoRA", tier3ByHash.name)
            assertEquals("studio_ink_v2.safetensors", tier3ByHash.fileName)
            assertEquals("$discoveryBaseUrl/api/download/models/7002?type=Model", tier3ByHash.downloadUrl)
            assertEquals("loras", tier3ByHash.suggestedSubdir)
            assertEquals(3, tier3ByHash.resolutionTier)

            // Tier 4a discovery exact filename match
            val tier4a = resolved.first { it.fileName.endsWith("exact_discovery_lora.safetensors") }
            assertEquals("$discoveryBaseUrl/api/download/models/8101", tier4a.downloadUrl)
            assertEquals(4, tier4a.resolutionTier)

            // Tier 4b Hub expand[]=siblings match
            val tier4b = resolved.first { it.fileName == "custom_hub_controlnet.safetensors" }
            assertEquals(
                "$hubBaseUrl/OpenOrg/Custom-ControlNets/resolve/main/weights/Custom_Hub_ControlNet.safetensors",
                tier4b.downloadUrl,
            )
            assertEquals(4, tier4b.resolutionTier)

            // Unresolved
            val unresolved = resolved.first { it.fileName == "private_secret_model.safetensors" }
            assertNull(unresolved.downloadUrl)
            assertNull(unresolved.resolutionTier)
        }

    @Test
    fun `per-item timeout and HTTP 500 error never block fast concurrent resolutions`() = runBlocking {
        discoveryServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/api/v1/model-versions/9001" -> MockResponse()
                    .setResponseCode(200)
                    .setHeadersDelay(2_500L, TimeUnit.MILLISECONDS)
                    .setBody("""{"id":9001,"downloadUrl":"$discoveryBaseUrl/slow"}""")
                "/api/v1/model-versions/9002" -> MockResponse()
                    .setResponseCode(500)
                    .setBody("Internal Server Error")
                "/api/v1/model-versions/9003" -> MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "id": 9003,
                          "name": "fast",
                          "downloadUrl": "$discoveryBaseUrl/api/download/models/9003",
                          "model": {"name": "Fast LoRA", "type": "LORA"},
                          "files": [
                            {
                              "name": "fast_lora.safetensors",
                              "primary": true,
                              "downloadUrl": "$discoveryBaseUrl/api/download/models/9003?type=Model"
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val resolver = buildResolver(
            settings = DependencySyncSettings(openWeightsHubBaseUrl = "https://mirror.example.test"),
            perItemTimeoutMs = 350L,
        )

        val startMs = System.currentTimeMillis()
        val resolved = resolver.resolveAll(
            resources = listOf(
                PromptResource(name = "slow_item", fileName = "slow_item.safetensors", type = "LORA", modelVersionId = "9001"),
                PromptResource(name = "broken_item", fileName = "broken_item.safetensors", type = "LORA", modelVersionId = "9002"),
                PromptResource(name = "fast_item", fileName = "fast_lora.safetensors", type = "LORA", modelVersionId = "9003"),
                PromptResource(name = "4x-UltraSharp", fileName = "4x-UltraSharp.pth", type = "Upscaler"),
            ),
            discoverySite = testDiscoverySite(),
        )
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals(4, resolved.size)
        // Timed-out item degrades gracefully without throwing or hanging until 2500ms
        assertTrue(elapsedMs < 2_000L, "Expected per-item timeout to cut off slow item quickly, took ${elapsedMs}ms")

        val slow = resolved.first { it.modelVersionId == "9001" }
        assertNull(slow.downloadUrl)

        val broken = resolved.first { it.modelVersionId == "9002" }
        assertNull(broken.downloadUrl)

        val fast = resolved.first { it.modelVersionId == "9003" }
        assertEquals("$discoveryBaseUrl/api/download/models/9003?type=Model", fast.downloadUrl)
        assertEquals(3, fast.resolutionTier)

        val upscaler = resolved.first { it.fileName == "4x-UltraSharp.pth" }
        assertEquals(
            "https://mirror.example.test/lokCX/4x-Ultrasharp/resolve/main/4x-UltraSharp.pth",
            upscaler.downloadUrl,
        )
        assertEquals(2, upscaler.resolutionTier)
    }

    @Test
    fun `tier 4b properly encodes special path characters in hub rfilename`() = runBlocking {
        hubServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody(
                    """
                    [
                      {
                        "id": "OpenOrg/Special-Weights",
                        "siblings": [
                          {"rfilename": "v1#beta/model #2?rev.safetensors"}
                        ]
                      }
                    ]
                    """.trimIndent(),
                )
        }

        val resolver = buildResolver(
            settings = DependencySyncSettings(weightsIndexHubBaseUrl = hubBaseUrl),
        )
        val resolved = resolver.resolveAll(
            resources = listOf(
                PromptResource(
                    name = "model #2?rev",
                    fileName = "model #2?rev.safetensors",
                    type = "LORA",
                    suggestedSubdir = "loras",
                ),
            ),
            discoverySite = null,
        )
        assertEquals(1, resolved.size)
        assertEquals(
            "$hubBaseUrl/OpenOrg/Special-Weights/resolve/main/v1%23beta/model%20%232%3Frev.safetensors",
            resolved.single().downloadUrl,
        )
        assertEquals(4, resolved.single().resolutionTier)
    }
}
