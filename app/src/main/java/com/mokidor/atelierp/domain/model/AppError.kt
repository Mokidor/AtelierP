package com.mokidor.atelierp.domain.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

sealed class AppError(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause) {

    class NetworkUnavailable(
        userMessage: String = DEFAULT_NETWORK_MESSAGE,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class Timeout(
        userMessage: String = DEFAULT_TIMEOUT_MESSAGE,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class Unauthorized401(
        val rawBody: String? = null,
        userMessage: String = DEFAULT_401_MESSAGE,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class Forbidden403(
        val rawBody: String? = null,
        userMessage: String = DEFAULT_403_MESSAGE,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class ComfyNodeErrors400(
        val summary: String,
        val nodeErrors: List<String> = emptyList(),
        val rawBody: String? = null,
        userMessage: String = summary,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class BadGateway502(
        val statusCode: Int = 502,
        val rawBody: String? = null,
        userMessage: String = DEFAULT_502_MESSAGE,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class HttpError(
        val statusCode: Int,
        val rawBody: String? = null,
        userMessage: String,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class InvalidWorkflowJson(
        val details: String = "",
        userMessage: String = if (details.isBlank()) {
            "工作流 JSON 格式无效，请检查语法与占位符配置。"
        } else {
            "工作流 JSON 格式无效：$details"
        },
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class UiWorkflowFormatError(
        userMessage: String = DEFAULT_UI_WORKFLOW_MESSAGE,
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class ParseError(
        val details: String = "",
        userMessage: String = if (details.isBlank()) {
            "数据解析失败，响应内容格式不符合预期。"
        } else {
            "数据解析失败：$details"
        },
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    class Unknown(
        userMessage: String = "发生未知错误，请稍后重试。",
        cause: Throwable? = null,
    ) : AppError(userMessage, cause)

    companion object {
        const val DEFAULT_NETWORK_MESSAGE =
            "无法连接到服务器：请检查网络连接、服务地址（协议与端口）以及后端是否在线。"
        const val DEFAULT_TIMEOUT_MESSAGE =
            "请求超时：服务器响应过慢或网络不稳定，请稍后重试。"
        const val DEFAULT_401_MESSAGE =
            "身份验证失败（HTTP 401）：请检查鉴权方式、Token、用户名密码或 API Key 是否正确。"
        const val DEFAULT_403_MESSAGE =
            "拒绝访问（HTTP 403）：当前凭证权限不足，或触发了服务端/网关访问限制，请检查鉴权配置。"
        const val DEFAULT_502_MESSAGE =
            "上游网关不可用（HTTP 502）：ComfyUI 后端可能正在启动、已休眠或反向代理隧道已断开，请稍后重试。"
        const val DEFAULT_UI_WORKFLOW_MESSAGE =
            "检测到 ComfyUI 界面工作流格式（包含 nodes / links），无法直接提交到 /api/prompt。" +
                "请在 ComfyUI 设置中开启 Dev Mode，选择「Save (API Format)」导出 API 格式 JSON 后再导入。"
    }
}

object UserErrorMapper {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun fromHttpStatus(statusCode: Int, responseBody: String? = null): AppError {
        val trimmedBody = responseBody?.trim().orEmpty()
        return when (statusCode) {
            400 -> parseBadRequest400(trimmedBody)
            401 -> {
                val hint = extractBriefErrorMessage(trimmedBody)
                val msg = if (hint.isNotBlank()) {
                    "${AppError.DEFAULT_401_MESSAGE}（$hint）"
                } else {
                    AppError.DEFAULT_401_MESSAGE
                }
                AppError.Unauthorized401(rawBody = responseBody, userMessage = msg)
            }
            403 -> {
                val hint = extractBriefErrorMessage(trimmedBody)
                val msg = if (hint.isNotBlank()) {
                    "${AppError.DEFAULT_403_MESSAGE}（$hint）"
                } else {
                    AppError.DEFAULT_403_MESSAGE
                }
                AppError.Forbidden403(rawBody = responseBody, userMessage = msg)
            }
            404 -> {
                val hint = extractBriefErrorMessage(trimmedBody)
                val msg = buildString {
                    append("接口不存在（HTTP 404）：请确认服务器地址路径正确，或服务端已安装对应扩展。")
                    if (hint.isNotBlank()) append("（$hint）")
                }
                AppError.HttpError(statusCode = 404, rawBody = responseBody, userMessage = msg)
            }
            408, 504 -> {
                val msg = "请求超时（HTTP $statusCode）：上游服务器响应超时，请稍后重试。"
                AppError.Timeout(userMessage = msg)
            }
            429 -> {
                val msg = "请求过于频繁（HTTP 429）：已触发限流，请稍候片刻再试。"
                AppError.HttpError(statusCode = 429, rawBody = responseBody, userMessage = msg)
            }
            502, 503 -> {
                val msg = if (statusCode == 503) {
                    "服务暂不可用（HTTP 503）：上游节点可能过载或正在重启，请稍后重试。"
                } else {
                    AppError.DEFAULT_502_MESSAGE
                }
                AppError.BadGateway502(statusCode = statusCode, rawBody = responseBody, userMessage = msg)
            }
            else -> {
                val hint = extractBriefErrorMessage(trimmedBody)
                val msg = if (hint.isNotBlank()) {
                    "服务器返回错误（HTTP $statusCode）：$hint"
                } else {
                    "服务器返回错误（HTTP $statusCode），请检查服务端日志后重试。"
                }
                AppError.HttpError(statusCode = statusCode, rawBody = responseBody, userMessage = msg)
            }
        }
    }

    fun fromThrowable(throwable: Throwable): AppError {
        if (throwable is AppError) return throwable

        val root = unwrapCause(throwable)
        if (root is AppError) return root

        return when (root) {
            is SocketTimeoutException, is TimeoutException -> {
                AppError.Timeout(cause = throwable)
            }
            is UnknownHostException -> {
                AppError.NetworkUnavailable(
                    userMessage = "无法解析服务器域名，请检查网络连接与服务器地址是否正确。",
                    cause = throwable,
                )
            }
            is ConnectException, is NoRouteToHostException -> {
                AppError.NetworkUnavailable(
                    userMessage = "连接被拒绝或无法到达主机：请确认 ComfyUI 服务已启动且端口可访问。",
                    cause = throwable,
                )
            }
            is SSLException -> {
                AppError.NetworkUnavailable(
                    userMessage = "SSL/TLS 安全握手失败：请检查服务器 HTTPS 证书或协议配置。",
                    cause = throwable,
                )
            }
            is SerializationException -> {
                AppError.ParseError(
                    details = root.message.orEmpty().take(160),
                    cause = throwable,
                )
            }
            is IOException -> {
                val lower = root.message.orEmpty().lowercase()
                if (lower.contains("timeout") || lower.contains("timed out")) {
                    AppError.Timeout(cause = throwable)
                } else {
                    AppError.NetworkUnavailable(cause = throwable)
                }
            }
            else -> {
                val detail = root.message?.trim().orEmpty()
                val msg = if (detail.isNotBlank()) {
                    "操作失败：${detail.take(200)}"
                } else {
                    "发生未知错误，请稍后重试。"
                }
                AppError.Unknown(userMessage = msg, cause = throwable)
            }
        }
    }

    fun toUserMessage(error: AppError): String = error.userMessage

    fun toUserMessage(throwable: Throwable): String = fromThrowable(throwable).userMessage

    fun formatHttpError(statusCode: Int, responseBody: String? = null): String =
        fromHttpStatus(statusCode, responseBody).userMessage

    private fun parseBadRequest400(trimmedBody: String): AppError {
        if (trimmedBody.isBlank()) {
            return AppError.ComfyNodeErrors400(
                summary = "请求参数无效（HTTP 400）：服务端拒绝了本次提交，请检查模型名称与工作流参数。",
                rawBody = trimmedBody,
            )
        }

        val parsedObj = runCatching {
            lenientJson.parseToJsonElement(trimmedBody) as? JsonObject
        }.getOrNull()

        if (parsedObj == null) {
            val snippet = sanitizeSnippet(trimmedBody)
            return AppError.ComfyNodeErrors400(
                summary = "请求参数无效（HTTP 400）：$snippet",
                rawBody = trimmedBody,
            )
        }

        val topErrorSummary = extractComfyTopError(parsedObj["error"])
        val nodeErrorLines = extractComfyNodeErrors(parsedObj["node_errors"])

        if (topErrorSummary.isNotBlank() || nodeErrorLines.isNotEmpty()) {
            val message = buildString {
                append("工作流校验失败（HTTP 400）")
                if (topErrorSummary.isNotBlank()) {
                    append("：")
                    append(topErrorSummary)
                }
                if (nodeErrorLines.isNotEmpty()) {
                    append("\n节点错误：\n")
                    nodeErrorLines.forEachIndexed { idx, line ->
                        if (idx > 0) append("\n")
                        append("• ")
                        append(line)
                    }
                }
            }
            return AppError.ComfyNodeErrors400(
                summary = message,
                nodeErrors = nodeErrorLines,
                rawBody = trimmedBody,
                userMessage = message,
            )
        }

        val fallbackMessage = extractBriefErrorMessage(trimmedBody)
        val summary = if (fallbackMessage.isNotBlank()) {
            "请求参数无效（HTTP 400）：$fallbackMessage"
        } else {
            "请求参数无效（HTTP 400）：请检查提交的参数与模型配置。"
        }
        return AppError.ComfyNodeErrors400(
            summary = summary,
            rawBody = trimmedBody,
            userMessage = summary,
        )
    }

    private fun extractComfyTopError(element: JsonElement?): String {
        if (element == null) return ""
        return when (element) {
            is JsonPrimitive -> element.contentOrNull?.trim().orEmpty()
            is JsonObject -> {
                val message = element["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val details = element["details"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val type = element["type"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                listOf(message, details)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" - ")
                    .ifBlank { type }
            }
            else -> ""
        }
    }

    private fun extractComfyNodeErrors(element: JsonElement?): List<String> {
        val nodeErrorsObj = element as? JsonObject ?: return emptyList()
        val lines = mutableListOf<String>()

        for ((nodeId, rawNodeEntry) in nodeErrorsObj) {
            val nodeObj = rawNodeEntry as? JsonObject ?: continue
            val classType = nodeObj["class_type"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val header = if (classType.isNotBlank()) "节点 #$nodeId ($classType)" else "节点 #$nodeId"

            val errorsArr = nodeObj["errors"] as? JsonArray
            if (errorsArr.isNullOrEmpty()) {
                lines.add("$header：参数校验未通过")
                continue
            }

            for (errElem in errorsArr) {
                val errObj = errElem as? JsonObject
                if (errObj == null) {
                    val raw = (errElem as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    if (raw.isNotBlank()) lines.add("$header：$raw")
                    continue
                }
                val errMsg = errObj["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val errDetails = errObj["details"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val inputName = (errObj["extra_info"] as? JsonObject)
                    ?.get("input_name")
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.trim()
                    .orEmpty()

                val detailPart = buildString {
                    if (inputName.isNotBlank() && !errDetails.contains(inputName)) {
                        append("[$inputName] ")
                    }
                    when {
                        errMsg.isNotBlank() && errDetails.isNotBlank() -> append("$errMsg — $errDetails")
                        errDetails.isNotBlank() -> append(errDetails)
                        errMsg.isNotBlank() -> append(errMsg)
                        else -> append("参数不合法")
                    }
                }
                lines.add("$header：$detailPart")
            }
        }
        return lines
    }

    private fun extractBriefErrorMessage(trimmedBody: String): String {
        if (trimmedBody.isBlank()) return ""
        val parsed = runCatching { lenientJson.parseToJsonElement(trimmedBody) }.getOrNull()
        if (parsed is JsonObject) {
            val direct = listOf("message", "detail", "error", "msg")
                .firstNotNullOfOrNull { key ->
                    val el = parsed[key]
                    when (el) {
                        is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                        is JsonObject -> extractComfyTopError(el).takeIf { it.isNotBlank() }
                        else -> null
                    }
                }
            if (!direct.isNullOrBlank()) return sanitizeSnippet(direct)
        }
        if (trimmedBody.startsWith("<") && trimmedBody.contains("<html", ignoreCase = true)) {
            return ""
        }
        return sanitizeSnippet(trimmedBody)
    }

    private fun sanitizeSnippet(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim().take(180)

    private fun unwrapCause(throwable: Throwable): Throwable {
        var current = throwable
        var depth = 0
        while (current.cause != null && current.cause !== current && depth < 8) {
            if (current is AppError ||
                current is SocketTimeoutException ||
                current is TimeoutException ||
                current is UnknownHostException ||
                current is ConnectException ||
                current is NoRouteToHostException ||
                current is SSLException ||
                current is SerializationException
            ) {
                return current
            }
            current = current.cause!!
            depth++
        }
        return current
    }
}
