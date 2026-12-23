package com.mokidor.atelierp.domain.update

import com.mokidor.atelierp.domain.model.AppUpdateSettings
import com.mokidor.atelierp.domain.model.ResolvedUpdateRoute
import com.mokidor.atelierp.domain.model.UpdateNetworkMode

/**
 * Smart update URL router that chooses between direct GitHub access (when proxy/VPN is active or
 * forced) and domestic CDN proxy acceleration (with user-configurable prefix override and automatic
 * failover in both directions).
 *
 * Strictly references ONLY AtelierP's own public GitHub repository (`Mokidor/AtelierP`).
 */
object UpdateUrlRouter {

    const val GITHUB_RELEASE_API_URL: String =
        "https://api.github.com/repos/Mokidor/AtelierP/releases/latest"

    const val GITHUB_MANIFEST_ASSET_URL: String =
        "https://github.com/Mokidor/AtelierP/releases/latest/download/release-manifest.json"

    const val GITHUB_RELEASES_PAGE_URL: String =
        "https://github.com/Mokidor/AtelierP/releases"

    val DEFAULT_DOMESTIC_CDN_PREFIXES: List<String> = listOf(
        "https://gh-proxy.com/",
        "https://ghfast.top/",
        "https://ghproxy.net/",
    )

    data class CandidateEndpoint(
        val url: String,
        val route: ResolvedUpdateRoute,
        val cdnPrefix: String? = null,
        val isGitHubApiFormat: Boolean = false,
    )

    /**
     * Normalizes a user-supplied CDN prefix to an HTTP/HTTPS base ending with `/`,
     * or returns `null` if blank or using an unsupported scheme.
     */
    fun normalizeCdnPrefix(rawPrefix: String): String? {
        val trimmed = rawPrefix.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.contains("://") -> return null
            else -> "https://$trimmed"
        }
        val clean = withScheme.trimEnd('/')
        if (clean.equals("https:", ignoreCase = true) ||
            clean.equals("http:", ignoreCase = true) ||
            clean.any { it.isWhitespace() }
        ) {
            return null
        }
        return "$clean/"
    }

    /**
     * Applies a CDN acceleration prefix cleanly as `"${prefix.trimEnd('/')}/$rawGitHubUrl"`.
     */
    fun applyCdnPrefix(prefix: String, rawGitHubUrl: String): String {
        val cleanPrefix = prefix.trim().trimEnd('/')
        val cleanTarget = rawGitHubUrl.trim()
        return "$cleanPrefix/$cleanTarget"
    }

    /**
     * Returns the ordered, deduplicated list of CDN prefixes, placing a valid user custom prefix first.
     */
    fun effectiveCdnPrefixes(
        customCdnPrefix: String,
        defaultCdnPrefixes: List<String> = DEFAULT_DOMESTIC_CDN_PREFIXES,
    ): List<String> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()

        normalizeCdnPrefix(customCdnPrefix)?.let { custom ->
            if (seen.add(custom.lowercase())) {
                result.add(custom)
            }
        }
        for (defaultPrefix in defaultCdnPrefixes) {
            val normalized = normalizeCdnPrefix(defaultPrefix) ?: continue
            if (seen.add(normalized.lowercase())) {
                result.add(normalized)
            }
        }
        return result
    }

    /**
     * Builds the ordered list of release metadata endpoints to probe with automatic failover.
     */
    fun buildManifestCandidates(
        proxyDetected: Boolean,
        settings: AppUpdateSettings,
        releaseApiUrl: String = GITHUB_RELEASE_API_URL,
        manifestAssetUrl: String = GITHUB_MANIFEST_ASSET_URL,
        defaultCdnPrefixes: List<String> = DEFAULT_DOMESTIC_CDN_PREFIXES,
    ): List<CandidateEndpoint> {
        val cdnPrefixes = effectiveCdnPrefixes(settings.customCdnPrefix, defaultCdnPrefixes)
        val candidates = mutableListOf<CandidateEndpoint>()

        val preferDirectFirst = when (settings.networkMode) {
            UpdateNetworkMode.DIRECT -> true
            UpdateNetworkMode.CDN_ACCELERATE -> false
            UpdateNetworkMode.AUTO -> proxyDetected
        }

        if (preferDirectFirst) {
            val directRoute = if (settings.networkMode == UpdateNetworkMode.DIRECT) {
                ResolvedUpdateRoute.MANUAL_DIRECT
            } else {
                ResolvedUpdateRoute.PROXY_DIRECT
            }
            candidates.add(
                CandidateEndpoint(
                    url = releaseApiUrl,
                    route = directRoute,
                    cdnPrefix = null,
                    isGitHubApiFormat = true,
                ),
            )
            candidates.add(
                CandidateEndpoint(
                    url = manifestAssetUrl,
                    route = directRoute,
                    cdnPrefix = null,
                    isGitHubApiFormat = false,
                ),
            )
            if (settings.networkMode == UpdateNetworkMode.AUTO) {
                cdnPrefixes.forEach { prefix ->
                    candidates.add(
                        CandidateEndpoint(
                            url = applyCdnPrefix(prefix, manifestAssetUrl),
                            route = ResolvedUpdateRoute.CDN_FALLBACK,
                            cdnPrefix = prefix,
                            isGitHubApiFormat = false,
                        ),
                    )
                }
            }
        } else {
            cdnPrefixes.forEach { prefix ->
                candidates.add(
                    CandidateEndpoint(
                        url = applyCdnPrefix(prefix, manifestAssetUrl),
                        route = ResolvedUpdateRoute.DOMESTIC_CDN,
                        cdnPrefix = prefix,
                        isGitHubApiFormat = false,
                    ),
                )
            }
            candidates.add(
                CandidateEndpoint(
                    url = releaseApiUrl,
                    route = ResolvedUpdateRoute.DIRECT_FALLBACK,
                    cdnPrefix = null,
                    isGitHubApiFormat = true,
                ),
            )
            candidates.add(
                CandidateEndpoint(
                    url = manifestAssetUrl,
                    route = ResolvedUpdateRoute.DIRECT_FALLBACK,
                    cdnPrefix = null,
                    isGitHubApiFormat = false,
                ),
            )
        }

        return candidates
    }

    /**
     * Builds the ordered list of APK download endpoints matching the same smart routing rules.
     */
    fun buildDownloadCandidates(
        rawDownloadUrl: String,
        proxyDetected: Boolean,
        settings: AppUpdateSettings,
        defaultCdnPrefixes: List<String> = DEFAULT_DOMESTIC_CDN_PREFIXES,
    ): List<CandidateEndpoint> {
        val cleanUrl = rawDownloadUrl.trim()
        if (cleanUrl.isEmpty()) return emptyList()

        val cdnPrefixes = effectiveCdnPrefixes(settings.customCdnPrefix, defaultCdnPrefixes)
        val candidates = mutableListOf<CandidateEndpoint>()

        val preferDirectFirst = when (settings.networkMode) {
            UpdateNetworkMode.DIRECT -> true
            UpdateNetworkMode.CDN_ACCELERATE -> false
            UpdateNetworkMode.AUTO -> proxyDetected
        }

        if (preferDirectFirst) {
            val directRoute = if (settings.networkMode == UpdateNetworkMode.DIRECT) {
                ResolvedUpdateRoute.MANUAL_DIRECT
            } else {
                ResolvedUpdateRoute.PROXY_DIRECT
            }
            candidates.add(
                CandidateEndpoint(
                    url = cleanUrl,
                    route = directRoute,
                    cdnPrefix = null,
                    isGitHubApiFormat = false,
                ),
            )
            if (settings.networkMode == UpdateNetworkMode.AUTO) {
                cdnPrefixes.forEach { prefix ->
                    candidates.add(
                        CandidateEndpoint(
                            url = applyCdnPrefix(prefix, cleanUrl),
                            route = ResolvedUpdateRoute.CDN_FALLBACK,
                            cdnPrefix = prefix,
                            isGitHubApiFormat = false,
                        ),
                    )
                }
            }
        } else {
            cdnPrefixes.forEach { prefix ->
                candidates.add(
                    CandidateEndpoint(
                        url = applyCdnPrefix(prefix, cleanUrl),
                        route = ResolvedUpdateRoute.DOMESTIC_CDN,
                        cdnPrefix = prefix,
                        isGitHubApiFormat = false,
                    ),
                )
            }
            candidates.add(
                CandidateEndpoint(
                    url = cleanUrl,
                    route = ResolvedUpdateRoute.DIRECT_FALLBACK,
                    cdnPrefix = null,
                    isGitHubApiFormat = false,
                ),
            )
        }

        return candidates
    }
}
