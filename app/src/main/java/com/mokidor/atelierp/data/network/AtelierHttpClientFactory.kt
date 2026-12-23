package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ServerSecret
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Shared OkHttp client factory and authentication header helpers.
 *
 * Security invariants:
 * - Zero hardcoded domains, URLs, or API keys.
 * - Never logs `Authorization`, `X-API-Key`, Basic credentials, or custom auth headers.
 * - Applies mobile Chrome User-Agent and browser-compatible Accept headers to avoid WAF 403 blocks.
 */
object AtelierHttpClientFactory {

    const val BROWSER_USER_AGENT: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    const val DEFAULT_ACCEPT_HEADER: String = "application/json, text/plain, */*"
    const val DEFAULT_ACCEPT_LANGUAGE: String = "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7"

    private const val CONNECT_TIMEOUT_SECONDS = 20L
    private const val STANDARD_IO_TIMEOUT_SECONDS = 60L
    private const val LONG_RUNNING_IO_TIMEOUT_SECONDS = 180L
    private const val PROBE_CONNECT_TIMEOUT_SECONDS = 8L
    private const val PROBE_IO_TIMEOUT_SECONDS = 10L
    private const val WS_WRITE_TIMEOUT_SECONDS = 30L
    private const val WS_PING_INTERVAL_SECONDS = 30L

    /**
     * Interceptor adding browser-like `User-Agent`, `Accept`, and `Accept-Language` headers
     * when not already explicitly specified by a request.
     */
    val browserHeadersInterceptor: Interceptor = Interceptor { chain ->
        val original = chain.request()
        val builder = original.newBuilder()
        if (original.header("User-Agent") == null) {
            builder.header("User-Agent", BROWSER_USER_AGENT)
        }
        if (original.header("Accept") == null) {
            builder.header("Accept", DEFAULT_ACCEPT_HEADER)
        }
        if (original.header("Accept-Language") == null) {
            builder.header("Accept-Language", DEFAULT_ACCEPT_LANGUAGE)
        }
        chain.proceed(builder.build())
    }

    /**
     * Lazily initialized shared base OkHttpClient for application-wide connection pool reuse
     * (including Coil 3 image loading).
     */
    val sharedBaseClient: OkHttpClient by lazy { createBaseClient() }

    /**
     * Creates a standard API OkHttpClient (connect 20s, read 60s, write 60s).
     */
    fun createBaseClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(STANDARD_IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(STANDARD_IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(browserHeadersInterceptor)
            .build()

    /**
     * Derives a long-running OkHttpClient (180s read/write) for large image/workflow uploads & downloads.
     */
    fun createLongRunningClient(baseClient: OkHttpClient = sharedBaseClient): OkHttpClient =
        baseClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(LONG_RUNNING_IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(LONG_RUNNING_IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

    /**
     * Derives a short-timeout OkHttpClient for non-fatal server capability probes.
     */
    fun createProbeClient(baseClient: OkHttpClient = sharedBaseClient): OkHttpClient =
        baseClient.newBuilder()
            .connectTimeout(PROBE_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(PROBE_IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(PROBE_IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

    /**
     * Derives a WebSocket OkHttpClient with unlimited read timeout and 30s keep-alive pings.
     */
    fun createWebSocketClient(baseClient: OkHttpClient = sharedBaseClient): OkHttpClient =
        baseClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0L, TimeUnit.SECONDS)
            .writeTimeout(WS_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .pingInterval(WS_PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
            .build()

    /**
     * Validates a custom HTTP header name as RFC-safe ASCII token without echoing untrusted values.
     */
    fun validateHeaderNameOrThrow(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty() || !isSafeHeaderToken(trimmed)) {
            throw AppError.Unknown(
                "自定义认证头名称包含非法字符，请仅使用标准 ASCII 字符（如 X-API-Key）。",
            )
        }
        return trimmed
    }

    /**
     * Validates an HTTP authentication header value as printable ASCII (`0x20..0x7E` or `\t`)
     * before passing it to OkHttp so invalid characters (e.g. `\u200B` zero-width space or
     * full-width characters) fail with a redacted Chinese error that NEVER exposes the secret.
     */
    fun validateHeaderValueOrThrow(headerLabel: String, rawValue: String): String {
        val cleaned = sanitizeHeaderValue(rawValue).trim()
        if (!isPrintableAsciiHeaderValue(cleaned)) {
            throw AppError.Unknown(
                "认证头「$headerLabel」包含非法字符（如不可见空格或全角字符），请重新检查并粘贴纯 ASCII 密钥",
            )
        }
        return cleaned
    }

    /**
     * Applies authentication headers to a ComfyUI server request for all 5 [AuthType] modes.
     * Never logs or echoes secret values in errors.
     */
    fun applyServerAuth(
        requestBuilder: Request.Builder,
        server: ComfyServerConfig,
        secret: ServerSecret?,
    ): Request.Builder {
        when (server.authType) {
            AuthType.NONE -> Unit

            AuthType.BEARER -> {
                val rawToken = secret?.token?.trim().orEmpty()
                if (rawToken.isNotEmpty()) {
                    val safeToken = validateHeaderValueOrThrow("Authorization", rawToken)
                    requestBuilder.header("Authorization", "Bearer $safeToken")
                }
            }

            AuthType.X_API_KEY -> {
                val rawToken = secret?.token?.trim().orEmpty()
                if (rawToken.isNotEmpty()) {
                    val safeToken = validateHeaderValueOrThrow("X-API-Key", rawToken)
                    requestBuilder.header("X-API-Key", safeToken)
                }
            }

            AuthType.BASIC -> {
                if (secret != null && (secret.username.isNotBlank() || secret.password.isNotBlank())) {
                    val credential = Credentials.basic(
                        username = secret.username,
                        password = secret.password,
                        charset = StandardCharsets.UTF_8,
                    )
                    requestBuilder.header("Authorization", credential)
                }
            }

            AuthType.CUSTOM_HEADER -> {
                val rawHeaderName = server.customHeaderName.trim()
                    .ifBlank { secret?.headerName?.trim().orEmpty() }
                val rawHeaderValue = secret?.headerValue?.trim().orEmpty()
                    .ifBlank { secret?.token?.trim().orEmpty() }
                if (rawHeaderName.isNotEmpty() && rawHeaderValue.isNotEmpty()) {
                    val safeName = validateHeaderNameOrThrow(rawHeaderName)
                    val safeValue = validateHeaderValueOrThrow(safeName, rawHeaderValue)
                    requestBuilder.header(safeName, safeValue)
                }
            }
        }
        return requestBuilder
    }

    /**
     * Applies optional Bearer API key authentication to a discovery site request.
     * Never logs or echoes the API key.
     */
    fun applyDiscoveryAuth(
        requestBuilder: Request.Builder,
        apiKey: String?,
    ): Request.Builder {
        val rawKey = apiKey?.trim().orEmpty()
        if (rawKey.isNotEmpty()) {
            val safeKey = validateHeaderValueOrThrow("Authorization", rawKey)
            requestBuilder.header("Authorization", "Bearer $safeKey")
        }
        return requestBuilder
    }

    /**
     * Validates and normalizes an HTTP/HTTPS server base URL (trims whitespace & trailing slashes).
     */
    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            throw AppError.NetworkUnavailable("服务器地址为空，请先配置有效的 HTTP/HTTPS 地址。")
        }
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw AppError.NetworkUnavailable("服务器地址格式无效：请以 http:// 或 https:// 开头。")
        }
        if (trimmed.toHttpUrlOrNull() == null) {
            throw AppError.NetworkUnavailable("服务器地址格式无效，请检查域名、IP 与端口号。")
        }
        return trimmed
    }

    /**
     * Converts an HTTP/HTTPS ComfyUI server base URL into a `ws://` or `wss://` WebSocket endpoint
     * with encoded `clientId` query parameter.
     */
    fun buildWebSocketUrl(baseUrl: String, clientId: String): String {
        val normalized = normalizeBaseUrl(baseUrl)
        val wsBase = when {
            normalized.startsWith("https://", ignoreCase = true) ->
                "wss://" + normalized.substring("https://".length)
            normalized.startsWith("http://", ignoreCase = true) ->
                "ws://" + normalized.substring("http://".length)
            else -> throw AppError.NetworkUnavailable("不支持的 WebSocket 协议，请使用 http:// 或 https:// 地址。")
        }
        val encodedClientId = URLEncoder.encode(clientId, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        return "$wsBase/ws?clientId=$encodedClientId"
    }

    /**
     * Checks whether [targetUrl] shares the same scheme, host, and port as [siteBaseUrl]
     * so optional Bearer tokens are never sent to unrelated third-party hosts.
     */
    internal fun isSameOrigin(siteBaseUrl: String, targetUrl: String): Boolean {
        val base = siteBaseUrl.trim().toHttpUrlOrNull() ?: return false
        val target = targetUrl.trim().toHttpUrlOrNull() ?: return false
        return base.scheme.equals(target.scheme, ignoreCase = true) &&
            base.host.equals(target.host, ignoreCase = true) &&
            base.port == target.port
    }

    private fun isSafeHeaderToken(name: String): Boolean =
        name.all { ch -> ch in '!'..'~' && ch != ':' }

    private fun isPrintableAsciiHeaderValue(value: String): Boolean =
        value.all { ch -> ch == '\t' || ch in '\u0020'..'\u007E' }

    private fun sanitizeHeaderValue(value: String): String =
        value.replace("\r", "").replace("\n", "")
}

/**
 * Suspends on an OkHttp [Call], cancelling the underlying HTTP call immediately if the
 * coroutine is cancelled.
 */
internal suspend fun Call.awaitResponse(): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation {
            runCatching { cancel() }
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }
