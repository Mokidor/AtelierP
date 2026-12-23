package com.mokidor.atelierp.data.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.mokidor.atelierp.domain.model.ProxyDetectionResult
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI

/**
 * Abstraction for inspecting whether the device currently routes traffic through a VPN or proxy.
 */
interface ProxyStatusProvider {
    fun detectProxy(): ProxyDetectionResult
}

/**
 * Android implementation of [ProxyStatusProvider] using zero extra native libraries:
 * 1. `ConnectivityManager.activeNetwork` -> `NetworkCapabilities.TRANSPORT_VPN`
 *    (detects Clash / Mihomo / v2rayNG / sing-box / WireGuard VPN tunnels)
 * 2. `ProxySelector.getDefault().select(URI("https://github.com"))`
 *    (detects system HTTP/SOCKS proxies)
 * 3. `ConnectivityManager.defaultProxy` & JVM `https.proxyHost` / `http.proxyHost` properties
 */
class ProxyDetector(
    context: Context,
) : ProxyStatusProvider {

    private val appContext: Context = context.applicationContext

    override fun detectProxy(): ProxyDetectionResult {
        val cm = runCatching {
            appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()

        val hasVpn = runCatching {
            val activeNetwork = cm?.activeNetwork ?: return@runCatching false
            val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return@runCatching false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)

        val selectedProxies = runCatching {
            ProxySelector.getDefault()?.select(GITHUB_PROBE_URI).orEmpty()
        }.getOrDefault(emptyList())

        val systemDefaultProxyHost = runCatching {
            cm?.defaultProxy?.let { proxyInfo ->
                val host = proxyInfo.host?.trim().orEmpty()
                if (host.isNotEmpty()) {
                    if (proxyInfo.port > 0) "$host:${proxyInfo.port}" else host
                } else {
                    null
                }
            }
        }.getOrNull()

        val httpsProxyHost = runCatching { System.getProperty("https.proxyHost") }.getOrNull()
        val httpProxyHost = runCatching { System.getProperty("http.proxyHost") }.getOrNull()
        val socksProxyHost = runCatching { System.getProperty("socksProxyHost") }.getOrNull()

        return evaluateSignals(
            hasVpnTransport = hasVpn,
            selectedProxies = selectedProxies,
            systemDefaultProxyHost = systemDefaultProxyHost,
            httpsProxyHost = httpsProxyHost,
            httpProxyHost = httpProxyHost,
            socksProxyHost = socksProxyHost,
        )
    }

    companion object {
        private val GITHUB_PROBE_URI: URI = URI.create("https://github.com")

        internal fun evaluateSignals(
            hasVpnTransport: Boolean,
            selectedProxies: List<Proxy> = emptyList(),
            systemDefaultProxyHost: String? = null,
            httpsProxyHost: String? = null,
            httpProxyHost: String? = null,
            socksProxyHost: String? = null,
        ): ProxyDetectionResult {
            val reasons = mutableListOf<String>()

            if (hasVpnTransport) {
                reasons.add("VPN 通道")
            }

            val activeProxy = selectedProxies.firstOrNull { it.type() != Proxy.Type.DIRECT }
            if (activeProxy != null) {
                val addr = activeProxy.address() as? InetSocketAddress
                val label = if (addr != null) {
                    "${activeProxy.type().name} ${addr.hostString}:${addr.port}"
                } else {
                    activeProxy.type().name
                }
                reasons.add("系统代理 ($label)")
            } else if (!systemDefaultProxyHost.isNullOrBlank()) {
                reasons.add("Wi-Fi 代理 (${systemDefaultProxyHost.trim()})")
            }

            val jvmHost = sequenceOf(httpsProxyHost, httpProxyHost, socksProxyHost)
                .mapNotNull { it?.trim()?.takeIf { value -> value.isNotEmpty() } }
                .firstOrNull()
            if (jvmHost != null && activeProxy == null && systemDefaultProxyHost.isNullOrBlank()) {
                reasons.add("环境变量代理 ($jvmHost)")
            }

            return if (reasons.isNotEmpty()) {
                ProxyDetectionResult(
                    hasProxyOrVpn = true,
                    detail = "已检测到 ${reasons.joinToString(" + ")}",
                )
            } else {
                ProxyDetectionResult(
                    hasProxyOrVpn = false,
                    detail = "未检测到代理或 VPN",
                )
            }
        }
    }
}
