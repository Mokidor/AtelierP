package com.mokidor.atelierp.data.update

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.mokidor.atelierp.domain.model.AppReleaseManifest
import com.mokidor.atelierp.domain.model.AppUpdateAsset
import com.mokidor.atelierp.domain.model.AppUpdateDownloadState
import com.mokidor.atelierp.domain.model.AppUpdateSettings
import com.mokidor.atelierp.domain.model.ProxyDetectionResult
import com.mokidor.atelierp.domain.model.ResolvedUpdateRoute
import com.mokidor.atelierp.domain.model.UpdateNetworkMode
import com.mokidor.atelierp.domain.update.UpdateUrlRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.MessageDigest

class AppUpdateRepositoryImplTest {

    @TempDir
    lateinit var tempDir: File

    private lateinit var server: MockWebServer
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var prefsStore: AppUpdatePreferencesStore

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dsFile = File(tempDir, "atelierp_app_update_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { dsFile },
        )
        prefsStore = AppUpdatePreferencesStore(dataStore)
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
        dataStoreScope.cancel()
    }

    @Test
    fun `checkForUpdate fails over from 502 mirror to healthy domestic CDN mirror`() = runTest {
        val mirror1Prefix = server.url("/mirror1/").toString()
        val mirror2Prefix = server.url("/mirror2/").toString()
        val manifestPath = "https://github.com/Mokidor/AtelierP/releases/latest/download/release-manifest.json"
        val expectedSha = sha256Hex("sample-apk-bytes".toByteArray())

        val manifestJson = """
            {
              "tagName": "v1.1.0",
              "versionName": "1.1.0",
              "publishedAt": "2026-12-23T08:00:00Z",
              "releaseNotes": "Auto-update engine release",
              "assets": [
                {
                  "name": "app-arm64-v8a-release.apk",
                  "size": 12345678,
                  "sha256": "$expectedSha",
                  "downloadUrl": "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-arm64-v8a-release.apk"
                },
                {
                  "name": "app-universal-release.apk",
                  "size": 18000000,
                  "downloadUrl": "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-universal-release.apk"
                }
              ]
            }
        """.trimIndent()

        val requestedPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requestedPaths.add(path)
                return when {
                    path.startsWith("/mirror1/") -> MockResponse().setResponseCode(502).setBody("Bad Gateway")
                    path.startsWith("/mirror2/") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(manifestJson)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val fixedNow = 1_766_480_000_000L
        val repository = AppUpdateRepositoryImpl(
            cacheDir = File(tempDir, "cache"),
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = false),
            preferencesStore = prefsStore,
            currentVersionName = "1.0.0",
            supportedAbisProvider = { listOf("arm64-v8a", "armeabi-v7a") },
            manifestCandidatesProvider = { proxyDetected, settings ->
                UpdateUrlRouter.buildManifestCandidates(
                    proxyDetected = proxyDetected,
                    settings = settings,
                    releaseApiUrl = server.url("/direct-api").toString(),
                    manifestAssetUrl = manifestPath,
                    defaultCdnPrefixes = listOf(mirror1Prefix, mirror2Prefix),
                )
            },
            clockMs = { fixedNow },
        )

        val result = repository.checkForUpdate(forceManual = true).getOrThrow()

        assertTrue(result.hasUpdate)
        assertEquals("1.0.0", result.currentVersion)
        assertEquals("v1.1.0", result.latestRelease?.tagName)
        assertEquals("app-arm64-v8a-release.apk", result.matchedAsset?.name)
        assertEquals(expectedSha, result.matchedAsset?.sha256)
        assertEquals(12345678L, result.matchedAsset?.sizeBytes)
        assertEquals(ResolvedUpdateRoute.DOMESTIC_CDN, result.routeUsed)
        assertEquals(mirror2Prefix, result.activeCdnPrefix)
        assertFalse(result.proxyDetected)

        // Verify mirror #1 was tried first and failed over to mirror #2
        assertEquals(2, requestedPaths.size)
        assertTrue(requestedPaths[0].startsWith("/mirror1/"))
        assertTrue(requestedPaths[1].startsWith("/mirror2/"))

        // Verify lastCheckedAtMs persisted
        assertEquals(fixedNow, prefsStore.getSettingsSnapshot().lastCheckedAtMs)
    }

    @Test
    fun `checkForUpdate rejects HTTP 200 HTML parking page from dead CDN and fails over to next mirror`() = runTest {
        val mirror1Prefix = server.url("/html-mirror/").toString()
        val mirror2Prefix = server.url("/good-mirror/").toString()
        val manifestJson = """
            {
              "tagName": "v1.1.0",
              "versionName": "1.1.0",
              "releaseNotes": "Valid manifest from mirror #2",
              "assets": [
                {
                  "name": "app-universal-release.apk",
                  "sizeBytes": 5000000,
                  "downloadUrl": "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-universal-release.apk"
                }
              ]
            }
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/html-mirror/") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "text/html")
                        .setBody("<!DOCTYPE html><html><body>Proxy temporarily unavailable</body></html>")
                    path.startsWith("/good-mirror/") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(manifestJson)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val repository = AppUpdateRepositoryImpl(
            cacheDir = File(tempDir, "cache"),
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = false),
            preferencesStore = prefsStore,
            currentVersionName = "1.0.0",
            supportedAbisProvider = { listOf("arm64-v8a") },
            manifestCandidatesProvider = { proxyDetected, settings ->
                UpdateUrlRouter.buildManifestCandidates(
                    proxyDetected = proxyDetected,
                    settings = settings,
                    releaseApiUrl = server.url("/direct-api").toString(),
                    manifestAssetUrl = "https://github.com/Mokidor/AtelierP/releases/latest/download/release-manifest.json",
                    defaultCdnPrefixes = listOf(mirror1Prefix, mirror2Prefix),
                )
            },
        )

        val result = repository.checkForUpdate(forceManual = true).getOrThrow()
        assertTrue(result.hasUpdate)
        assertEquals(mirror2Prefix, result.activeCdnPrefix)
        assertEquals("app-universal-release.apk", result.matchedAsset?.name)
    }

    @Test
    fun `checkForUpdate parses GitHub Releases API when proxy detected and enriches SHA256SUMS`() = runTest {
        val expectedSha = sha256Hex("arm64-release-binary".toByteArray())
        val sumsUrl = server.url("/downloads/SHA256SUMS.txt").toString()
        val apiJson = """
            {
              "tag_name": "v1.2.0",
              "body": "Direct GitHub API notes",
              "published_at": "2026-12-23T09:00:00Z",
              "html_url": "https://github.com/Mokidor/AtelierP/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "app-arm64-v8a-release.apk",
                  "size": 998877,
                  "browser_download_url": "${server.url("/downloads/app-arm64-v8a-release.apk")}"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 120,
                  "browser_download_url": "$sumsUrl"
                }
              ]
            }
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/api/latest" -> MockResponse().setResponseCode(200).setBody(apiJson)
                "/downloads/SHA256SUMS.txt" -> MockResponse()
                    .setResponseCode(200)
                    .setBody("$expectedSha  app-arm64-v8a-release.apk\n")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val repository = AppUpdateRepositoryImpl(
            cacheDir = File(tempDir, "cache"),
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = true),
            preferencesStore = prefsStore,
            currentVersionName = "1.1.0",
            supportedAbisProvider = { listOf("arm64-v8a") },
            manifestCandidatesProvider = { proxyDetected, settings ->
                UpdateUrlRouter.buildManifestCandidates(
                    proxyDetected = proxyDetected,
                    settings = settings,
                    releaseApiUrl = server.url("/api/latest").toString(),
                    manifestAssetUrl = server.url("/manifest.json").toString(),
                    defaultCdnPrefixes = listOf(server.url("/cdn/").toString()),
                )
            },
        )

        val result = repository.checkForUpdate(forceManual = true).getOrThrow()
        assertTrue(result.hasUpdate)
        assertTrue(result.proxyDetected)
        assertEquals(ResolvedUpdateRoute.PROXY_DIRECT, result.routeUsed)
        assertEquals("Direct GitHub API notes", result.latestRelease?.releaseNotes)
        assertEquals(expectedSha, result.matchedAsset?.sha256)
    }

    @Test
    fun `downloadAndVerifyApk streams bytes with CDN failover and passes SHA-256 verification`() = runTest {
        val apkBytes = ByteArray(160 * 1024) { index -> (index % 251).toByte() }
        val expectedSha = sha256Hex(apkBytes)
        val mirror1Prefix = server.url("/cdn1/").toString()
        val mirror2Prefix = server.url("/cdn2/").toString()
        val rawApkUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-arm64-v8a-release.apk"

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/cdn1/") -> MockResponse().setResponseCode(502).setBody("Mirror down")
                    path.startsWith("/cdn2/") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/vnd.android.package-archive")
                        .setBody(Buffer().write(apkBytes))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val cacheDir = File(tempDir, "cache")
        val repository = AppUpdateRepositoryImpl(
            cacheDir = cacheDir,
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = false),
            preferencesStore = prefsStore,
            currentVersionName = "1.0.0",
            downloadCandidatesProvider = { rawUrl, proxyDetected, settings ->
                UpdateUrlRouter.buildDownloadCandidates(
                    rawDownloadUrl = rawUrl,
                    proxyDetected = proxyDetected,
                    settings = settings,
                    defaultCdnPrefixes = listOf(mirror1Prefix, mirror2Prefix),
                )
            },
        )

        val release = AppReleaseManifest(tagName = "v1.1.0", versionName = "1.1.0")
        val asset = AppUpdateAsset(
            name = "app-arm64-v8a-release.apk",
            downloadUrl = rawApkUrl,
            sizeBytes = apkBytes.size.toLong(),
            sha256 = expectedSha,
        )

        val states = repository.downloadAndVerifyApk(release, asset).toList()

        assertTrue(states.any { it is AppUpdateDownloadState.Downloading })
        assertTrue(states.any { it is AppUpdateDownloadState.Verifying })
        val finalState = states.last()
        assertTrue(finalState is AppUpdateDownloadState.ReadyToInstall, "Expected ReadyToInstall, got $finalState")

        val ready = finalState as AppUpdateDownloadState.ReadyToInstall
        assertTrue(ready.sha256Verified)
        assertEquals("v1.1.0", ready.release.tagName)

        val downloadedFile = File(ready.apkLocalPath)
        assertTrue(downloadedFile.isFile)
        assertEquals(File(cacheDir, "updates/app-arm64-v8a-release.apk").absolutePath, downloadedFile.absolutePath)
        assertArrayEquals(apkBytes, downloadedFile.readBytes())
    }

    @Test
    fun `downloadAndVerifyApk rejects corrupted APK on SHA-256 mismatch and deletes temp file`() = runTest {
        val apkBytes = "corrupted-apk-payload".toByteArray()
        val wrongSha = "0".repeat(64)
        val rawApkUrl = server.url("/direct/app-arm64-v8a-release.apk").toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/octet-stream")
                .setBody(Buffer().write(apkBytes)),
        )

        val cacheDir = File(tempDir, "cache")
        val repository = AppUpdateRepositoryImpl(
            cacheDir = cacheDir,
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = true),
            preferencesStore = prefsStore,
            currentVersionName = "1.0.0",
            downloadCandidatesProvider = { rawUrl, proxyDetected, settings ->
                UpdateUrlRouter.buildDownloadCandidates(
                    rawDownloadUrl = rawUrl,
                    proxyDetected = proxyDetected,
                    settings = settings.copy(networkMode = UpdateNetworkMode.DIRECT),
                )
            },
        )

        val release = AppReleaseManifest(tagName = "v1.1.0", versionName = "1.1.0")
        val asset = AppUpdateAsset(
            name = "app-arm64-v8a-release.apk",
            downloadUrl = rawApkUrl,
            sizeBytes = apkBytes.size.toLong(),
            sha256 = wrongSha,
        )

        val states = repository.downloadAndVerifyApk(release, asset).toList()

        assertTrue(states.any { it is AppUpdateDownloadState.Verifying })
        val finalState = states.last()
        assertTrue(finalState is AppUpdateDownloadState.Error, "Expected Error, got $finalState")
        val err = finalState as AppUpdateDownloadState.Error
        assertEquals(AppUpdateRepositoryImpl.SHA256_MISMATCH_ERROR, err.message)

        // Corrupt APK and temporary .part file must both be cleaned up
        val updatesDir = File(cacheDir, AppUpdateRepositoryImpl.UPDATES_CACHE_DIR)
        assertFalse(File(updatesDir, "app-arm64-v8a-release.apk").exists())
        assertFalse(File(updatesDir, "app-arm64-v8a-release.apk.part").exists())
    }

    @Test
    fun `downloadAndVerifyApk rejects truncated APK on byte-size mismatch and cleans up corrupt file`() = runTest {
        val truncatedBytes = "short-payload".toByteArray()
        val rawApkUrl = server.url("/direct/app-arm64-v8a-release.apk").toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/vnd.android.package-archive")
                .setBody(Buffer().write(truncatedBytes)),
        )

        val cacheDir = File(tempDir, "cache")
        val repository = AppUpdateRepositoryImpl(
            cacheDir = cacheDir,
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = true),
            preferencesStore = prefsStore,
            currentVersionName = "1.0.0",
            downloadCandidatesProvider = { rawUrl, proxyDetected, settings ->
                UpdateUrlRouter.buildDownloadCandidates(
                    rawDownloadUrl = rawUrl,
                    proxyDetected = proxyDetected,
                    settings = settings.copy(networkMode = UpdateNetworkMode.DIRECT),
                )
            },
        )

        val release = AppReleaseManifest(tagName = "v1.2.1", versionName = "1.2.1")
        val asset = AppUpdateAsset(
            name = "app-arm64-v8a-release.apk",
            downloadUrl = rawApkUrl,
            sizeBytes = truncatedBytes.size.toLong() + 1024L,
            sha256 = null,
        )

        val states = repository.downloadAndVerifyApk(release, asset).toList()
        assertTrue(states.any { it is AppUpdateDownloadState.Verifying })
        val finalState = states.last()
        assertTrue(finalState is AppUpdateDownloadState.Error, "Expected Error on size mismatch, got $finalState")
        val err = finalState as AppUpdateDownloadState.Error
        assertTrue(err.message.startsWith(AppUpdateRepositoryImpl.SIZE_MISMATCH_ERROR))

        val updatesDir = File(cacheDir, AppUpdateRepositoryImpl.UPDATES_CACHE_DIR)
        assertFalse(File(updatesDir, "app-arm64-v8a-release.apk").exists())
        assertFalse(File(updatesDir, "app-arm64-v8a-release.apk.part").exists())
    }

    @Test
    fun `downloadAndVerifyApk preserves Flow exception transparency when downstream collector throws`() = runTest {
        val apkBytes = ByteArray(128 * 1024) { (it % 199).toByte() }
        val rawApkUrl = server.url("/direct/app-arm64-v8a-release.apk").toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/vnd.android.package-archive")
                .setBody(Buffer().write(apkBytes)),
        )

        val cacheDir = File(tempDir, "cache")
        val repository = AppUpdateRepositoryImpl(
            cacheDir = cacheDir,
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = true),
            preferencesStore = prefsStore,
            currentVersionName = "1.0.0",
            downloadCandidatesProvider = { rawUrl, proxyDetected, settings ->
                UpdateUrlRouter.buildDownloadCandidates(
                    rawDownloadUrl = rawUrl,
                    proxyDetected = proxyDetected,
                    settings = settings.copy(networkMode = UpdateNetworkMode.DIRECT),
                )
            },
        )

        val release = AppReleaseManifest(tagName = "v1.2.1", versionName = "1.2.1")
        val asset = AppUpdateAsset(
            name = "app-arm64-v8a-release.apk",
            downloadUrl = rawApkUrl,
            sizeBytes = apkBytes.size.toLong(),
            sha256 = sha256Hex(apkBytes),
        )

        class DownstreamCollectorException : RuntimeException("downstream collector boom")

        val emittedBeforeThrow = mutableListOf<AppUpdateDownloadState>()
        var caught: Throwable? = null
        try {
            repository.downloadAndVerifyApk(release, asset).collect { state ->
                emittedBeforeThrow.add(state)
                if (state is AppUpdateDownloadState.Downloading) {
                    throw DownstreamCollectorException()
                }
            }
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue(
            caught is DownstreamCollectorException,
            "Expected DownstreamCollectorException to propagate transparently, got $caught",
        )
        assertFalse(emittedBeforeThrow.any { it is AppUpdateDownloadState.Error })

        val updatesDir = File(cacheDir, AppUpdateRepositoryImpl.UPDATES_CACHE_DIR)
        assertFalse(File(updatesDir, "app-arm64-v8a-release.apk.part").exists())
    }

    @Test
    fun `checkForUpdate tries direct SHA256SUMS before CDN mirror even in CDN mode and cleanupStaleApks removes old files`() = runTest {
        val directHash = sha256Hex("authentic-apk".toByteArray())
        val mirrorForgedHash = sha256Hex("forged-apk".toByteArray())
        val mirrorPrefix = server.url("/cdn-mirror/").toString()
        val directSumsUrl = server.url("/direct/SHA256SUMS.txt").toString()

        val manifestJson = """
            {
              "tagName": "v1.2.1",
              "versionName": "1.2.1",
              "releaseNotes": "Security update",
              "assets": [
                {
                  "name": "app-arm64-v8a-release.apk",
                  "size": 1234,
                  "downloadUrl": "${server.url("/direct/app-arm64-v8a-release.apk")}"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 120,
                  "downloadUrl": "$directSumsUrl"
                }
              ]
            }
        """.trimIndent()

        val requestedPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requestedPaths.add(path)
                return when {
                    path.startsWith("/cdn-mirror/") && path.contains("release-manifest.json") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(manifestJson)
                    path == "/direct/SHA256SUMS.txt" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("$directHash  app-arm64-v8a-release.apk\n")
                    path.startsWith("/cdn-mirror/") && path.contains("SHA256SUMS.txt") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("$mirrorForgedHash  app-arm64-v8a-release.apk\n")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val nowMs = 1_800_000_000_000L
        val cacheDir = File(tempDir, "cache")
        val repository = AppUpdateRepositoryImpl(
            cacheDir = cacheDir,
            httpClient = OkHttpClient(),
            proxyStatusProvider = fakeProxy(hasProxy = false),
            preferencesStore = prefsStore,
            currentVersionName = "1.2.1",
            supportedAbisProvider = { listOf("arm64-v8a") },
            manifestCandidatesProvider = { proxyDetected, settings ->
                UpdateUrlRouter.buildManifestCandidates(
                    proxyDetected = proxyDetected,
                    settings = settings,
                    releaseApiUrl = server.url("/direct-api").toString(),
                    manifestAssetUrl = "https://github.com/Mokidor/AtelierP/releases/latest/download/release-manifest.json",
                    defaultCdnPrefixes = listOf(mirrorPrefix),
                )
            },
            clockMs = { nowMs },
        )

        val result = repository.checkForUpdate(forceManual = true).getOrThrow()
        assertEquals(directHash, result.matchedAsset?.sha256)
        assertTrue(requestedPaths.contains("/direct/SHA256SUMS.txt"))

        // Verify cleanupStaleApks removes >24h APKs, current-version APKs, and .part files while preserving fresh newer APKs
        val updatesDir = File(cacheDir, AppUpdateRepositoryImpl.UPDATES_CACHE_DIR).apply { mkdirs() }
        val staleApk = File(updatesDir, "app-old-1.0.0.apk").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(nowMs - AppUpdateRepositoryImpl.STALE_APK_MAX_AGE_MS - 1_000L)
        }
        val currentVersionApk = File(updatesDir, "atelierp-v1.2.1-arm64.apk").apply {
            writeBytes(byteArrayOf(4, 5, 6))
            setLastModified(nowMs - 60_000L)
        }
        val abandonedPart = File(updatesDir, "app-arm64-v8a-release.apk.part").apply {
            writeBytes(byteArrayOf(7, 8, 9))
            setLastModified(nowMs - 10_000L)
        }
        val freshNewerApk = File(updatesDir, "app-v1.3.0-arm64-v8a-release.apk").apply {
            writeBytes(byteArrayOf(10, 11, 12))
            setLastModified(nowMs - 60_000L)
        }

        repository.cleanupStaleApks()

        assertFalse(staleApk.exists())
        assertFalse(currentVersionApk.exists())
        assertFalse(abandonedPart.exists())
        assertTrue(freshNewerApk.exists())
    }

    @Test
    fun `preferences store persists settings and ProxyDetector evaluates signals accurately`() = runTest {
        assertEquals(AppUpdateSettings(), prefsStore.settings.first())

        prefsStore.setAutoCheckOnLaunch(false)
        prefsStore.setNetworkMode(UpdateNetworkMode.CDN_ACCELERATE)
        prefsStore.setCustomCdnPrefix("  https://my-cdn.example.org/  ")
        prefsStore.setIgnoredVersionTag("v1.1.0")
        prefsStore.setLastCheckedAtMs(42_000L)

        val saved = prefsStore.getSettingsSnapshot()
        assertFalse(saved.autoCheckOnLaunch)
        assertEquals(UpdateNetworkMode.CDN_ACCELERATE, saved.networkMode)
        assertEquals("https://my-cdn.example.org/", saved.customCdnPrefix)
        assertEquals("v1.1.0", saved.ignoredVersionTag)
        assertEquals(42_000L, saved.lastCheckedAtMs)

        // ProxyDetector signal evaluation
        val vpnResult = ProxyDetector.evaluateSignals(hasVpnTransport = true)
        assertTrue(vpnResult.hasProxyOrVpn)
        assertTrue(vpnResult.detail.contains("VPN"))

        val httpProxyResult = ProxyDetector.evaluateSignals(
            hasVpnTransport = false,
            selectedProxies = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", 7890))),
        )
        assertTrue(httpProxyResult.hasProxyOrVpn)
        assertTrue(httpProxyResult.detail.contains("127.0.0.1:7890"))

        val jvmPropResult = ProxyDetector.evaluateSignals(
            hasVpnTransport = false,
            httpsProxyHost = "127.0.0.1",
        )
        assertTrue(jvmPropResult.hasProxyOrVpn)

        val directResult = ProxyDetector.evaluateSignals(
            hasVpnTransport = false,
            selectedProxies = listOf(Proxy.NO_PROXY),
        )
        assertFalse(directResult.hasProxyOrVpn)
        assertNotNull(directResult.detail)
    }

    private fun fakeProxy(hasProxy: Boolean): ProxyStatusProvider = object : ProxyStatusProvider {
        override fun detectProxy(): ProxyDetectionResult = ProxyDetectionResult(
            hasProxyOrVpn = hasProxy,
            detail = if (hasProxy) "已检测到 VPN 通道" else "未检测到代理或 VPN",
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
