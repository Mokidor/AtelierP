package com.mokidor.atelierp.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.mokidor.atelierp.data.network.awaitResponse
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.AppReleaseManifest
import com.mokidor.atelierp.domain.model.AppUpdateAsset
import com.mokidor.atelierp.domain.model.AppUpdateCheckResult
import com.mokidor.atelierp.domain.model.AppUpdateDownloadState
import com.mokidor.atelierp.domain.model.AppUpdateSettings
import com.mokidor.atelierp.domain.model.ProxyDetectionResult
import com.mokidor.atelierp.domain.repository.AppUpdateRepository
import com.mokidor.atelierp.domain.update.AppUpdateVersionComparator
import com.mokidor.atelierp.domain.update.UpdateUrlRouter
import com.mokidor.atelierp.domain.update.UpdateUrlRouter.CandidateEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * OkHttp-backed implementation of [AppUpdateRepository] featuring:
 * - Fast 8-second per-candidate failover across direct GitHub & domestic CDN proxy prefixes
 * - Dual parser supporting both custom `release-manifest.json` and GitHub Releases `/releases/latest` API
 * - Optional `SHA256SUMS.txt` checksum enrichment via the winning network route
 * - Streaming APK download with live byte progress and mandatory SHA-256 verification when a digest is known
 * - Native Android installer intent builder via `FileProvider`
 */
class AppUpdateRepositoryImpl internal constructor(
    private val cacheDir: File,
    httpClient: OkHttpClient,
    private val proxyStatusProvider: ProxyStatusProvider,
    private val preferencesStore: AppUpdatePreferencesStore,
    override val currentVersionName: String,
    private val supportedAbisProvider: () -> List<String> = { defaultSupportedAbis() },
    private val manifestCandidatesProvider: (Boolean, AppUpdateSettings) -> List<CandidateEndpoint> =
        { proxyDetected, settings -> UpdateUrlRouter.buildManifestCandidates(proxyDetected, settings) },
    private val downloadCandidatesProvider: (String, Boolean, AppUpdateSettings) -> List<CandidateEndpoint> =
        { rawUrl, proxyDetected, settings -> UpdateUrlRouter.buildDownloadCandidates(rawUrl, proxyDetected, settings) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AppUpdateRepository {

    constructor(
        context: Context,
        httpClient: OkHttpClient,
        proxyStatusProvider: ProxyStatusProvider,
        preferencesStore: AppUpdatePreferencesStore,
        currentVersionName: String,
    ) : this(
        cacheDir = context.applicationContext.cacheDir,
        httpClient = httpClient,
        proxyStatusProvider = proxyStatusProvider,
        preferencesStore = preferencesStore,
        currentVersionName = currentVersionName,
    )

    private val manifestClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(MANIFEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(MANIFEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(MANIFEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(DOWNLOAD_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(DOWNLOAD_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(DOWNLOAD_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var lastWorkingCdnPrefix: String? = null

    override fun inspectProxyStatus(): ProxyDetectionResult = proxyStatusProvider.detectProxy()

    override suspend fun checkForUpdate(forceManual: Boolean): Result<AppUpdateCheckResult> =
        withContext(ioDispatcher) {
            val proxyResult = runCatching { proxyStatusProvider.detectProxy() }
                .getOrDefault(ProxyDetectionResult(hasProxyOrVpn = false, detail = "未检测到代理或 VPN"))
            val settings = preferencesStore.getSettingsSnapshot()
            val candidates = manifestCandidatesProvider(proxyResult.hasProxyOrVpn, settings)

            if (candidates.isEmpty()) {
                return@withContext Result.failure(
                    AppError.NetworkUnavailable("没有可用的更新检查通道，请检查网络模式设置。"),
                )
            }

            val failureSummaries = mutableListOf<String>()

            for (candidate in candidates) {
                currentCoroutineContext().ensureActive()
                val attempt = fetchManifestFromCandidate(candidate)
                val manifest = attempt.getOrNull()
                if (manifest != null) {
                    lastWorkingCdnPrefix = candidate.cdnPrefix
                    val supportedAbis = supportedAbisProvider()
                    val selectedAsset = AppUpdateVersionComparator.selectBestAssetForAbis(
                        assets = manifest.assets,
                        supportedAbis = supportedAbis,
                    )

                    val enrichedManifest: AppReleaseManifest
                    val enrichedAsset: AppUpdateAsset?
                    if (selectedAsset != null && selectedAsset.sha256.isNullOrBlank()) {
                        val fetchedSha = fetchSha256FromSumsIfAvailable(manifest, selectedAsset, candidate)
                        if (!fetchedSha.isNullOrBlank()) {
                            enrichedAsset = selectedAsset.copy(sha256 = fetchedSha)
                            enrichedManifest = manifest.copy(
                                assets = manifest.assets.map { item ->
                                    if (item.name == selectedAsset.name) item.copy(sha256 = fetchedSha) else item
                                },
                            )
                        } else {
                            enrichedManifest = manifest
                            enrichedAsset = selectedAsset
                        }
                    } else {
                        enrichedManifest = manifest
                        enrichedAsset = selectedAsset
                    }

                    val hasUpdate = AppUpdateVersionComparator.isNewer(
                        latestTag = enrichedManifest.tagName,
                        currentVersion = currentVersionName,
                    )
                    preferencesStore.setLastCheckedAtMs(clockMs())

                    return@withContext Result.success(
                        AppUpdateCheckResult(
                            hasUpdate = hasUpdate,
                            currentVersion = currentVersionName,
                            latestRelease = enrichedManifest,
                            matchedAsset = enrichedAsset,
                            routeUsed = candidate.route,
                            activeCdnPrefix = candidate.cdnPrefix,
                            proxyDetected = proxyResult.hasProxyOrVpn,
                        ),
                    )
                } else {
                    val err = attempt.exceptionOrNull()
                    if (err is CancellationException) throw err
                    val reason = err?.message?.take(80).orEmpty().ifBlank { "不可达" }
                    failureSummaries.add(reason)
                }
            }

            val summary = failureSummaries.lastOrNull().orEmpty().ifBlank { "网络连接超时" }
            Result.failure(
                AppError.NetworkUnavailable(
                    "检查更新失败：所有更新通道均不可达（$summary）。请检查网络或配置自定义国内 CDN 前缀。",
                ),
            )
        }

    override fun downloadAndVerifyApk(
        release: AppReleaseManifest,
        asset: AppUpdateAsset,
    ): Flow<AppUpdateDownloadState> = flow {
        val updatesDir = File(cacheDir, UPDATES_CACHE_DIR).apply { mkdirs() }
        val safeFileName = sanitizeApkFileName(asset.name)
        val finalApkFile = File(updatesDir, safeFileName)
        val tempFile = File(updatesDir, "$safeFileName.part")

        cleanupOldUpdateFiles(updatesDir)

        val proxyResult = runCatching { proxyStatusProvider.detectProxy() }
            .getOrDefault(ProxyDetectionResult(hasProxyOrVpn = false, detail = "未检测到代理或 VPN"))
        val settings = preferencesStore.getSettingsSnapshot()
        val rawCandidates = downloadCandidatesProvider(
            asset.downloadUrl,
            proxyResult.hasProxyOrVpn,
            settings,
        )
        val candidates = prioritizeLastWorkingCdn(rawCandidates)

        if (candidates.isEmpty()) {
            emit(AppUpdateDownloadState.Error("未找到可用的安装包下载地址"))
            return@flow
        }

        var lastFailureReason = "连接失败"
        var downloadSucceeded = false

        for (candidate in candidates) {
            currentCoroutineContext().ensureActive()
            if (tempFile.exists()) tempFile.delete()

            val responseResult: Result<Response> = try {
                val request = Request.Builder()
                    .url(candidate.url)
                    .get()
                    .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                    .header("User-Agent", buildUserAgent())
                    .build()
                Result.success(downloadClient.newCall(request).awaitResponse())
            } catch (ce: CancellationException) {
                tempFile.delete()
                throw ce
            } catch (e: Exception) {
                tempFile.delete()
                Result.failure(e)
            }

            val response = responseResult.getOrNull()
            if (response == null) {
                val err = responseResult.exceptionOrNull()
                lastFailureReason = err?.message?.take(80).orEmpty()
                    .ifBlank { err?.javaClass?.simpleName ?: "连接失败" }
                continue
            }

            if (response.code != 200) {
                lastFailureReason = "HTTP ${response.code}"
                response.close()
                continue
            }

            val contentType = response.header("Content-Type").orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                lastFailureReason = "镜像返回了网页而非安装包"
                response.close()
                continue
            }

            val body = response.body
            if (body == null) {
                lastFailureReason = "响应体为空"
                response.close()
                continue
            }

            val totalBytes = body.contentLength().takeIf { it > 0L }
                ?: asset.sizeBytes.takeIf { it > 0L }
                ?: -1L

            var downloadedBytes = 0L
            var candidateIoFailed = false

            // Stream bytes while keeping emit() outside network/IO catch blocks so downstream
            // collector exceptions propagate transparently per Kotlin Flow contract.
            try {
                response.use {
                    emit(
                        AppUpdateDownloadState.Downloading(
                            downloadedBytes = 0L,
                            totalBytes = totalBytes,
                            routeLabel = candidate.route.displayLabelZh,
                        ),
                    )

                    var lastEmittedBytes = 0L
                    var lastEmittedAt = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = try {
                                    input.read(buffer)
                                } catch (io: IOException) {
                                    lastFailureReason = io.message?.take(80).orEmpty()
                                        .ifBlank { io.javaClass.simpleName }
                                    candidateIoFailed = true
                                    break
                                }
                                if (read == -1) break
                                try {
                                    output.write(buffer, 0, read)
                                } catch (io: IOException) {
                                    lastFailureReason = io.message?.take(80).orEmpty()
                                        .ifBlank { io.javaClass.simpleName }
                                    candidateIoFailed = true
                                    break
                                }
                                downloadedBytes += read

                                val now = System.nanoTime()
                                if (downloadedBytes - lastEmittedBytes >= PROGRESS_BYTE_STEP ||
                                    now - lastEmittedAt >= PROGRESS_INTERVAL_NANOS
                                ) {
                                    lastEmittedBytes = downloadedBytes
                                    lastEmittedAt = now
                                    emit(
                                        AppUpdateDownloadState.Downloading(
                                            downloadedBytes = downloadedBytes,
                                            totalBytes = totalBytes,
                                            routeLabel = candidate.route.displayLabelZh,
                                        ),
                                    )
                                }
                            }
                            if (!candidateIoFailed) {
                                try {
                                    output.flush()
                                } catch (io: IOException) {
                                    lastFailureReason = io.message?.take(80).orEmpty()
                                        .ifBlank { io.javaClass.simpleName }
                                    candidateIoFailed = true
                                }
                            }
                        }
                    }

                    if (!candidateIoFailed && downloadedBytes > 0L) {
                        emit(
                            AppUpdateDownloadState.Downloading(
                                downloadedBytes = downloadedBytes,
                                totalBytes = if (totalBytes > 0L) totalBytes else downloadedBytes,
                                routeLabel = candidate.route.displayLabelZh,
                            ),
                        )
                    }
                }
            } catch (t: Throwable) {
                tempFile.delete()
                throw t
            }

            if (candidateIoFailed) {
                tempFile.delete()
                continue
            }

            if (downloadedBytes <= 0L) {
                tempFile.delete()
                lastFailureReason = "下载内容为空"
                continue
            }

            lastWorkingCdnPrefix = candidate.cdnPrefix
            downloadSucceeded = true
            break
        }

        if (!downloadSucceeded || !tempFile.isFile) {
            tempFile.delete()
            emit(
                AppUpdateDownloadState.Error(
                    "下载更新失败：所有下载通道均不可达（$lastFailureReason），请稍后重试或切换网络模式。",
                ),
            )
            return@flow
        }

        emit(AppUpdateDownloadState.Verifying)

        val actualSizeBytes = tempFile.length()
        if (asset.sizeBytes > 0L && actualSizeBytes != asset.sizeBytes) {
            tempFile.delete()
            finalApkFile.delete()
            emit(
                AppUpdateDownloadState.Error(
                    "$SIZE_MISMATCH_ERROR（预期 ${asset.sizeBytes} 字节，实际 $actualSizeBytes 字节）",
                ),
            )
            return@flow
        }

        val expectedSha256 = asset.sha256
            ?.trim()
            ?.removePrefix("sha256:")
            ?.removePrefix("SHA256:")
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
        val sha256Verified = if (expectedSha256 != null) {
            val actualSha256 = runCatching { computeFileSha256(tempFile) }.getOrNull()
            if (actualSha256 == null || !actualSha256.equals(expectedSha256, ignoreCase = true)) {
                tempFile.delete()
                finalApkFile.delete()
                emit(AppUpdateDownloadState.Error(SHA256_MISMATCH_ERROR))
                return@flow
            }
            true
        } else {
            false
        }

        if (finalApkFile.exists()) {
            finalApkFile.delete()
        }
        val moved = tempFile.renameTo(finalApkFile)
        if (!moved) {
            runCatching {
                tempFile.copyTo(finalApkFile, overwrite = true)
                tempFile.delete()
            }.onFailure { err ->
                tempFile.delete()
                emit(AppUpdateDownloadState.Error("保存安装包失败：${err.message.orEmpty()}"))
                return@flow
            }
        }

        emit(
            AppUpdateDownloadState.ReadyToInstall(
                apkLocalPath = finalApkFile.absolutePath,
                sha256Verified = sha256Verified,
                release = release,
            ),
        )
    }.flowOn(ioDispatcher)

    /**
     * Removes stale `.apk` files (older than [maxAgeMs] or matching the currently installed version)
     * and abandoned `.part` downloads from `cacheDir/updates/`. Safe to call off the main thread at startup.
     */
    fun cleanupStaleApks(maxAgeMs: Long = STALE_APK_MAX_AGE_MS) {
        val updatesDir = File(cacheDir, UPDATES_CACHE_DIR)
        if (!updatesDir.isDirectory) return
        val nowMs = clockMs()
        val normalizedCurrent = AppUpdateVersionComparator.normalizeVersion(currentVersionName)
        updatesDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            val isPart = name.endsWith(".part", ignoreCase = true)
            val isApk = name.endsWith(".apk", ignoreCase = true)
            if (!isPart && !isApk) return@forEach

            val isExpired = nowMs - file.lastModified() >= maxAgeMs
            val matchesCurrentVersion = isApk &&
                normalizedCurrent.isNotEmpty() &&
                name.contains(normalizedCurrent, ignoreCase = true)

            if (isPart || isExpired || matchesCurrentVersion) {
                runCatching { file.delete() }
            }
        }
    }

    private suspend fun fetchManifestFromCandidate(
        candidate: CandidateEndpoint,
    ): Result<AppReleaseManifest> {
        return try {
            val requestBuilder = Request.Builder()
                .url(candidate.url)
                .get()
                .header("User-Agent", buildUserAgent())
                .header("Cache-Control", "no-cache")

            if (candidate.isGitHubApiFormat) {
                requestBuilder
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
            } else {
                requestBuilder.header("Accept", "application/json, text/plain, */*")
            }

            manifestClient.newCall(requestBuilder.build()).awaitResponse().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${response.code}"))
                }
                val body = response.body?.string().orEmpty()
                val parsed = parseManifestJson(body, candidate.isGitHubApiFormat)
                    ?: return Result.failure(IllegalStateException("响应内容不是有效的版本清单"))
                Result.success(parsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fetchSha256FromSumsIfAvailable(
        manifest: AppReleaseManifest,
        targetAsset: AppUpdateAsset,
        winningCandidate: CandidateEndpoint,
    ): String? {
        val sumsAsset = manifest.assets.firstOrNull { asset ->
            asset.name.equals("SHA256SUMS.txt", ignoreCase = true) && asset.downloadUrl.isNotBlank()
        } ?: return null

        // Always try direct GitHub first for SHA256SUMS.txt even in CDN mode so a compromised mirror
        // cannot forge both APK and checksum when direct GitHub metadata is reachable.
        val candidateUrls = buildList {
            add(sumsAsset.downloadUrl)
            if (!winningCandidate.cdnPrefix.isNullOrBlank()) {
                val cdnUrl = UpdateUrlRouter.applyCdnPrefix(
                    winningCandidate.cdnPrefix,
                    sumsAsset.downloadUrl,
                )
                if (cdnUrl != sumsAsset.downloadUrl) {
                    add(cdnUrl)
                }
            }
        }

        for (sumsUrl in candidateUrls) {
            currentCoroutineContext().ensureActive()
            val hash = try {
                val request = Request.Builder()
                    .url(sumsUrl)
                    .get()
                    .header("Accept", "text/plain, */*")
                    .header("User-Agent", buildUserAgent())
                    .build()
                manifestClient.newCall(request).awaitResponse().use { response ->
                    if (!response.isSuccessful) return@use null
                    val content = response.body?.string().orEmpty()
                    parseSha256ForAsset(content, targetAsset.name)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
            if (!hash.isNullOrBlank()) return hash
        }
        return null
    }

    private fun prioritizeLastWorkingCdn(
        candidates: List<CandidateEndpoint>,
    ): List<CandidateEndpoint> {
        val preferred = lastWorkingCdnPrefix ?: return candidates
        val firstCandidate = candidates.firstOrNull() ?: return candidates
        // Only reorder CDN mirrors when CDN is already the primary route (never jump ahead of direct).
        if (firstCandidate.cdnPrefix == null) return candidates

        val matchIndex = candidates.indexOfFirst { candidate ->
            candidate.route == firstCandidate.route &&
                candidate.cdnPrefix.equals(preferred, ignoreCase = true)
        }
        if (matchIndex <= 0) return candidates

        val reordered = candidates.toMutableList()
        val winner = reordered.removeAt(matchIndex)
        reordered.add(0, winner)
        return reordered
    }

    private fun cleanupOldUpdateFiles(updatesDir: File) {
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk", ignoreCase = true) ||
                    file.name.endsWith(".part", ignoreCase = true))
            ) {
                runCatching { file.delete() }
            }
        }
    }

    private fun buildUserAgent(): String =
        "AtelierP/${AppUpdateVersionComparator.normalizeVersion(currentVersionName)} (Android)"

    companion object {
        const val UPDATES_CACHE_DIR: String = "updates"
        const val APK_MIME_TYPE: String = "application/vnd.android.package-archive"
        const val SHA256_MISMATCH_ERROR: String = "APK 校验失败（SHA-256 不匹配），请重试"
        const val SIZE_MISMATCH_ERROR: String = "APK 大小校验失败，文件可能已损坏，请重试"
        const val STALE_APK_MAX_AGE_MS: Long = 24L * 60L * 60L * 1000L

        private const val MANIFEST_TIMEOUT_SECONDS = 8L
        private const val DOWNLOAD_CONNECT_TIMEOUT_SECONDS = 10L
        private const val DOWNLOAD_READ_TIMEOUT_SECONDS = 60L
        private const val DOWNLOAD_BUFFER_SIZE = 8 * 1024
        private const val PROGRESS_BYTE_STEP = 64 * 1024L
        private const val PROGRESS_INTERVAL_NANOS = 120_000_000L

        private val lenientJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

        /**
         * Builds a native Android package-installer [Intent] backed by AtelierP's `FileProvider`.
         */
        fun createInstallIntent(context: Context, apkFile: File): Intent {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        /**
         * Builds the Android 8+ Settings intent guiding the user to grant "Install unknown apps"
         * permission for AtelierP.
         */
        fun createUnknownSourcesSettingsIntent(context: Context): Intent =
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        internal fun defaultSupportedAbis(): List<String> =
            runCatching { Build.SUPPORTED_ABIS?.filter { it.isNotBlank() }.orEmpty() }
                .getOrDefault(emptyList())

        internal fun parseManifestJson(
            rawBody: String,
            isGitHubApiFormat: Boolean,
        ): AppReleaseManifest? {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null

            val root = runCatching {
                lenientJson.parseToJsonElement(trimmed) as? JsonObject
            }.getOrNull() ?: return null

            val tagName = if (isGitHubApiFormat) {
                root.stringOrNull("tag_name") ?: root.stringOrNull("tagName")
            } else {
                root.stringOrNull("tagName") ?: root.stringOrNull("tag_name")
            }?.trim().orEmpty()

            if (tagName.isEmpty()) return null

            val versionName = root.stringOrNull("versionName")?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: AppUpdateVersionComparator.normalizeVersion(tagName)

            val releaseNotes = if (isGitHubApiFormat) {
                root.stringOrNull("body") ?: root.stringOrNull("releaseNotes")
            } else {
                root.stringOrNull("releaseNotes") ?: root.stringOrNull("body")
            }.orEmpty()

            val publishedAt = (root.stringOrNull("publishedAt")
                ?: root.stringOrNull("published_at")).orEmpty()

            val htmlUrl = (root.stringOrNull("htmlUrl")
                ?: root.stringOrNull("html_url"))
                ?.takeIf { it.isNotBlank() }
                ?: "${UpdateUrlRouter.GITHUB_RELEASES_PAGE_URL}/tag/$tagName"

            val assetsArray = root["assets"] as? JsonArray
            val parsedAssets = assetsArray.orEmpty().mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val name = obj.stringOrNull("name")?.trim().orEmpty()
                val downloadUrl = (obj.stringOrNull("downloadUrl")
                    ?: obj.stringOrNull("browser_download_url"))?.trim().orEmpty()
                if (name.isEmpty() || downloadUrl.isEmpty()) return@mapNotNull null

                val sizeBytes = obj.longOrNull("sizeBytes")
                    ?: obj.longOrNull("size")
                    ?: 0L
                val sha256 = normalizeSha256(
                    obj.stringOrNull("sha256") ?: obj.stringOrNull("digest"),
                )

                AppUpdateAsset(
                    name = name,
                    downloadUrl = downloadUrl,
                    sizeBytes = sizeBytes,
                    sha256 = sha256,
                )
            }

            return AppReleaseManifest(
                tagName = tagName,
                versionName = versionName,
                releaseNotes = releaseNotes,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                assets = parsedAssets,
            )
        }

        internal fun parseSha256ForAsset(
            sumsContent: String,
            targetFileName: String,
        ): String? {
            val cleanTarget = File(targetFileName).name
            for (rawLine in sumsContent.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val tokens = line.split(Regex("\\s+"), limit = 2)
                if (tokens.size < 2) continue
                val hash = normalizeSha256(tokens[0]) ?: continue
                val fileToken = tokens[1].trim().removePrefix("*").removePrefix("./")
                val baseName = File(fileToken).name
                if (baseName.equals(cleanTarget, ignoreCase = true)) {
                    return hash
                }
            }
            return null
        }

        internal fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        }

        private fun normalizeSha256(raw: String?): String? {
            val cleaned = raw?.trim()
                ?.removePrefix("sha256:")
                ?.removePrefix("SHA256:")
                ?.trim()
                ?.lowercase()
                ?: return null
            return cleaned.takeIf { SHA256_HEX_REGEX.matches(it) }
        }

        private fun sanitizeApkFileName(rawName: String): String {
            val base = File(rawName.trim()).name
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('_')
            if (base.isEmpty()) return "atelierp-update.apk"
            return if (base.endsWith(".apk", ignoreCase = true)) base else "$base.apk"
        }

        private fun JsonObject.stringOrNull(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.longOrNull(key: String): Long? =
            (this[key] as? JsonPrimitive)?.longOrNull
    }
}
