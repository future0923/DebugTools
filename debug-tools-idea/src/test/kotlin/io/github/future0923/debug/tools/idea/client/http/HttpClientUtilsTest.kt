package io.github.future0923.debug.tools.idea.client.http

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * 校验 IDEA 侧 DebugTools HTTP 客户端和附着应用 agent 的轻量接口契约。
 */
class HttpClientUtilsTest : BasePlatformTestCase() {

    fun testSpringConfigPostsStringArrayAndParsesResponseMap() {
        var requestBody = ""
        val server = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/spring/config") { exchange ->
            requestBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val responseBody = """{"server.port":"3041","server.servlet.context-path":"/data-broker"}"""
            val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(200, responseBytes.size.toLong())
            exchange.responseBody.use { it.write(responseBytes) }
        }
        server.start()
        val connectionId = "spring-config-http-client"
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "SpringConfigClientApplication",
            pid = "3041",
            host = "127.0.0.1",
            port = 10001,
            httpPort = server.address.port,
            connectionId = connectionId,
        )
        try {
            val result = HttpClientUtils.springConfig(
                project,
                connectionId,
                arrayOf("server.port", "server.servlet.context-path"),
            )

            assertEquals("""["server.port","server.servlet.context-path"]""", requestBody)
            assertEquals("3041", result["server.port"])
            assertEquals("/data-broker", result["server.servlet.context-path"])
        } finally {
            projectState.closeConnection(connectionId)
            server.stop(0)
            executor.shutdownNow()
        }
    }

    fun testSpringConfigConvertsJsonNullToKotlinNull() {
        val server = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/spring/config") { exchange ->
            val responseBody = """{"server.port":null}"""
            val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json; charset=UTF-8")
            exchange.sendResponseHeaders(200, responseBytes.size.toLong())
            exchange.responseBody.use { it.write(responseBytes) }
        }
        server.start()
        val connectionId = "spring-config-http-client-null"
        val projectState = ProjectState.getInstance(project)
        projectState.connectApplication(
            applicationName = "SpringConfigClientNullApplication",
            pid = "3042",
            host = "127.0.0.1",
            port = 10002,
            httpPort = server.address.port,
            connectionId = connectionId,
        )
        try {
            val result = HttpClientUtils.springConfig(project, connectionId, arrayOf("server.port"))

            assertTrue(result.containsKey("server.port"))
            assertNull(result["server.port"])
        } finally {
            projectState.closeConnection(connectionId)
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
