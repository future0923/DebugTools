package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.sun.net.httpserver.HttpServer
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 校验 Controller HTTP 请求会真实发出，并保留响应状态、响应头和响应体。
 */
class ControllerHttpRequestSenderTest : BasePlatformTestCase() {

    fun testSendsPostRequestAndReturnsResponse() {
        val received = arrayOfNulls<ReceivedRequest>(1)
        val latch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/orders") { exchange ->
            received[0] = ReceivedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.toString(),
                traceId = exchange.requestHeaders.getFirst("X-Trace-Id"),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.bufferedReader().readText(),
            )
            val response = """{"ok":true}"""
            exchange.responseHeaders.add("X-Result", "created")
            exchange.sendResponseHeaders(201, response.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(response.toByteArray()) }
            latch.countDown()
        }
        server.start()
        try {
            val response = ControllerHttpRequestSender().send(
                ControllerHttpRequest(
                    method = HttpMethod.POST,
                    url = "http://127.0.0.1:${server.address.port}/api/orders?dryRun=true",
                    pathWithQuery = "/api/orders?dryRun=true",
                    headers = mapOf(
                        "X-Trace-Id" to "trace-1",
                        "Content-Type" to "application/json; charset=UTF-8",
                    ),
                    body = """{"skuId":"A-001"}""",
                )
            )

            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("POST", received[0]?.method)
            assertEquals("/api/orders?dryRun=true", received[0]?.path)
            assertEquals("trace-1", received[0]?.traceId)
            assertTrue(received[0]?.contentType?.startsWith("application/json") == true)
            assertEquals("""{"skuId":"A-001"}""", received[0]?.body)
            assertEquals(201, response.statusCode)
            assertEquals("""{"ok":true}""", response.body)
            assertEquals(listOf("created"), response.headers.headerValues("X-Result"))
            assertNull(response.errorMessage)
            assertTrue(response.durationMillis >= 0)
        } finally {
            server.stop(0)
        }
    }

    fun testReturnsErrorResponseWhenRequestFails() {
        val response = ControllerHttpRequestSender(timeoutMillis = 100).send(
            ControllerHttpRequest(
                method = HttpMethod.GET,
                url = "http://127.0.0.1:1/missing",
                pathWithQuery = "/missing",
                headers = emptyMap(),
                body = "",
            )
        )

        assertNull(response.statusCode)
        assertTrue(response.errorMessage.orEmpty().isNotBlank())
        assertTrue(response.durationMillis >= 0)
    }

    fun testDoesNotAddJsonContentTypeWhenBodyContentTypeAlreadyExists() {
        val received = arrayOfNulls<ReceivedRequest>(1)
        val latch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/orders") { exchange ->
            received[0] = ReceivedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.toString(),
                traceId = exchange.requestHeaders.getFirst("X-Trace-Id"),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.bufferedReader().readText(),
            )
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.close()
            latch.countDown()
        }
        server.start()
        try {
            ControllerHttpRequestSender().send(
                ControllerHttpRequest(
                    method = HttpMethod.POST,
                    url = "http://127.0.0.1:${server.address.port}/api/orders",
                    pathWithQuery = "/api/orders",
                    headers = mapOf("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8"),
                    body = "name=debug",
                )
            )

            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("application/x-www-form-urlencoded; charset=UTF-8", received[0]?.contentType)
            assertEquals("name=debug", received[0]?.body)
        } finally {
            server.stop(0)
        }
    }

    fun testSendsBinaryFileBodyWithoutAddingJsonContentType() {
        val fileBytes = byteArrayOf(0, 1, 2, 3, 127, -128)
        val binaryFile = Files.createTempFile("debug-tools-http-binary", ".bin")
        Files.write(binaryFile, fileBytes)
        val received = arrayOfNulls<ReceivedBinaryRequest>(1)
        val latch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/upload") { exchange ->
            received[0] = ReceivedBinaryRequest(
                method = exchange.requestMethod,
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.readBytes(),
            )
            exchange.sendResponseHeaders(204, -1)
            exchange.responseBody.close()
            latch.countDown()
        }
        server.start()
        try {
            ControllerHttpRequestSender().send(
                ControllerHttpRequest(
                    method = HttpMethod.POST,
                    url = "http://127.0.0.1:${server.address.port}/api/upload",
                    pathWithQuery = "/api/upload",
                    headers = mapOf("Content-Type" to "application/octet-stream"),
                    body = "",
                    binaryFilePath = binaryFile.toString(),
                )
            )

            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("POST", received[0]?.method)
            assertEquals("application/octet-stream", received[0]?.contentType)
            assertTrue(fileBytes.contentEquals(received[0]?.body))
        } finally {
            server.stop(0)
            Files.deleteIfExists(binaryFile)
        }
    }

    fun testSendsMultipartFormDataFilePartAsRawBytes() {
        val fileBytes = byteArrayOf(0, 1, 2, 3, 127, -128)
        val binaryFile = Files.createTempFile("debug-tools-form-data-binary", ".bin")
        Files.write(binaryFile, fileBytes)
        val requestBody = ControllerHttpBody.formData(
            listOf(HttpFormDataItem(true, "upload", HttpFormDataValueType.FILE, binaryFile.toString()))
        )
        val received = arrayOfNulls<ReceivedBinaryRequest>(1)
        val latch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/upload") { exchange ->
            received[0] = ReceivedBinaryRequest(
                method = exchange.requestMethod,
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.readBytes(),
            )
            exchange.sendResponseHeaders(204, -1)
            exchange.responseBody.close()
            latch.countDown()
        }
        server.start()
        try {
            ControllerHttpRequestSender().send(
                ControllerHttpRequest(
                    method = HttpMethod.POST,
                    url = "http://127.0.0.1:${server.address.port}/api/upload",
                    pathWithQuery = "/api/upload",
                    headers = mapOf("Content-Type" to requestBody.contentType.orEmpty()),
                    body = requestBody.text,
                    bodyBytes = requestBody.bodyBytes,
                    formDataItems = requestBody.formDataItems,
                )
            )

            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("POST", received[0]?.method)
            assertTrue(received[0]?.contentType?.startsWith("multipart/form-data") == true)
            assertTrue(received[0]?.body?.containsSubsequence(fileBytes) == true)
        } finally {
            server.stop(0)
            Files.deleteIfExists(binaryFile)
        }
    }

    private fun ByteArray.containsSubsequence(expected: ByteArray): Boolean {
        return indices.any { start ->
            expected.indices.all { offset -> getOrNull(start + offset) == expected[offset] }
        }
    }

    private fun Map<String, List<String>>.headerValues(name: String): List<String>? {
        return entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    fun testSendsPutRequestBody() {
        val received = arrayOfNulls<ReceivedRequest>(1)
        val latch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/orders/1") { exchange ->
            received[0] = ReceivedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.toString(),
                traceId = exchange.requestHeaders.getFirst("X-Trace-Id"),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.bufferedReader().readText(),
            )
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.close()
            latch.countDown()
        }
        server.start()
        try {
            ControllerHttpRequestSender().send(
                ControllerHttpRequest(
                    method = HttpMethod.PUT,
                    url = "http://127.0.0.1:${server.address.port}/api/orders/1",
                    pathWithQuery = "/api/orders/1",
                    headers = mapOf("Content-Type" to "text/plain; charset=UTF-8"),
                    body = "status=paid",
                )
            )

            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("PUT", received[0]?.method)
            assertEquals("text/plain; charset=UTF-8", received[0]?.contentType)
            assertEquals("status=paid", received[0]?.body)
        } finally {
            server.stop(0)
        }
    }

    fun testPostWithoutBodyUsesHutoolDefaultFormContentType() {
        val received = arrayOfNulls<ReceivedRequest>(1)
        val latch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/empty") { exchange ->
            received[0] = ReceivedRequest(
                method = exchange.requestMethod,
                path = exchange.requestURI.toString(),
                traceId = exchange.requestHeaders.getFirst("X-Trace-Id"),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = exchange.requestBody.bufferedReader().readText(),
            )
            exchange.sendResponseHeaders(204, -1)
            exchange.responseBody.close()
            latch.countDown()
        }
        server.start()
        try {
            val response = ControllerHttpRequestSender().send(
                ControllerHttpRequest(
                    method = HttpMethod.POST,
                    url = "http://127.0.0.1:${server.address.port}/api/empty",
                    pathWithQuery = "/api/empty",
                    headers = emptyMap(),
                    body = "",
                )
            )

            assertNull(response.errorMessage)
            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals("POST", received[0]?.method)
            assertEquals("application/x-www-form-urlencoded", received[0]?.contentType)
            assertEquals("", received[0]?.body)
        } finally {
            server.stop(0)
        }
    }

    private data class ReceivedRequest(
        val method: String,
        val path: String,
        val traceId: String?,
        val contentType: String?,
        val body: String,
    )

    private data class ReceivedBinaryRequest(
        val method: String,
        val contentType: String?,
        val body: ByteArray,
    )
}
