package io.github.future0923.debug.tools.idea.mcp.core

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.net.HttpURLConnection
import java.net.URI
import java.nio.charset.StandardCharsets

/** MCP 的 agent HTTP 通道：限制响应体和等待时间，保留非 2xx 结构化状态。 */
internal object AgentHttpClient {
    data class Response(val status: Int, val body: String) {
        fun json(): Any? = if (body.isBlank()) null else DebugToolsJsonUtils.parse(body)
        fun objectBody(): Map<*, *> = if (body.isBlank()) emptyMap<Any, Any>() else DebugToolsJsonUtils.toBean(body, Map::class.java)
    }

    fun request(connection: ProjectState.ConnectionInfo, path: String, body: Any? = null, timeoutMillis: Int = 5000): Response {
        val port = connection.httpPort ?: throw AgentHttpException("HTTP_UNAVAILABLE", "Agent HTTP port is not configured")
        return request(URI("http", null, connection.host, port, path, null, null), body, timeoutMillis)
    }

    /** URL 由已选择连接构造；不跟随重定向，避免 agent 请求意外切换目标。 */
    internal fun request(uri: URI, body: Any?, timeoutMillis: Int, maxBytes: Int = 4 * 1024 * 1024): Response {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = timeoutMillis.coerceIn(1, 120_000)
        connection.readTimeout = connection.connectTimeout
        connection.instanceFollowRedirects = false
        try {
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(DebugToolsJsonUtils.toJsonStr(body).toByteArray(StandardCharsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val bytes = stream?.use { it.readNBytes(maxBytes + 1) } ?: byteArrayOf()
            if (bytes.size > maxBytes) throw AgentHttpException("RESPONSE_TOO_LARGE", "Agent response exceeds $maxBytes bytes")
            return Response(status, String(bytes, StandardCharsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    fun requireSuccess(response: Response): Any? {
        if (response.status !in 200..299) {
            val error = runCatching { response.objectBody() }.getOrDefault(emptyMap<Any, Any>())
            throw AgentHttpException(
                error["code"]?.toString() ?: if (response.status == 404) "CAPABILITY_UNAVAILABLE" else "AGENT_HTTP_ERROR",
                error["message"]?.toString() ?: "Agent HTTP returned ${response.status}", response.body,
            )
        }
        return response.json()
    }
}

/** 保持失败码与服务器返回详情，调用方无需解析错误文案。 */
internal class AgentHttpException(val code: String, message: String, val details: Any? = null) : RuntimeException(message)
