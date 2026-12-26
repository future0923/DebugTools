package io.github.future0923.debug.tools.idea.mcp

import com.sun.net.httpserver.HttpServer
import io.github.future0923.debug.tools.idea.mcp.core.AgentHttpException
import io.github.future0923.debug.tools.idea.mcp.core.McpHttpTransport
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProtocol
import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** 真实本地 HTTP 验证单次发送、响应截断、重定向和超时语义。 */
class McpHttpTransportTest {
    @Test fun `sends exact patch body once and bounds response without following redirects`() {
        val count=AtomicInteger()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/patch") { exchange ->
            count.incrementAndGet()
            assertEquals("PATCH",exchange.requestMethod)
            assertEquals("{\"a\":1}",exchange.requestBody.bufferedReader().readText())
            val bytes="x".repeat(10000).toByteArray()
            exchange.sendResponseHeaders(200,bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/redirect") { exchange ->
            exchange.responseHeaders.add("Location","/patch")
            exchange.sendResponseHeaders(302,-1); exchange.close()
        }
        server.start()
        try {
            val base="http://127.0.0.1:${server.address.port}"
            val response=McpHttpTransport.execute("$base/patch","PATCH",emptyMap(),"{\"a\":1}",5000,200)
            Files.createDirectories(Path.of("build/generated"))
            Files.writeString(Path.of("build/generated/http-response-contract.json"),DebugToolsMcpProtocol.success(response))
            assertEquals(200,response["httpStatus"]); assertEquals(true,response["truncated"]); assertEquals(200,response["receivedBytes"])
            val redirect=McpHttpTransport.execute("$base/redirect","GET",emptyMap(),null,5000,200)
            assertEquals(302,redirect["httpStatus"]); assertEquals(1,count.get())
        } finally { server.stop(0) }
    }
    @Test fun `connection failure has unknown outcome and never claims request was not executed`() {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val port=server.address.port
        server.start(); server.stop(0)
        val error=assertThrows(AgentHttpException::class.java) { McpHttpTransport.execute("http://127.0.0.1:$port/write","POST",emptyMap(),"x",1000,10) }
        assertEquals("HTTP_OUTCOME_UNKNOWN",error.code)
    }
}
