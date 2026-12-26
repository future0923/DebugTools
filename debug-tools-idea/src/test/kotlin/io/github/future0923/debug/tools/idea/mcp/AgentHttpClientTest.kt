package io.github.future0923.debug.tools.idea.mcp

import com.sun.net.httpserver.HttpServer
import io.github.future0923.debug.tools.idea.mcp.core.AgentHttpClient
import io.github.future0923.debug.tools.idea.mcp.core.AgentHttpException
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URI

/** 使用本地 HTTP 服务验证传输协议、响应边界和 agent 错误码保留。 */
class AgentHttpClientTest {
    @Test fun `post keeps top level key array and rejects oversized response`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var body = ""
        server.createContext("/config") { exchange ->
            body = exchange.requestBody.bufferedReader().readText()
            val bytes = """{"server.port":8080}""".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val uri = URI("http://127.0.0.1:${server.address.port}/config")
            val result = AgentHttpClient.request(uri, listOf("server.port"), 1000)
            assertEquals("[\"server.port\"]", body)
            assertEquals(8080, result.objectBody()["server.port"])
            val error = assertThrows(AgentHttpException::class.java) { AgentHttpClient.request(uri, null, 1000, 4) }
            assertEquals("RESPONSE_TOO_LARGE", error.code)
        } finally { server.stop(0) }
    }
    @Test fun `expired result is preserved as a specific failure`() {
        val error = assertThrows(AgentHttpException::class.java) {
            AgentHttpClient.requireSuccess(AgentHttpClient.Response(410, """{"code":"RESULT_EXPIRED","message":"released"}"""))
        }
        assertEquals("RESULT_EXPIRED", error.code)
        assertEquals("released", error.message)
    }
}
