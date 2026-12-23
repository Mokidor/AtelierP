package com.mokidor.atelierp.domain.update

import com.mokidor.atelierp.domain.model.AppUpdateAsset

/**
 * Pure SemVer comparison and Android ABI APK asset selection helpers for AtelierP self-updates.
 */
object AppUpdateVersionComparator {

    private data class ParsedSemVer(
        val coreParts: List<Long>,
        val preReleaseParts: List<String>,
    )

    /**
     * Strips leading whitespace and an optional `v` / `V` prefix from a version tag.
     */
    fun normalizeVersion(rawVersion: String): String =
        rawVersion.trim().removePrefix("v").removePrefix("V").trim()

    /**
     * Returns `true` if [latestTag] represents a strictly newer version than [currentVersion].
     */
    fun isNewer(latestTag: String, currentVersion: String): Boolean {
        val latest = parseSemVer(latestTag) ?: return false
        val current = parseSemVer(currentVersion) ?: return false
        return compareParsed(latest, current) > 0
    }

    /**
     * Compares two version strings semantically.
     * Returns positive if [versionA] > [versionB], negative if [versionA] < [versionB], or 0 if equal.
     */
    fun compareVersions(versionA: String, versionB: String): Int {
        val parsedA = parseSemVer(versionA)
        val parsedB = parseSemVer(versionB)
        if (parsedA != null && parsedB != null) {
            return compareParsed(parsedA, parsedB)
        }
        return normalizeVersion(versionA).compareTo(normalizeVersion(versionB), ignoreCase = true)
    }

    /**
     * Picks the best release APK asset matching the device's [supportedAbis] priority order:
     * 1. `arm64-v8a` -> `*-arm64-v8a-release.apk` (or any `*arm64-v8a*.apk`)
     * 2. `armeabi-v7a` -> `*-armeabi-v7a-release.apk` (or any `*armeabi-v7a*.apk`)
     * 3. Fallback -> `*-universal-release.apk` (or any `*universal*.apk`)
     * 4. Final fallback -> any `.apk` asset
     */
    fun selectBestAssetForAbis(
        assets: List<AppUpdateAsset>,
        supportedAbis: List<String>,
    ): AppUpdateAsset? {
        val apkAssets = assets.filter { asset ->
            asset.name.trim().endsWith(".apk", ignoreCase = true) &&
                asset.downloadUrl.isNotBlank()
        }
        if (apkAssets.isEmpty()) return null

        val normalizedAbis = supportedAbis
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        for (abi in normalizedAbis) {
            val matched = when (abi) {
                "arm64-v8a" -> findApkByAbiToken(apkAssets, "arm64-v8a")
                "armeabi-v7a" -> findApkByAbiToken(apkAssets, "armeabi-v7a")
                else -> findApkByAbiToken(apkAssets, abi)
            }
            if (matched != null) return matched
        }

        val universalRelease = apkAssets.firstOrNull {
            it.name.lowercase().endsWith("-universal-release.apk")
        }
        if (universalRelease != null) return universalRelease

        val universalAny = apkAssets.firstOrNull {
            it.name.lowercase().contains("universal")
        }
        if (universalAny != null) return universalAny

        return apkAssets.firstOrNull { it.name.lowercase().contains("release") }
            ?: apkAssets.first()
    }

    private fun findApkByAbiToken(apkAssets: List<AppUpdateAsset>, abiToken: String): AppUpdateAsset? {
        val exactReleaseSuffix = "-$abiToken-release.apk"
        return apkAssets.firstOrNull { it.name.lowercase().endsWith(exactReleaseSuffix) }
            ?: apkAssets.firstOrNull { it.name.lowercase().contains(abiToken) }
    }

    private fun parseSemVer(raw: String): ParsedSemVer? {
        val normalized = normalizeVersion(raw)
        if (normalized.isEmpty()) return null

        // Build metadata (+...) does not affect version precedence per SemVer 2.0.0.
        val withoutBuild = normalized.substringBefore('+').trim()
        if (withoutBuild.isEmpty()) return null

        val dashIndex = withoutBuild.indexOf('-')
        val coreSegment = if (dashIndex >= 0) withoutBuild.substring(0, dashIndex) else withoutBuild
        val preReleaseSegment = if (dashIndex >= 0) withoutBuild.substring(dashIndex + 1).trim() else ""

        if (coreSegment.isEmpty()) return null
        val coreParts = coreSegment.split('.').map { part ->
            part.trim().toLongOrNull() ?: return null
        }
        if (coreParts.isEmpty()) return null

        val preReleaseParts = if (preReleaseSegment.isEmpty()) {
            emptyList()
        } else {
            preReleaseSegment.split('.').map { it.trim() }.filter { it.isNotEmpty() }
        }

        return ParsedSemVer(
            coreParts = coreParts,
            preReleaseParts = preReleaseParts,
        )
    }

    private fun compareParsed(a: ParsedSemVer, b: ParsedSemVer): Int {
        val maxCoreLen = maxOf(a.coreParts.size, b.coreParts.size, 3)
        for (i in 0 until maxCoreLen) {
            val partA = a.coreParts.getOrElse(i) { 0L }
            val partB = b.coreParts.getOrElse(i) { 0L }
            if (partA != partB) {
                return partA.compareTo(partB)
            }
        }

        // Core versions match: a stable release has higher precedence than a pre-release.
        val aIsPre = a.preReleaseParts.isNotEmpty()
        val bIsPre = b.preReleaseParts.isNotEmpty()
        if (!aIsPre && !bIsPre) return 0
        if (!aIsPre && bIsPre) return 1
        if (aIsPre && !bIsPre) return -1

        val minPreLen = minOf(a.preReleaseParts.size, b.preReleaseParts.size)
        for (i in 0 until minPreLen) {
            val idA = a.preReleaseParts[i]
            val idB = b.preReleaseParts[i]
            if (idA == idB) continue

            val numA = idA.toLongOrNull()
            val numB = idB.toLongOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null && numB == null -> -1 // Numeric identifiers have lower precedence than non-numeric.
                numA == null && numB != null -> 1
                else -> idA.lowercase().compareTo(idB.lowercase())
            }
            if (cmp != 0) return cmp
        }

        return a.preReleaseParts.size.compareTo(b.preReleaseParts.size)
    }
}
