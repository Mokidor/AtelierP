package com.mokidor.atelierp.domain.update

import com.mokidor.atelierp.domain.model.AppUpdateAsset
import com.mokidor.atelierp.domain.model.AppUpdateSettings
import com.mokidor.atelierp.domain.model.ResolvedUpdateRoute
import com.mokidor.atelierp.domain.model.UpdateNetworkMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppUpdateRouterTest {

    @Test
    fun `semver comparison handles v-prefix numeric ordering equality and pre-releases`() {
        assertTrue(AppUpdateVersionComparator.isNewer("v1.1.0", "1.0.0"))
        assertTrue(AppUpdateVersionComparator.isNewer("v1.10.0", "v1.9.0"))
        assertTrue(AppUpdateVersionComparator.isNewer("1.0.1", "1.0.0"))
        assertFalse(AppUpdateVersionComparator.isNewer("v1.1.0", "1.1.0"))
        assertFalse(AppUpdateVersionComparator.isNewer("1.0.0", "v1.1.0"))

        // Stable release has higher precedence than pre-release of the same core version
        assertTrue(AppUpdateVersionComparator.isNewer("v1.1.0", "1.1.0-beta.1"))
        assertFalse(AppUpdateVersionComparator.isNewer("1.1.0-beta.1", "v1.1.0"))

        // Pre-release comparison: numeric identifiers compared numerically
        assertTrue(AppUpdateVersionComparator.isNewer("1.1.0-beta.10", "1.1.0-beta.2"))
        assertTrue(AppUpdateVersionComparator.isNewer("1.1.0-rc.1", "1.1.0-beta.9"))
        assertTrue(AppUpdateVersionComparator.isNewer("1.1.0-beta.1", "1.0.9"))

        // Malformed inputs fail closed
        assertFalse(AppUpdateVersionComparator.isNewer("", "1.0.0"))
        assertFalse(AppUpdateVersionComparator.isNewer("invalid-tag", "1.0.0"))
    }

    @Test
    fun `selectBestAssetForAbis picks arm64-v8a then armeabi-v7a then universal fallback`() {
        val arm64 = AppUpdateAsset(
            name = "app-arm64-v8a-release.apk",
            downloadUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-arm64-v8a-release.apk",
            sizeBytes = 12_000_000L,
        )
        val armv7 = AppUpdateAsset(
            name = "app-armeabi-v7a-release.apk",
            downloadUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-armeabi-v7a-release.apk",
            sizeBytes = 11_000_000L,
        )
        val universal = AppUpdateAsset(
            name = "app-universal-release.apk",
            downloadUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-universal-release.apk",
            sizeBytes = 18_000_000L,
        )
        val sums = AppUpdateAsset(
            name = "SHA256SUMS.txt",
            downloadUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/SHA256SUMS.txt",
            sizeBytes = 256L,
        )
        val allAssets = listOf(sums, universal, armv7, arm64)

        assertEquals(
            arm64,
            AppUpdateVersionComparator.selectBestAssetForAbis(allAssets, listOf("arm64-v8a", "armeabi-v7a")),
        )
        assertEquals(
            armv7,
            AppUpdateVersionComparator.selectBestAssetForAbis(allAssets, listOf("armeabi-v7a")),
        )
        assertEquals(
            universal,
            AppUpdateVersionComparator.selectBestAssetForAbis(allAssets, listOf("x86_64")),
        )
        assertEquals(
            universal,
            AppUpdateVersionComparator.selectBestAssetForAbis(listOf(sums, universal), listOf("arm64-v8a")),
        )
        assertNull(
            AppUpdateVersionComparator.selectBestAssetForAbis(listOf(sums), listOf("arm64-v8a")),
        )
    }

    @Test
    fun `proxy detected in AUTO mode prioritizes direct GitHub then domestic CDN fallback`() {
        val settings = AppUpdateSettings(networkMode = UpdateNetworkMode.AUTO)
        val candidates = UpdateUrlRouter.buildManifestCandidates(
            proxyDetected = true,
            settings = settings,
        )

        assertTrue(candidates.size >= 5)
        // 1. Direct GitHub API
        assertEquals(UpdateUrlRouter.GITHUB_RELEASE_API_URL, candidates[0].url)
        assertEquals(ResolvedUpdateRoute.PROXY_DIRECT, candidates[0].route)
        assertTrue(candidates[0].isGitHubApiFormat)
        assertNull(candidates[0].cdnPrefix)

        // 2. Direct release-manifest.json
        assertEquals(UpdateUrlRouter.GITHUB_MANIFEST_ASSET_URL, candidates[1].url)
        assertEquals(ResolvedUpdateRoute.PROXY_DIRECT, candidates[1].route)
        assertFalse(candidates[1].isGitHubApiFormat)

        // 3+. Domestic CDN fallbacks wrapping release-manifest.json
        val cdnFallbacks = candidates.drop(2)
        assertEquals(UpdateUrlRouter.DEFAULT_DOMESTIC_CDN_PREFIXES.size, cdnFallbacks.size)
        cdnFallbacks.forEachIndexed { idx, endpoint ->
            val expectedPrefix = UpdateUrlRouter.DEFAULT_DOMESTIC_CDN_PREFIXES[idx]
            assertEquals(ResolvedUpdateRoute.CDN_FALLBACK, endpoint.route)
            assertEquals(expectedPrefix, endpoint.cdnPrefix)
            assertEquals(
                "${expectedPrefix.trimEnd('/')}/${UpdateUrlRouter.GITHUB_MANIFEST_ASSET_URL}",
                endpoint.url,
            )
        }
    }

    @Test
    fun `no proxy in AUTO mode puts custom CDN first then default domestic CDNs then direct fallback`() {
        val settings = AppUpdateSettings(
            networkMode = UpdateNetworkMode.AUTO,
            customCdnPrefix = "https://custom-mirror.example.org",
        )
        val candidates = UpdateUrlRouter.buildManifestCandidates(
            proxyDetected = false,
            settings = settings,
        )

        // First: user custom CDN
        assertEquals(
            "https://custom-mirror.example.org/${UpdateUrlRouter.GITHUB_MANIFEST_ASSET_URL}",
            candidates[0].url,
        )
        assertEquals(ResolvedUpdateRoute.DOMESTIC_CDN, candidates[0].route)
        assertEquals("https://custom-mirror.example.org/", candidates[0].cdnPrefix)

        // Next: 3 default domestic CDNs
        for (i in UpdateUrlRouter.DEFAULT_DOMESTIC_CDN_PREFIXES.indices) {
            val expectedPrefix = UpdateUrlRouter.DEFAULT_DOMESTIC_CDN_PREFIXES[i]
            val candidate = candidates[i + 1]
            assertEquals(ResolvedUpdateRoute.DOMESTIC_CDN, candidate.route)
            assertEquals(expectedPrefix, candidate.cdnPrefix)
            assertEquals(
                "${expectedPrefix.trimEnd('/')}/${UpdateUrlRouter.GITHUB_MANIFEST_ASSET_URL}",
                candidate.url,
            )
        }

        // Fallback: direct GitHub API + direct manifest
        val directApiFallback = candidates[1 + UpdateUrlRouter.DEFAULT_DOMESTIC_CDN_PREFIXES.size]
        assertEquals(UpdateUrlRouter.GITHUB_RELEASE_API_URL, directApiFallback.url)
        assertEquals(ResolvedUpdateRoute.DIRECT_FALLBACK, directApiFallback.route)
        assertTrue(directApiFallback.isGitHubApiFormat)
    }

    @Test
    fun `manual DIRECT mode uses only direct GitHub endpoints without CDN fallback`() {
        val settings = AppUpdateSettings(
            networkMode = UpdateNetworkMode.DIRECT,
            customCdnPrefix = "https://custom-mirror.example.org/",
        )
        val manifestCandidates = UpdateUrlRouter.buildManifestCandidates(
            proxyDetected = false,
            settings = settings,
        )
        assertEquals(2, manifestCandidates.size)
        assertTrue(manifestCandidates.all { it.route == ResolvedUpdateRoute.MANUAL_DIRECT && it.cdnPrefix == null })

        val apkUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-arm64-v8a-release.apk"
        val downloadCandidates = UpdateUrlRouter.buildDownloadCandidates(
            rawDownloadUrl = apkUrl,
            proxyDetected = false,
            settings = settings,
        )
        assertEquals(1, downloadCandidates.size)
        assertEquals(apkUrl, downloadCandidates[0].url)
        assertEquals(ResolvedUpdateRoute.MANUAL_DIRECT, downloadCandidates[0].route)
    }

    @Test
    fun `download candidates honor proxy direct vs domestic CDN with custom prefix deduplication`() {
        val rawApkUrl = "https://github.com/Mokidor/AtelierP/releases/download/v1.1.0/app-arm64-v8a-release.apk"

        // Duplicate custom prefix matching one of the defaults must not appear twice
        val cdnSettings = AppUpdateSettings(
            networkMode = UpdateNetworkMode.CDN_ACCELERATE,
            customCdnPrefix = "https://ghfast.top",
        )
        val cdnCandidates = UpdateUrlRouter.buildDownloadCandidates(
            rawDownloadUrl = rawApkUrl,
            proxyDetected = true, // CDN_ACCELERATE overrides proxy detection
            settings = cdnSettings,
        )
        assertEquals(4, cdnCandidates.size) // 3 unique CDNs + 1 direct fallback
        assertEquals("https://ghfast.top/", cdnCandidates[0].cdnPrefix)
        assertEquals("https://ghfast.top/$rawApkUrl", cdnCandidates[0].url)
        assertEquals(ResolvedUpdateRoute.DOMESTIC_CDN, cdnCandidates[0].route)
        assertEquals(rawApkUrl, cdnCandidates.last().url)
        assertEquals(ResolvedUpdateRoute.DIRECT_FALLBACK, cdnCandidates.last().route)

        // Proxy detected in AUTO mode -> direct first, then CDN fallbacks
        val autoCandidates = UpdateUrlRouter.buildDownloadCandidates(
            rawDownloadUrl = rawApkUrl,
            proxyDetected = true,
            settings = AppUpdateSettings(networkMode = UpdateNetworkMode.AUTO),
        )
        assertEquals(rawApkUrl, autoCandidates[0].url)
        assertEquals(ResolvedUpdateRoute.PROXY_DIRECT, autoCandidates[0].route)
        assertEquals(ResolvedUpdateRoute.CDN_FALLBACK, autoCandidates[1].route)
        assertEquals("https://gh-proxy.com/$rawApkUrl", autoCandidates[1].url)
    }
}
