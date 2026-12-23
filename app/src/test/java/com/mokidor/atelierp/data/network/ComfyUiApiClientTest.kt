package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.data.worker.GenerationWorker
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyOutputImageRef
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ComfyWsEvent
import com.mokidor.atelierp.domain.model.ServerSecret
import kotlinx.coroutines.test.runTest
import okhttp3.Credentials
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets

class ComfyUiApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: ComfyUiApiClient
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        val okHttp = AtelierHttpClientFactory.createBaseClient()
        client = ComfyUiApiClient(baseClient = okHttp)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testServer(
        authType: AuthType = AuthType.NONE,
        customHeaderName: String = "",
    ): ComfyServerConfig = ComfyServerConfig(
        id = "srv-1",
        alias = "Local Test Server",
        baseUrl = baseUrl,
        authType = authType,
        customHeaderName = customHeaderName,
        secretKeyId = "sec-1",
    )

    @Test
    fun sendsBrowserUserAgentAndAllFiveAuthTypes() = runTest {
        val sampleStats = """{"system":{"os":"posix"},"devices":[]}"""

        // 1. NONE
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleStats))
        assertTrue(client.fetchSystemStats(testServer(AuthType.NONE), null).isSuccess)
        val reqNone = server.takeRequest()
        assertEquals(AtelierHttpClientFactory.BROWSER_USER_AGENT, reqNone.getHeader("User-Agent"))
        assertTrue(reqNone.getHeader("Accept")?.contains("application/json") == true)
        assertNull(reqNone.getHeader("Authorization"))
        assertNull(reqNone.getHeader("X-API-Key"))

        // 2. BEARER
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleStats))
        assertTrue(
            client.fetchSystemStats(
                testServer(AuthType.BEARER),
                ServerSecret(token = "tok-bearer-123"),
            ).isSuccess,
        )
        val reqBearer = server.takeRequest()
        assertEquals("Bearer tok-bearer-123", reqBearer.getHeader("Authorization"))

        // 3. X_API_KEY
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleStats))
        assertTrue(
            client.fetchSystemStats(
                testServer(AuthType.X_API_KEY),
                ServerSecret(token = "api-key-456"),
            ).isSuccess,
        )
        val reqApiKey = server.takeRequest()
        assertEquals("api-key-456", reqApiKey.getHeader("X-API-Key"))
        assertNull(reqApiKey.getHeader("Authorization"))

        // 4. BASIC
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleStats))
        assertTrue(
            client.fetchSystemStats(
                testServer(AuthType.BASIC),
                ServerSecret(username = "atelier", password = "secret-pass"),
            ).isSuccess,
        )
        val reqBasic = server.takeRequest()
        assertEquals(
            Credentials.basic("atelier", "secret-pass", StandardCharsets.UTF_8),
            reqBasic.getHeader("Authorization"),
        )

        // 5. CUSTOM_HEADER
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleStats))
        assertTrue(
            client.fetchSystemStats(
                testServer(AuthType.CUSTOM_HEADER, customHeaderName = "X-Proxy-Token"),
                ServerSecret(headerValue = "custom-val-789"),
            ).isSuccess,
        )
        val reqCustom = server.takeRequest()
        assertEquals("custom-val-789", reqCustom.getHeader("X-Proxy-Token"))
    }

    @Test
    fun parsesSystemStatsAndDevices() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "system": {
                    "os": "posix",
                    "comfyui_version": "0.3.26",
                    "python_version": "3.11.9"
                  },
                  "devices": [
                    {
                      "name": "cuda:0 RTX 4090",
                      "type": "cuda",
                      "vram_total": 25769803776,
                      "vram_free": 20000000000,
                      "torch_vram_total": 4000000000,
                      "torch_vram_free": 1500000000
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val result = client.fetchSystemStats(testServer(), null)
        assertTrue(result.isSuccess)
        val stats = result.getOrThrow()
        assertEquals("posix", stats.os)
        assertEquals("0.3.26", stats.comfyuiVersion)
        assertEquals("3.11.9", stats.pythonVersion)
        assertEquals(1, stats.devices.size)
        assertEquals("cuda:0 RTX 4090", stats.devices[0].name)
        assertEquals("cuda", stats.devices[0].type)
        assertEquals(25769803776L, stats.devices[0].vramTotal)
        assertEquals(20000000000L, stats.devices[0].vramFree)
        assertEquals(4000000000L, stats.devices[0].torchVramTotal)
        assertEquals(1500000000L, stats.devices[0].torchVramFree)
    }

    @Test
    fun testConnectionAndProbeDetectsColabDownloaderWhenSupported() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/system_stats" -> MockResponse().setResponseCode(200).setBody(
                    """{"system":{"os":"posix","comfyui_version":"0.3.20"},"devices":[]}""",
                )
                "/api/models/checkpoints" -> MockResponse().setResponseCode(200).setBody("""["sdxl.safetensors"]""")
                "/api/object_info/KSampler" -> MockResponse().setResponseCode(200).setBody("""{"KSampler":{}}""")
                "/api/userdata?dir=workflows" -> MockResponse().setResponseCode(200).setBody("""["wf.json"]""")
                "/colab_downloader/dirs" -> MockResponse().setResponseCode(200).setBody(
                    """{"dirs":["checkpoints","loras","diffusion_models","vae"]}""",
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val probe = client.testConnectionAndProbe(testServer(), null).getOrThrow()
        assertEquals("0.3.20", probe.systemStats.comfyuiVersion)
        assertTrue(probe.capabilities.supportsModelsEndpoint)
        assertTrue(probe.capabilities.supportsObjectInfo)
        assertTrue(probe.capabilities.supportsUserdata)
        assertTrue(probe.capabilities.supportsColabDownloader)
        assertEquals(
            listOf("checkpoints", "loras", "diffusion_models", "vae"),
            probe.capabilities.colabDownloadDirs,
        )
    }

    @Test
    fun testConnectionAndProbeGracefullyHandlesMissingColabDownloader() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/system_stats" -> MockResponse().setResponseCode(200).setBody(
                    """{"system":{"os":"nt","comfyui_version":"0.3.18"},"devices":[]}""",
                )
                "/api/models/checkpoints" -> MockResponse().setResponseCode(404)
                "/api/models" -> MockResponse().setResponseCode(200).setBody("""["checkpoints","loras"]""")
                "/api/object_info/KSampler" -> MockResponse().setResponseCode(200).setBody("""{"KSampler":{}}""")
                "/api/userdata?dir=workflows" -> MockResponse().setResponseCode(404)
                "/colab_downloader/dirs" -> MockResponse().setResponseCode(404)
                else -> MockResponse().setResponseCode(404)
            }
        }

        val probe = client.testConnectionAndProbe(testServer(), null).getOrThrow()
        assertTrue(probe.capabilities.supportsModelsEndpoint)
        assertTrue(probe.capabilities.supportsObjectInfo)
        assertFalse(probe.capabilities.supportsUserdata)
        assertFalse(probe.capabilities.supportsColabDownloader)
        assertTrue(probe.capabilities.colabDownloadDirs.isEmpty())
    }

    @Test
    fun fetchResourcesFallsBackToObjectInfoAndReadsLiveClipTypes() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/models/diffusion_models" -> MockResponse().setResponseCode(404)
                "/api/object_info/UNETLoader" -> MockResponse().setResponseCode(200).setBody(
                    """{"UNETLoader":{"input":{"required":{"unet_name":[["z_image_turbo.safetensors","flux_krea.safetensors"]]}}}}""",
                )
                "/api/models/checkpoints" -> MockResponse().setResponseCode(200).setBody(
                    """["anime_sdxl.safetensors"]""",
                )
                "/api/models/text_encoders" -> MockResponse().setResponseCode(404)
                "/api/models/clip" -> MockResponse().setResponseCode(404)
                "/api/models/vae" -> MockResponse().setResponseCode(200).setBody("""["ae.safetensors"]""")
                "/api/models/loras" -> MockResponse().setResponseCode(200).setBody("""["style_v1.safetensors"]""")
                "/api/object_info/KSampler" -> MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "KSampler": {
                        "input": {
                          "required": {
                            "sampler_name": [["euler", "res_multistep", "dpmpp_2m"]],
                            "scheduler": [["normal", "simple", "karras"]]
                          }
                        }
                      }
                    }
                    """.trimIndent(),
                )
                "/api/object_info/CLIPLoader" -> MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "CLIPLoader": {
                        "input": {
                          "required": {
                            "clip_name": [["qwen_3_4b.safetensors", "t5xxl.safetensors"]],
                            "type": [["stable_diffusion", "sd3", "flux", "lumina2"]]
                          }
                        }
                      }
                    }
                    """.trimIndent(),
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val resources = client.fetchResources(testServer(), null).getOrThrow()
        assertEquals(listOf("z_image_turbo.safetensors", "flux_krea.safetensors"), resources.diffusionModels)
        assertEquals(listOf("anime_sdxl.safetensors"), resources.checkpoints)
        assertEquals(listOf("qwen_3_4b.safetensors", "t5xxl.safetensors"), resources.textEncoders)
        assertEquals(listOf("qwen_3_4b.safetensors", "t5xxl.safetensors"), resources.clips)
        assertEquals(listOf("ae.safetensors"), resources.vaes)
        assertEquals(listOf("style_v1.safetensors"), resources.loras)
        assertEquals(listOf("euler", "res_multistep", "dpmpp_2m"), resources.samplers)
        assertEquals(listOf("normal", "simple", "karras"), resources.schedulers)
        assertEquals(listOf("stable_diffusion", "sd3", "flux", "lumina2"), resources.clipTypes)
    }

    @Test
    fun submitPromptMapsHttp400NodeErrorsToChineseAppError() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400).setBody(
                """
                {
                  "error": {
                    "type": "prompt_outputs_failed_validation",
                    "message": "Prompt outputs failed validation"
                  },
                  "node_errors": {
                    "1": {
                      "class_type": "UNETLoader",
                      "errors": [
                        {
                          "message": "Value not in list",
                          "details": "unet_name: 'missing.safetensors' not in []",
                          "extra_info": {"input_name": "unet_name"}
                        }
                      ]
                    }
                  }
                }
                """.trimIndent(),
            ),
        )

        val result = client.submitPrompt(
            server = testServer(),
            secret = null,
            promptJson = """{"1":{"class_type":"UNETLoader","inputs":{"unet_name":"missing.safetensors"}}}""",
            clientId = "client-abc",
        )
        assertTrue(result.isFailure)
        val err = result.exceptionOrNull()
        assertTrue("Expected ComfyNodeErrors400, got $err", err is AppError.ComfyNodeErrors400)
        val nodeErr = err as AppError.ComfyNodeErrors400
        assertTrue(nodeErr.userMessage.contains("工作流校验失败"))
        assertTrue(nodeErr.userMessage.contains("UNETLoader"))
        assertTrue(nodeErr.userMessage.contains("missing.safetensors"))
        assertEquals(1, nodeErr.nodeErrors.size)
    }

    @Test
    fun mapsHttp401403And502ToFriendlyChineseAppErrors() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"detail":"Invalid token"}"""))
        val err401 = client.fetchSystemStats(testServer(), null).exceptionOrNull()
        assertTrue(err401 is AppError.Unauthorized401)
        assertTrue((err401 as AppError).userMessage.contains("401"))

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"Access denied"}"""))
        val err403 = client.fetchSystemStats(testServer(), null).exceptionOrNull()
        assertTrue(err403 is AppError.Forbidden403)
        assertTrue((err403 as AppError).userMessage.contains("403"))

        server.enqueue(MockResponse().setResponseCode(502).setBody("<html><body>502 Bad Gateway</body></html>"))
        val err502 = client.fetchSystemStats(testServer(), null).exceptionOrNull()
        assertTrue(err502 is AppError.BadGateway502)
        assertTrue((err502 as AppError).userMessage.contains("502"))
    }

    @Test
    fun fetchHistoryExtractsOutputImagesAndViewDownloadsBytes() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "pid-999": {
                    "outputs": {
                      "9": {
                        "images": [
                          {"filename": "AtelierP_00001_.png", "subfolder": "daily", "type": "output"},
                          {"filename": "AtelierP_00002_.png", "subfolder": "", "type": "output"}
                        ]
                      }
                    },
                    "status": {"status_str": "success", "completed": true}
                  }
                }
                """.trimIndent(),
            ),
        )

        val images = client.fetchHistoryImages(testServer(), null, "pid-999").getOrThrow()
        assertEquals(2, images.size)
        assertEquals(ComfyOutputImageRef("AtelierP_00001_.png", "daily", "output"), images[0])
        assertEquals(ComfyOutputImageRef("AtelierP_00002_.png", "", "output"), images[1])

        // Check idempotent sourceRef formatting
        assertEquals(
            "comfyui://pid-999/daily/AtelierP_00001_.png",
            GenerationWorker.buildComfySourceRef("pid-999", images[0]),
        )
        assertEquals(
            "comfyui://pid-999/AtelierP_00002_.png",
            GenerationWorker.buildComfySourceRef("pid-999", images[1]),
        )

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "image/png")
                .setBody(okio.Buffer().write(pngBytes)),
        )
        val downloaded = client.downloadImageBytes(testServer(), null, images[0]).getOrThrow()
        assertArrayEquals(pngBytes, downloaded)
        server.takeRequest() // consume history request
        val viewReq = server.takeRequest()
        assertEquals("/api/view", viewReq.requestUrl?.encodedPath)
        assertEquals("AtelierP_00001_.png", viewReq.requestUrl?.queryParameter("filename"))
        assertEquals("daily", viewReq.requestUrl?.queryParameter("subfolder"))
        assertEquals("output", viewReq.requestUrl?.queryParameter("type"))
    }

    @Test
    fun uploadWorkflowToUserdataEncodesWorkflowsPathAndOverwriteQuery() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val workflowJson = """{"1":{"class_type":"SaveImage","inputs":{}}}"""
        val res = client.uploadWorkflowToUserdata(
            server = testServer(),
            secret = null,
            filename = "My Flux Workflow",
            contentJson = workflowJson,
        )
        assertTrue(res.isSuccess)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals(
            "/api/userdata/workflows%2FMy%20Flux%20Workflow.json?overwrite=true",
            req.path,
        )
        assertTrue(req.getHeader("Content-Type")?.startsWith("application/json") == true)
        assertEquals(workflowJson, req.body.readUtf8())
    }

    @Test
    fun colabDownloaderSubmitAndListTasksParseGracefully() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"task_id":"dl-42","status":"downloading","progress":50,"dir":"loras","filename":"style.safetensors"}""",
            ),
        )
        val submitted = client.submitRemoteDownload(
            server = testServer(),
            secret = null,
            url = "$baseUrl/files/style.safetensors",
            targetDir = "loras",
            filename = "style.safetensors",
        ).getOrThrow()
        assertEquals("dl-42", submitted.id)
        assertEquals("loras", submitted.targetDir)
        assertEquals(0.5f, submitted.progress, 0.001f)

        val submitReq = server.takeRequest()
        assertEquals("POST", submitReq.method)
        assertEquals("/colab_downloader/download", submitReq.path)
        val submitBody = submitReq.body.readUtf8()
        assertTrue("Expected subdir field in payload: $submitBody", submitBody.contains("\"subdir\":\"loras\""))
        assertTrue("Expected dir field in payload: $submitBody", submitBody.contains("\"dir\":\"loras\""))
        assertTrue("Expected target_dir field in payload: $submitBody", submitBody.contains("\"target_dir\":\"loras\""))
        assertTrue("Expected url field in payload: $submitBody", submitBody.contains("\"url\":\"$baseUrl/files/style.safetensors\""))

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tasks":[{"id":"dl-42","url":"$baseUrl/files/style.safetensors","target_dir":"loras","filename":"style.safetensors","status":"completed","progress":100}]}""",
            ),
        )
        val tasks = client.listRemoteDownloadTasks(testServer(), null).getOrThrow()
        assertEquals(1, tasks.size)
        assertEquals("completed", tasks[0].status)
        assertEquals(1.0f, tasks[0].progress, 0.001f)
        server.takeRequest()
    }

    @Test
    fun colabDownloaderRealPayloadAndChineseStatusProgressParsing() = runTest {
        // Real colab_model_downloader POST returns {"ok": true}
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok": true}"""))
        val postResult = client.submitRemoteDownload(
            server = testServer(),
            secret = null,
            url = "https://weights.example/qwen_3_4b.safetensors",
            targetDir = "text_encoders",
            filename = "qwen_3_4b.safetensors",
        ).getOrThrow()
        assertEquals("text_encoders", postResult.targetDir)
        assertEquals("qwen_3_4b.safetensors", postResult.filename)
        assertEquals("https://weights.example/qwen_3_4b.safetensors", postResult.url)
        val postReq = server.takeRequest()
        assertEquals("/colab_downloader/download", postReq.path)
        val postBody = postReq.body.readUtf8()
        assertTrue(postBody.contains("\"subdir\":\"text_encoders\""))
        assertTrue(postBody.contains("\"dir\":\"text_encoders\""))
        assertTrue(postBody.contains("\"target_dir\":\"text_encoders\""))
        assertTrue(postBody.contains("\"url\":\"https://weights.example/qwen_3_4b.safetensors\""))

        // Real colab_model_downloader GET /colab_downloader/tasks returns subdir + Chinese status text without numeric progress
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tasks": [
                    {
                      "subdir": "text_encoders",
                      "url": "https://weights.example/qwen_3_4b.safetensors",
                      "filename": "qwen_3_4b.safetensors",
                      "status": "正在下载: 45% (120MiB/s, 剩余 10s)"
                    },
                    {
                      "subdir": "vae",
                      "url": "https://weights.example/ae.safetensors",
                      "filename": "ae.safetensors",
                      "status": "下载完成: ae.safetensors (320.0 MB)"
                    },
                    {
                      "subdir": "loras",
                      "url": "https://weights.example/style.safetensors",
                      "filename": "style.safetensors",
                      "status": "已存在，跳过 (style.safetensors)"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        val tasks = client.listRemoteDownloadTasks(testServer(), null).getOrThrow()
        assertEquals(3, tasks.size)

        assertEquals("text_encoders", tasks[0].targetDir)
        assertEquals("qwen_3_4b.safetensors", tasks[0].filename)
        assertEquals(0.45f, tasks[0].progress, 0.001f)

        assertEquals("vae", tasks[1].targetDir)
        assertEquals(1.0f, tasks[1].progress, 0.001f)

        assertEquals("loras", tasks[2].targetDir)
        assertEquals(1.0f, tasks[2].progress, 0.001f)
    }

    @Test
    fun webSocketUrlConversionAndEventParsingWorkCorrectly() {
        assertEquals(
            "ws://127.0.0.1:8188/ws?clientId=cid-1",
            AtelierHttpClientFactory.buildWebSocketUrl("http://127.0.0.1:8188/", "cid-1"),
        )
        assertEquals(
            "wss://127.0.0.1:8443/sub/ws?clientId=cid%202",
            AtelierHttpClientFactory.buildWebSocketUrl("https://127.0.0.1:8443/sub/", "cid 2"),
        )

        val wsClient = ComfyWebSocketClient(AtelierHttpClientFactory.createBaseClient())
        val progress = wsClient.parseWsMessage(
            """{"type":"progress","data":{"prompt_id":"p1","node":"5","value":7,"max":20}}""",
        ) as ComfyWsEvent.Progress
        assertEquals("p1", progress.promptId)
        assertEquals("5", progress.nodeId)
        assertEquals(7, progress.value)
        assertEquals(20, progress.max)

        val execEnd = wsClient.parseWsMessage(
            """{"type":"executing","data":{"prompt_id":"p1","node":null}}""",
        ) as ComfyWsEvent.Executing
        assertEquals("p1", execEnd.promptId)
        assertNull(execEnd.nodeId)

        val execErr = wsClient.parseWsMessage(
            """{"type":"execution_error","data":{"prompt_id":"p1","node_id":"5","node_type":"KSampler","exception_message":"OOM"}}""",
        ) as ComfyWsEvent.ExecutionError
        assertEquals("KSampler", execErr.nodeType)
        assertEquals("OOM", execErr.exceptionMessage)
    }

    @Test
    fun uploadImageQueuePromptSuccessInterruptAndFreeVramWork() = runTest {
        // 1. POST /api/upload/image (multipart)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"name":"ref_01.png","subfolder":"inputs","type":"input"}""",
            ),
        )
        val uploadRes = client.uploadImage(
            server = testServer(),
            secret = null,
            imageBytes = byteArrayOf(1, 2, 3, 4),
            filename = "ref_01.png",
            overwrite = true,
        ).getOrThrow()
        assertEquals("ref_01.png", uploadRes.name)
        assertEquals("inputs", uploadRes.subfolder)
        val uploadReq = server.takeRequest()
        assertEquals("/api/upload/image", uploadReq.path)
        assertTrue(uploadReq.getHeader("Content-Type")?.startsWith("multipart/form-data") == true)
        val uploadBody = uploadReq.body.readUtf8()
        assertTrue(uploadBody.contains("name=\"image\"; filename=\"ref_01.png\""))
        assertTrue(uploadBody.contains("name=\"type\""))
        assertTrue(uploadBody.contains("input"))
        assertTrue(uploadBody.contains("name=\"overwrite\""))
        assertTrue(uploadBody.contains("true"))

        // 2. GET /api/queue
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"queue_running":[[0,"run-1",{},{}]],"queue_pending":[[1,"pend-1",{},{}],[2,"pend-2",{},{}]]}""",
            ),
        )
        val queue = client.fetchQueueStatus(testServer(), null).getOrThrow()
        assertEquals(1, queue.runningCount)
        assertEquals(2, queue.pendingCount)
        assertEquals(listOf("run-1"), queue.runningPromptIds)
        assertEquals(listOf("pend-1", "pend-2"), queue.pendingPromptIds)
        server.takeRequest()

        // 3. POST /api/prompt success
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"prompt_id":"job-77","number":3}"""),
        )
        val submitted = client.submitPrompt(
            server = testServer(),
            secret = null,
            promptJson = """{"1":{"class_type":"SaveImage","inputs":{}}}""",
            clientId = "cid-77",
        ).getOrThrow()
        assertEquals("job-77", submitted.promptId)
        assertEquals(3, submitted.number)
        val submitReq = server.takeRequest()
        val submitBody = submitReq.body.readUtf8()
        assertTrue(submitBody.contains("\"client_id\":\"cid-77\""))
        assertTrue(submitBody.contains("\"prompt\":"))

        // 4. POST /api/interrupt & POST /api/free
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertTrue(client.interrupt(testServer(), null).isSuccess)
        assertEquals("/api/interrupt", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertTrue(client.freeVram(testServer(), null, unloadModels = true, freeMemory = true).isSuccess)
        val freeReq = server.takeRequest()
        assertEquals("/api/free", freeReq.path)
        val freeBody = freeReq.body.readUtf8()
        assertTrue(freeBody.contains("\"unload_models\":true"))
        assertTrue(freeBody.contains("\"free_memory\":true"))
    }

    @Test
    fun fetchResourcesInspectsExtendedDirectoriesWithObjectInfoAndSilent404Fallbacks() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/models/diffusion_models" -> MockResponse().setResponseCode(200).setBody("""["flux_dev.safetensors"]""")
                "/api/models/checkpoints" -> MockResponse().setResponseCode(200).setBody("""["sdxl.safetensors"]""")
                "/api/models/text_encoders" -> MockResponse().setResponseCode(200).setBody("""["qwen_3_4b.safetensors"]""")
                "/api/models/clip" -> MockResponse().setResponseCode(200).setBody("""["clip_l.safetensors"]""")
                "/api/models/vae" -> MockResponse().setResponseCode(200).setBody("""["ae.safetensors"]""")
                "/api/models/loras" -> MockResponse().setResponseCode(200).setBody("""["ink.safetensors"]""")
                "/api/models/controlnet" -> MockResponse().setResponseCode(200).setBody("""["union_pro.safetensors"]""")
                // Empty /api/models/upscale_models triggers fallback to /api/object_info/UpscaleModelLoader
                "/api/models/upscale_models" -> MockResponse().setResponseCode(200).setBody("""[]""")
                "/api/object_info/UpscaleModelLoader" -> MockResponse().setResponseCode(200).setBody(
                    """{"UpscaleModelLoader":{"input":{"required":{"model_name":[["4x-UltraSharp.pth","RealESRGAN_x4plus.pth"]]}}}}""",
                )
                // 404 on /api/models/clip_vision triggers fallback to /api/object_info/CLIPVisionLoader
                "/api/models/clip_vision" -> MockResponse().setResponseCode(404)
                "/api/object_info/CLIPVisionLoader" -> MockResponse().setResponseCode(200).setBody(
                    """{"CLIPVisionLoader":{"input":{"required":{"clip_name":["COMBO",{"options":["clip_vision_h.safetensors"]}]}}}}""",
                )
                "/api/models/embeddings" -> MockResponse().setResponseCode(200).setBody("""["EasyNegative.pt"]""")
                "/api/object_info/KSampler" -> MockResponse().setResponseCode(200).setBody("""{"KSampler":{"input":{"required":{}}}}""")
                "/api/object_info/CLIPLoader" -> MockResponse().setResponseCode(200).setBody("""{"CLIPLoader":{"input":{"required":{}}}}""")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val full = client.fetchResources(testServer(), null).getOrThrow()
        assertEquals(listOf("union_pro.safetensors"), full.controlnets)
        assertEquals(listOf("4x-UltraSharp.pth", "RealESRGAN_x4plus.pth"), full.upscaleModels)
        assertEquals(listOf("clip_vision_h.safetensors"), full.clipVisions)
        assertEquals(listOf("EasyNegative.pt"), full.embeddings)

        // When all 4 extended dirs (and their object_info fallbacks) return 404/500, silently fall back to emptyList()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/models/checkpoints" -> MockResponse().setResponseCode(200).setBody("""["sdxl.safetensors"]""")
                "/api/models/controlnet" -> MockResponse().setResponseCode(404)
                "/api/models/upscale_models" -> MockResponse().setResponseCode(500).setBody("dir missing")
                "/api/models/clip_vision" -> MockResponse().setResponseCode(404)
                "/api/models/embeddings" -> MockResponse().setResponseCode(404)
                else -> MockResponse().setResponseCode(404)
            }
        }

        val degraded = client.fetchResources(testServer(), null).getOrThrow()
        assertEquals(listOf("sdxl.safetensors"), degraded.checkpoints)
        assertTrue(degraded.controlnets.isEmpty())
        assertTrue(degraded.upscaleModels.isEmpty())
        assertTrue(degraded.clipVisions.isEmpty())
        assertTrue(degraded.embeddings.isEmpty())
    }

    @Test
    fun remoteWorkflowListGuardedUploadAndDeleteWorkCorrectly() = runTest {
        // 1. Modern full_info=true JSON array of objects (filters out non-.json files)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"path": "workflows/source_101_neon.json", "size": 2048, "modified": 1735000000.5},
                  {"path": "sub/portrait_v2.json", "size": 512, "modified": 1735000100.0},
                  {"path": "notes.txt", "size": 32, "modified": 1735000001.0},
                  {"path": "sub", "type": "directory", "size": 0}
                ]
                """.trimIndent(),
            ),
        )
        val fullInfoList = client.listRemoteWorkflows(testServer(), null).getOrThrow()
        val listReq1 = server.takeRequest()
        assertEquals("GET", listReq1.method)
        assertEquals("/api/userdata?dir=workflows&full_info=true", listReq1.path)
        assertEquals(2, fullInfoList.size)
        assertEquals("source_101_neon.json", fullInfoList[0].name)
        assertEquals("source_101_neon.json", fullInfoList[0].path)
        assertEquals(2048L, fullInfoList[0].sizeBytes)
        assertEquals(1735000000.5, fullInfoList[0].modifiedAtEpochSec ?: 0.0, 0.001)
        assertEquals("portrait_v2.json", fullInfoList[1].name)
        assertEquals("sub/portrait_v2.json", fullInfoList[1].path)

        // 2. Legacy string array format
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""["legacy_one.json", "nested/legacy_two.json", "thumb.png"]"""),
        )
        val legacyList = client.listRemoteWorkflows(testServer(), null).getOrThrow()
        server.takeRequest()
        assertEquals(2, legacyList.size)
        assertEquals("legacy_one.json", legacyList[0].name)
        assertEquals("legacy_one.json", legacyList[0].path)
        assertEquals(0L, legacyList[0].sizeBytes)
        assertNull(legacyList[0].modifiedAtEpochSec)
        assertEquals("legacy_two.json", legacyList[1].name)
        assertEquals("nested/legacy_two.json", legacyList[1].path)

        // 3. Guarded upload with overwrite=false receiving HTTP 409 Conflict
        val wfJson = """{"1":{"class_type":"SaveImage","inputs":{}}}"""
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"File already exists"}"""))
        val conflictRes = client.uploadWorkflowToUserdataWithOverwrite(
            server = testServer(),
            secret = null,
            fileName = "source_101_neon.json",
            workflowJson = wfJson,
            overwrite = false,
        )
        assertTrue(conflictRes.isFailure)
        val err409 = conflictRes.exceptionOrNull() as? AppError.HttpError
        assertTrue("Expected AppError.HttpError(409), got ${conflictRes.exceptionOrNull()}", err409?.statusCode == 409)
        assertTrue(err409!!.userMessage.contains("409"))
        val reqConflict = server.takeRequest()
        assertEquals("POST", reqConflict.method)
        assertEquals("/api/userdata/workflows%2Fsource_101_neon.json?overwrite=false", reqConflict.path)

        // 4. Explicit upload with overwrite=true succeeds and returns normalized filename
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val overwriteRes = client.uploadWorkflowToUserdataWithOverwrite(
            server = testServer(),
            secret = null,
            fileName = "source_101_neon",
            workflowJson = wfJson,
            overwrite = true,
        )
        assertTrue(overwriteRes.isSuccess)
        assertEquals("source_101_neon.json", overwriteRes.getOrThrow())
        val reqOverwrite = server.takeRequest()
        assertEquals("POST", reqOverwrite.method)
        assertEquals("/api/userdata/workflows%2Fsource_101_neon.json?overwrite=true", reqOverwrite.path)

        // 5. Delete remote workflow
        server.enqueue(MockResponse().setResponseCode(204))
        val deleteRes = client.deleteRemoteWorkflow(
            server = testServer(),
            secret = null,
            fileName = "workflows/source_101_neon.json",
        )
        assertTrue(deleteRes.isSuccess)
        val reqDelete = server.takeRequest()
        assertEquals("DELETE", reqDelete.method)
        assertEquals("/api/userdata/workflows%2Fsource_101_neon.json", reqDelete.path)
    }

    @Test
    fun invalidHeaderCharsThrowRedactedErrorWithoutLeakingSecretValue() = runTest {
        val secretWithZeroWidthSpace = "super_secret_token_\u200B_xyz123"
        val resApiKey = client.fetchSystemStats(
            testServer(AuthType.X_API_KEY),
            ServerSecret(token = secretWithZeroWidthSpace),
        )
        assertTrue(resApiKey.isFailure)
        val errApiKey = resApiKey.exceptionOrNull() as? AppError.Unknown
        assertTrue("Expected AppError.Unknown, got ${resApiKey.exceptionOrNull()}", errApiKey != null)
        assertFalse(
            "Error message MUST NOT leak secret token: ${errApiKey?.userMessage}",
            errApiKey!!.userMessage.contains("super_secret_token") || errApiKey.userMessage.contains("xyz123"),
        )
        assertTrue(errApiKey.userMessage.contains("X-API-Key"))

        val customSecret = "private_custom_key_全角_999"
        val resCustom = client.fetchSystemStats(
            testServer(AuthType.CUSTOM_HEADER, customHeaderName = "X-Proxy-Auth"),
            ServerSecret(headerValue = customSecret),
        )
        assertTrue(resCustom.isFailure)
        val errCustom = resCustom.exceptionOrNull() as? AppError.Unknown
        assertTrue(errCustom != null)
        assertFalse(errCustom!!.userMessage.contains("private_custom_key"))
        assertFalse(errCustom.userMessage.contains("999"))
    }

    @Test
    fun targetedCancelQueueDeleteInterruptGifsHistoryPercentScaleAndLate401Work() = runTest {
        // 1. POST /api/queue {"delete":["pid-pend-1"]}
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertTrue(client.deleteQueuedPrompt(testServer(), null, "pid-pend-1").isSuccess)
        val delReq = server.takeRequest()
        assertEquals("POST", delReq.method)
        assertEquals("/api/queue", delReq.path)
        assertEquals("""{"delete":["pid-pend-1"]}""", delReq.body.readUtf8())

        // 2. POST /api/interrupt {"prompt_id":"pid-run-1"}
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        assertTrue(client.interrupt(testServer(), null, promptId = "pid-run-1").isSuccess)
        val intReq = server.takeRequest()
        assertEquals("POST", intReq.method)
        assertEquals("/api/interrupt", intReq.path)
        assertEquals("""{"prompt_id":"pid-run-1"}""", intReq.body.readUtf8())

        // 3. History parses outputs[*].gifs[*] alongside images[*]
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "pid-vhs": {
                    "outputs": {
                      "12": {
                        "gifs": [
                          {"filename": "AnimateDiff_00001.webp", "subfolder": "video", "type": "output"}
                        ]
                      }
                    },
                    "status": {"status_str": "success", "completed": true}
                  }
                }
                """.trimIndent(),
            ),
        )
        val gifs = client.fetchHistoryImages(testServer(), null, "pid-vhs").getOrThrow()
        assertEquals(1, gifs.size)
        assertEquals(ComfyOutputImageRef("AnimateDiff_00001.webp", "video", "output"), gifs[0])
        server.takeRequest()

        // 4. Non-image workflow with status_str == "success" is detected as completed successfully
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"pid-audio":{"outputs":{},"status":{"status_str":"success","completed":true}}}""",
            ),
        )
        assertTrue(client.isHistoryCompletedSuccessfully(testServer(), null, "pid-audio").getOrThrow())
        server.takeRequest()

        // 5. Explicit percent: 1 parses as 0.01f (1%), NOT 1.0f (100%)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tasks":[{"id":"p1","subdir":"loras","url":"https://weights.example/a.safetensors","filename":"a.safetensors","status":"downloading","percent":1}]}""",
            ),
        )
        val pctTasks = client.listRemoteDownloadTasks(testServer(), null).getOrThrow()
        assertEquals(1, pctTasks.size)
        assertEquals(0.01f, pctTasks[0].progress, 0.0001f)
        server.takeRequest()

        // 6. fetchResources surfaces 401 even when earlier endpoints return 404
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/models/embeddings" -> MockResponse().setResponseCode(401).setBody("""{"detail":"Token expired"}""")
                "/api/models/checkpoints" -> MockResponse().setResponseCode(200).setBody("""["sdxl.safetensors"]""")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val authRes = client.fetchResources(testServer(), null)
        assertTrue(authRes.isFailure)
        assertTrue("Expected Unauthorized401, got ${authRes.exceptionOrNull()}", authRes.exceptionOrNull() is AppError.Unauthorized401)
    }
}
