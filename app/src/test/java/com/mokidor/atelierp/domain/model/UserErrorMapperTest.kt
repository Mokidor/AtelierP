package com.mokidor.atelierp.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class UserErrorMapperTest {

    @Test
    fun `maps HTTP 401 and 403 to actionable Chinese messages`() {
        val err401 = UserErrorMapper.fromHttpStatus(401, """{"error":"Invalid API key"}""")
        assertTrue(err401 is AppError.Unauthorized401)
        assertTrue(err401.userMessage.contains("401"))
        assertTrue(err401.userMessage.contains("Invalid API key"))

        val err403 = UserErrorMapper.fromHttpStatus(403, "")
        assertTrue(err403 is AppError.Forbidden403)
        assertTrue(err403.userMessage.contains("403"))
        assertTrue(err403.userMessage.contains("拒绝访问"))
    }

    @Test
    fun `maps HTTP 400 with ComfyUI error and node_errors JSON cleanly`() {
        val comfy400Body = """
            {
              "error": {
                "type": "prompt_outputs_failed_validation",
                "message": "Prompt outputs failed validation",
                "details": ""
              },
              "node_errors": {
                "4": {
                  "class_type": "CheckpointLoaderSimple",
                  "errors": [
                    {
                      "type": "value_not_in_list",
                      "message": "Value not in list",
                      "details": "ckpt_name: 'missing.safetensors' not in list",
                      "extra_info": { "input_name": "ckpt_name" }
                    }
                  ]
                },
                "7": {
                  "class_type": "KSampler",
                  "errors": [
                    {
                      "type": "value_smaller_than_min",
                      "message": "Value smaller than min",
                      "details": "steps must be >= 1",
                      "extra_info": { "input_name": "steps" }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val err = UserErrorMapper.fromHttpStatus(400, comfy400Body)
        assertTrue(err is AppError.ComfyNodeErrors400)
        val nodeErr = err as AppError.ComfyNodeErrors400
        assertEquals(2, nodeErr.nodeErrors.size)
        assertTrue(nodeErr.userMessage.contains("工作流校验失败"))
        assertTrue(nodeErr.userMessage.contains("节点 #4 (CheckpointLoaderSimple)"))
        assertTrue(nodeErr.userMessage.contains("missing.safetensors"))
        assertTrue(nodeErr.userMessage.contains("节点 #7 (KSampler)"))
        assertTrue(nodeErr.userMessage.contains("steps"))
    }

    @Test
    fun `maps HTTP 502 and 503 to BadGateway502`() {
        val err502 = UserErrorMapper.fromHttpStatus(502, "<html><body>502 Bad Gateway</body></html>")
        assertTrue(err502 is AppError.BadGateway502)
        assertTrue(err502.userMessage.contains("502"))

        val err503 = UserErrorMapper.fromHttpStatus(503, "")
        assertTrue(err503 is AppError.BadGateway502)
        assertTrue(err503.userMessage.contains("503"))
    }

    @Test
    fun `maps network exceptions and preserves AppError subclasses`() {
        val timeout = UserErrorMapper.fromThrowable(SocketTimeoutException("Read timed out"))
        assertTrue(timeout is AppError.Timeout)
        assertTrue(timeout.userMessage.contains("超时"))

        val dns = UserErrorMapper.fromThrowable(UnknownHostException("example.invalid"))
        assertTrue(dns is AppError.NetworkUnavailable)
        assertTrue(dns.userMessage.contains("域名"))

        val refused = UserErrorMapper.fromThrowable(ConnectException("Connection refused"))
        assertTrue(refused is AppError.NetworkUnavailable)
        assertTrue(refused.userMessage.contains("连接被拒绝"))

        val uiErr = AppError.UiWorkflowFormatError()
        val mapped = UserErrorMapper.fromThrowable(uiErr)
        assertTrue(mapped is AppError.UiWorkflowFormatError)
        assertTrue(mapped.userMessage.contains("Save (API Format)"))
    }
}
