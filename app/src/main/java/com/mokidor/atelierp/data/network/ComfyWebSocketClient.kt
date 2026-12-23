package com.mokidor.atelierp.data.network

import com.mokidor.atelierp.domain.model.ComfyOutputImageRef
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ComfyWsEvent
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.UserErrorMapper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.atomic.AtomicBoolean

/**
 * WebSocket client for ComfyUI `/ws?clientId=<clientId>` real-time execution progress.
 *
 * Uses the same server authentication headers and browser User-Agent as HTTP requests.
 * Supports both `ws://` (for `http://`) and `wss://` (for `https://`) servers and cleanly
 * closes the socket when the downstream [Flow] is cancelled.
 */
class ComfyWebSocketClient(
    baseClient: OkHttpClient = AtelierHttpClientFactory.sharedBaseClient,
) {

    private val wsClient: OkHttpClient = AtelierHttpClientFactory.createWebSocketClient(baseClient)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun observeEvents(
        server: ComfyServerConfig,
        secret: ServerSecret?,
        clientId: String,
    ): Flow<ComfyWsEvent> = callbackFlow {
        val wsUrl = try {
            AtelierHttpClientFactory.buildWebSocketUrl(server.baseUrl, clientId)
        } catch (t: Throwable) {
            trySend(ComfyWsEvent.Disconnected(UserErrorMapper.toUserMessage(t)))
            close()
            return@callbackFlow
        }

        val request = AtelierHttpClientFactory
            .applyServerAuth(Request.Builder().url(wsUrl), server, secret)
            .build()

        val disconnectedSent = AtomicBoolean(false)

        fun emitDisconnectedOnce(reason: String?) {
            if (disconnectedSent.compareAndSet(false, true)) {
                trySend(ComfyWsEvent.Disconnected(reason))
            }
        }

        val webSocket = wsClient.newWebSocket(
            request = request,
            listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    trySend(ComfyWsEvent.Connected(clientId))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val event = parseWsMessage(text)
                    if (event != null) {
                        trySend(event)
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    // ComfyUI emits binary latent preview frames; safely ignore them.
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(NORMAL_CLOSURE_STATUS, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    emitDisconnectedOnce(reason.takeIf { it.isNotBlank() })
                    close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val friendlyReason = if (response != null && response.code >= 400) {
                        UserErrorMapper.formatHttpError(response.code)
                    } else {
                        UserErrorMapper.toUserMessage(t)
                    }
                    emitDisconnectedOnce(friendlyReason)
                    close()
                }
            },
        )

        awaitClose {
            disconnectedSent.set(true)
            runCatching { webSocket.close(NORMAL_CLOSURE_STATUS, "Client closed") }
            runCatching { webSocket.cancel() }
        }
    }

    internal fun parseWsMessage(text: String): ComfyWsEvent? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val type = root.stringField("type")
        val data = root["data"] as? JsonObject ?: JsonObject(emptyMap())

        return when (type) {
            "status" -> {
                val statusObj = data["status"] as? JsonObject
                val execInfo = statusObj?.get("exec_info") as? JsonObject
                val queueRemaining = execInfo?.intField("queue_remaining") ?: 0
                ComfyWsEvent.Status(queueRemaining = queueRemaining)
            }

            "execution_start" -> {
                ComfyWsEvent.ExecutionStart(promptId = data.stringField("prompt_id"))
            }

            "executing" -> {
                val rawNode = data["node"]
                val nodeId = if (rawNode == null || rawNode is JsonNull) {
                    null
                } else {
                    (rawNode as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                }
                ComfyWsEvent.Executing(
                    promptId = data.stringField("prompt_id"),
                    nodeId = nodeId,
                )
            }

            "progress" -> {
                val value = data.intField("value") ?: 0
                val max = data.intField("max") ?: 0
                ComfyWsEvent.Progress(
                    promptId = data.stringField("prompt_id"),
                    nodeId = data.stringField("node"),
                    value = value,
                    max = max,
                )
            }

            "progress_state" -> parseProgressStateEvent(data)

            "executed" -> {
                val outputObj = data["output"] as? JsonObject
                val imagesArr = outputObj?.get("images") as? JsonArray
                val images = imagesArr?.mapNotNull { elem ->
                    val imgObj = elem as? JsonObject ?: return@mapNotNull null
                    val filename = imgObj.stringField("filename")
                    if (filename.isBlank()) return@mapNotNull null
                    ComfyOutputImageRef(
                        filename = filename,
                        subfolder = imgObj.stringField("subfolder"),
                        type = imgObj.stringField("type").ifBlank { "output" },
                    )
                }.orEmpty()

                ComfyWsEvent.Executed(
                    promptId = data.stringField("prompt_id"),
                    nodeId = data.stringField("node"),
                    images = images,
                )
            }

            "execution_success" -> {
                ComfyWsEvent.ExecutionSuccess(promptId = data.stringField("prompt_id"))
            }

            "execution_interrupted" -> {
                ComfyWsEvent.ExecutionInterrupted(promptId = data.stringField("prompt_id"))
            }

            "execution_error" -> {
                ComfyWsEvent.ExecutionError(
                    promptId = data.stringField("prompt_id"),
                    nodeId = data.stringField("node_id"),
                    nodeType = data.stringField("node_type"),
                    exceptionMessage = data.stringField("exception_message")
                        .ifBlank { data.stringField("message") },
                )
            }

            else -> null
        }
    }

    private fun parseProgressStateEvent(data: JsonObject): ComfyWsEvent.Progress? {
        val promptId = data.stringField("prompt_id")
        val nodesObj = data["nodes"] as? JsonObject ?: return null

        var runningEntry: Pair<String, JsonObject>? = null
        var fallbackEntry: Pair<String, JsonObject>? = null

        for ((nodeId, elem) in nodesObj) {
            val nodeObj = elem as? JsonObject ?: continue
            val max = nodeObj.intField("max") ?: 0
            if (max <= 0) continue
            val state = nodeObj.stringField("state")
            if (state.equals("running", ignoreCase = true)) {
                runningEntry = nodeId to nodeObj
                break
            }
            if (fallbackEntry == null) {
                fallbackEntry = nodeId to nodeObj
            }
        }

        val chosen = runningEntry ?: fallbackEntry ?: return null
        val (nodeId, nodeObj) = chosen
        return ComfyWsEvent.Progress(
            promptId = promptId,
            nodeId = nodeObj.stringField("display_node_id").ifBlank { nodeId },
            value = nodeObj.intField("value") ?: 0,
            max = nodeObj.intField("max") ?: 0,
        )
    }

    private fun JsonObject.stringField(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.intField(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
            ?: (this[key] as? JsonPrimitive)?.doubleOrNull?.toInt()
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()

    companion object {
        private const val NORMAL_CLOSURE_STATUS = 1000
    }
}
