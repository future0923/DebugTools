package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import java.nio.file.NoSuchFileException
import java.nio.file.Files

/**
 * 校验 Controller 方法参数可转换为真实 HTTP 请求预览。
 */
class ControllerHttpRequestBuilderTest : BasePlatformTestCase() {

    fun testBuildsHttpRequestFromCommonSpringAnnotations() {
        val method = createControllerMethod(
            """
                @PostMapping("/orders/{id}")
                public OrderVO create(
                        @PathVariable("id") Long id,
                        @RequestParam("dryRun") Boolean dryRun,
                        @RequestHeader("X-Trace-Id") String traceId,
                        @RequestBody OrderRequest req) {
                    return null;
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(
                path = mapOf("id" to "1001"),
                query = mapOf("dryRun" to "true"),
                headers = mapOf("X-Trace-Id" to "trace-1"),
                body = ControllerHttpBody.json("""{"skuId":"A-001","count":2}"""),
            ),
            port = "8080",
            contextPath = "/capital",
        )

        assertNotNull(request)
        request!!
        assertEquals(HttpMethod.POST, request.method)
        assertEquals("/capital/orders/1001?dryRun=true", request.pathWithQuery)
        assertEquals("http://localhost:8080/capital/orders/1001?dryRun=true", request.url)
        assertEquals("http://localhost:8080/capital/orders/:id?dryRun=true", request.displayUrl)
        assertEquals(
            mapOf(
                "X-Trace-Id" to "trace-1",
                "Content-Type" to "application/json; charset=UTF-8",
            ),
            request.headers,
        )
        assertTrue(request.body.contains("\"skuId\""))
        assertTrue(request.body.contains("\"A-001\""))
        assertEquals("DebugTools", request.httpClientHeaders()["User-Agent"])
        assertEquals("*/*", request.httpClientHeaders()["Accept"])
        assertEquals("localhost:8080", request.actualRequestHeaders()["Host"])
        assertEquals(request.body.toByteArray(Charsets.UTF_8).size.toLong(), request.actualRequestHeaders()["Content-Length"]?.toLong())
    }

    fun testRequestMappingWithoutMethodDefaultsToPost() {
        val method = createControllerMethod(
            """
                @RequestMapping("/reports/{id}")
                public String report(@PathVariable Long id) {
                    return "";
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(path = mapOf("id" to "7")),
            port = "9090",
            contextPath = "",
        )

        assertNotNull(request)
        request!!
        assertEquals(HttpMethod.POST, request.method)
        assertEquals("http://localhost:9090/reports/7", request.url)
    }

    fun testBuildsRequestWithCustomSchemeAndHost() {
        val method = createControllerMethod(
            """
                @GetMapping("/reports/{id}")
                public String report(@PathVariable Long id) {
                    return "";
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(path = mapOf("id" to "7")),
            scheme = "https",
            host = "debug.example.com",
            port = "9443",
            contextPath = "",
        )

        assertNotNull(request)
        request!!
        assertEquals("https://debug.example.com:9443/reports/7", request.url)
        assertEquals("https://debug.example.com:9443/reports/:id", request.displayUrl)
        assertEquals("debug.example.com:9443", request.actualRequestHeaders()["Host"])
    }

    fun testPathVariableWithRegexConstraintIsReplaced() {
        val method = createControllerMethod(
            """
                @GetMapping("/orders/{id:\\d+}")
                public String detail(@PathVariable("id") Long id) {
                    return "";
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(path = mapOf("id" to "42")),
            port = "8080",
            contextPath = "",
        )

        assertNotNull(request)
        request!!
        assertEquals("http://localhost:8080/orders/42", request.url)
        assertEquals("http://localhost:8080/orders/:id", request.displayUrl)
    }

    fun testNonControllerMethodReturnsNull() {
        val method = createControllerMethod(
            """
                public String plain(String id) {
                    return id;
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(query = mapOf("id" to "x")),
            port = "8080",
            contextPath = "",
        )

        assertNull(request)
    }

    fun testBuildsFormUrlencodedBodyAndContentType() {
        val method = createControllerMethod(
            """
                @PostMapping("/orders")
                public String create() {
                    return "";
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(
                body = ControllerHttpBody.urlencoded(mapOf("sku id" to "A 001", "count" to "2")),
            ),
            port = "8080",
            contextPath = "",
        )

        assertNotNull(request)
        request!!
        assertEquals("sku%20id=A%20001&count=2", request.body)
        assertEquals(
            "application/x-www-form-urlencoded; charset=UTF-8",
            request.headers["Content-Type"],
        )
    }

    fun testBuildsJsonTextAndXmlBodyContentTypes() {
        val method = createControllerMethod(
            """
                @PostMapping("/orders")
                public String create() {
                    return "";
                }
            """.trimIndent()
        )

        val jsonRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.json("""{"sku":"A-001"}""")),
            port = "8080",
            contextPath = "",
        )
        val textRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.text("plain body")),
            port = "8080",
            contextPath = "",
        )
        val xmlRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.xml("<order><sku>A-001</sku></order>")),
            port = "8080",
            contextPath = "",
        )

        assertEquals("application/json; charset=UTF-8", jsonRequest?.headers?.get("Content-Type"))
        assertEquals("text/plain; charset=UTF-8", textRequest?.headers?.get("Content-Type"))
        assertEquals("application/xml; charset=UTF-8", xmlRequest?.headers?.get("Content-Type"))
    }

    fun testHttpClientHeadersDoNotDefaultUnknownTextBodyToJson() {
        val request = ControllerHttpRequest(
            method = HttpMethod.POST,
            url = "http://localhost:8080/plain",
            pathWithQuery = "/plain",
            headers = emptyMap(),
            bodyMode = ControllerHttpBodyMode.TEXT,
            body = "plain body",
        )

        assertNull(request.httpClientHeaders()["Content-Type"])
    }

    fun testBuildsMultipartFormDataTextAndFileParts() {
        val file = Files.createTempFile("debug-tools-form-data", ".txt")
        Files.writeString(file, "file-content")
        val body = ControllerHttpBody.formData(
            listOf(
                HttpFormDataItem(true, "keyword", HttpFormDataValueType.TEXT, "hello"),
                HttpFormDataItem(true, "upload", HttpFormDataValueType.FILE, file.toString()),
                HttpFormDataItem(true, "missing", HttpFormDataValueType.FILE, ""),
                HttpFormDataItem(false, "disabled", HttpFormDataValueType.TEXT, "ignored"),
                HttpFormDataItem(true, "", HttpFormDataValueType.TEXT, "ignored"),
            )
        )

        val bodyBytes = body.toMultipartBodyBytes()
        val multipartText = bodyBytes.toString(Charsets.UTF_8)
        assertTrue(multipartText.contains("Content-Disposition: form-data; name=\"keyword\""))
        assertTrue(multipartText.contains("\r\n\r\nhello\r\n"))
        assertTrue(multipartText.contains("Content-Disposition: form-data; name=\"upload\"; filename=\"${file.fileName}\""))
        assertTrue(multipartText.contains("Content-Type: application/octet-stream"))
        assertTrue(multipartText.contains("\r\n\r\nfile-content\r\n"))
        assertTrue(body.text.contains("Content-Disposition: form-data; name=\"keyword\""))
        assertTrue(body.text.contains("Content-Disposition: form-data; name=\"upload\"; filename=\"${file.fileName}\""))
        assertFalse(body.text.contains("file-content"))
        assertFalse(body.text.contains("disabled"))
        assertFalse(body.text.contains("ignored"))
        assertNull(body.bodyBytes)
        assertEquals(3, body.formDataItems.size)
        assertTrue(body.formDataItems.any { it.key == "missing" && it.valueType == HttpFormDataValueType.FILE })
        assertFalse(multipartText.contains("missing"))
        assertEquals("multipart/form-data; boundary=DebugToolsFormBoundary", body.contentType)
    }

    fun testFormDataBodyKeepsEmptyFileRowsForUiButSkipsThemWhenSending() {
        val body = ControllerHttpBody.formData(
            listOf(HttpFormDataItem(true, "upload", HttpFormDataValueType.FILE, ""))
        )

        assertEquals(1, body.formDataItems.size)
        assertEquals("upload", body.formDataItems.single().key)
        assertTrue(body.text.contains("upload"))
        assertEquals(0, body.toMultipartBodyBytes().size)
    }

    fun testFormDataBodyDoesNotReadFileUntilMultipartBytesAreRequested() {
        val missingPath = "/tmp/debug-tools-missing-${System.nanoTime()}.bin"

        val body = ControllerHttpBody.formData(
            listOf(HttpFormDataItem(true, "upload", HttpFormDataValueType.FILE, missingPath))
        )

        assertEquals(1, body.formDataItems.size)
        assertNull(body.bodyBytes)
        assertTrue(body.text.contains(missingPath))
        try {
            body.toMultipartBodyBytes()
            fail("Expected multipart bytes generation to read the missing file")
        } catch (_: NoSuchFileException) {
        }
    }

    fun testRequestHeadersOverrideConnectionHeadersAndGlobalHeadersCaseInsensitively() {
        val method = createControllerMethod(
            """
                @PostMapping("/orders")
                public String create() {
                    return "";
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(
                headers = linkedMapOf(
                    "Authorization" to "method-token",
                    "X-Trace-Id" to "method-trace",
                    "content-type" to "application/custom",
                ),
                body = ControllerHttpBody.urlencoded(mapOf("sku" to "A-001")),
            ),
            port = "8080",
            contextPath = "",
            connectionHeaders = linkedMapOf(
                "authorization" to "connection-token",
                "X-App" to "connection-app",
                "Content-Type" to "application/connection",
            ),
            globalHeaders = linkedMapOf(
                "AUTHORIZATION" to "global-token",
                "X-Global" to "global-value",
                "x-app" to "global-app",
            ),
        )

        assertNotNull(request)
        request!!
        assertEquals("method-token", request.headers["Authorization"])
        assertEquals("method-trace", request.headers["X-Trace-Id"])
        assertEquals("application/custom", request.headers["content-type"])
        assertEquals("connection-app", request.headers["X-App"])
        assertEquals("global-value", request.headers["X-Global"])
        assertFalse(request.headers.containsKey("authorization"))
        assertFalse(request.headers.containsKey("AUTHORIZATION"))
        assertFalse(request.headers.containsKey("Content-Type"))
        assertFalse(request.headers.containsKey("x-app"))
    }

    fun testConnectionHeadersOverrideGlobalHeadersAndGlobalHeadersFillMissingValues() {
        val method = createControllerMethod(
            """
                @GetMapping("/orders")
                public String list() {
                    return "";
                }
            """.trimIndent()
        )

        val request = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(headers = linkedMapOf("X-Request" to "request")),
            port = "8080",
            contextPath = "",
            connectionHeaders = linkedMapOf(
                "X-App" to "connection-app",
                "x-global-overlap" to "connection",
            ),
            globalHeaders = linkedMapOf(
                "X-Global" to "global",
                "X-Global-Overlap" to "global",
            ),
        )

        assertNotNull(request)
        request!!
        assertEquals(
            linkedMapOf(
                "X-Request" to "request",
                "X-App" to "connection-app",
                "x-global-overlap" to "connection",
                "X-Global" to "global",
            ),
            request.headers,
        )
    }

    fun testAutomaticContentTypeIsAddedOnlyWhenNoHigherPriorityContentTypeExists() {
        val method = createControllerMethod(
            """
                @PostMapping("/orders")
                public String create() {
                    return "";
                }
            """.trimIndent()
        )

        val autoRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.urlencoded(mapOf("sku" to "A-001"))),
            port = "8080",
            contextPath = "",
        )
        val globalContentTypeRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.urlencoded(mapOf("sku" to "A-001"))),
            port = "8080",
            contextPath = "",
            globalHeaders = linkedMapOf("content-type" to "application/global"),
        )

        assertEquals("application/x-www-form-urlencoded; charset=UTF-8", autoRequest?.headers?.get("Content-Type"))
        assertEquals("application/global", globalContentTypeRequest?.headers?.get("content-type"))
        assertFalse(globalContentTypeRequest?.headers?.containsKey("Content-Type") == true)
    }

    fun testNoneBodyModeSendsEmptyBodyAndBinaryBodyModeKeepsFilePath() {
        val method = createControllerMethod(
            """
                @PostMapping("/orders")
                public String create() {
                    return "";
                }
            """.trimIndent()
        )

        val noneRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.none()),
            port = "8080",
            contextPath = "",
        )
        val binaryRequest = ControllerHttpRequestBuilder.build(
            method,
            ControllerHttpInput(body = ControllerHttpBody.binary("/tmp/debug-tools.bin")),
            port = "8080",
            contextPath = "",
        )

        assertEquals("", noneRequest?.body)
        assertEquals("", binaryRequest?.body)
        assertEquals("/tmp/debug-tools.bin", binaryRequest?.binaryFilePath)
        assertFalse(binaryRequest?.headers?.keys?.any { it.equals("Content-Type", ignoreCase = true) } == true)
        assertEquals("DebugTools", binaryRequest?.actualRequestHeaders()?.get("User-Agent"))
        assertEquals("application/octet-stream", binaryRequest?.actualRequestHeaders()?.get("Content-Type"))
    }

    private fun createControllerMethod(methodText: String) =
        (myFixture.configureByText(
            "OrderController.java",
            """
                package demo;

                import org.springframework.web.bind.annotation.*;

                @RestController
                class OrderController {
                    $methodText
                }

                class OrderRequest {
                    public String skuId;
                    public Integer count;
                }

                class OrderVO {
                }
            """.trimIndent(),
        ) as PsiJavaFile).classes.first { it.name == "OrderController" }.methods.single()
}
