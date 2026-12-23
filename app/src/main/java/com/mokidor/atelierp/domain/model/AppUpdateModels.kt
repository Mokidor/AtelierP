package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

/**
 * Network routing preference for self-updates from the public AtelierP GitHub releases.
 */
@Serializable
enum class UpdateNetworkMode(val displayLabelZh: String) {
    AUTO("自动"),
    DIRECT("直连"),
    CDN_ACCELERATE("国内 CDN"),
}

/**
 * Resolved network channel actually used to fetch release metadata or download an APK.
 */
enum class ResolvedUpdateRoute(val displayLabelZh: String) {
    PROXY_DIRECT("检测到代理/VPN · 直连 GitHub"),
    MANUAL_DIRECT("手动直连 GitHub"),
    DOMESTIC_CDN("未检测到代理 · 国内 CDN 加速"),
    CDN_FALLBACK("直连不可达 · 已切换国内 CDN 加速"),
    DIRECT_FALLBACK("CDN 不可达 · 已回退直连"),
}

/**
 * Result of inspecting the Android network stack for an active VPN tunnel or HTTP/SOCKS proxy.
 */
data class ProxyDetectionResult(
    val hasProxyOrVpn: Boolean,
    val detail: String,
)

/**
 * Single downloadable release asset (APK or checksum file) from an AtelierP GitHub Release.
 */
@Serializable
data class AppUpdateAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L,
    val sha256: String? = null,
)

/**
 * Release manifest normalized from either `release-manifest.json` or GitHub Releases API `/releases/latest`.
 */
@Serializable
data class AppReleaseManifest(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String = "",
    val publishedAt: String = "",
    val htmlUrl: String = "",
    val assets: List<AppUpdateAsset> = emptyList(),
)

/**
 * Outcome of checking for a newer AtelierP release.
 */
data class AppUpdateCheckResult(
    val hasUpdate: Boolean,
    val currentVersion: String,
    val latestRelease: AppReleaseManifest? = null,
    val matchedAsset: AppUpdateAsset? = null,
    val routeUsed: ResolvedUpdateRoute,
    val activeCdnPrefix: String? = null,
    val proxyDetected: Boolean = false,
)

/**
 * User-configurable auto-update preferences persisted locally in Jetpack DataStore.
 */
@Serializable
data class AppUpdateSettings(
    val autoCheckOnLaunch: Boolean = true,
    val networkMode: UpdateNetworkMode = UpdateNetworkMode.AUTO,
    val customCdnPrefix: String = "",
    val ignoredVersionTag: String = "",
    val lastCheckedAtMs: Long = 0L,
)

/**
 * Streaming download and SHA-256 integrity verification state for an APK update.
 */
sealed class AppUpdateDownloadState {
    data object Idle : AppUpdateDownloadState()

    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val routeLabel: String,
    ) : AppUpdateDownloadState() {
        val progress: Float?
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data object Verifying : AppUpdateDownloadState()

    data class ReadyToInstall(
        val apkLocalPath: String,
        val sha256Verified: Boolean,
        val release: AppReleaseManifest,
    ) : AppUpdateDownloadState()

    data class Error(
        val message: String,
    ) : AppUpdateDownloadState()
}
