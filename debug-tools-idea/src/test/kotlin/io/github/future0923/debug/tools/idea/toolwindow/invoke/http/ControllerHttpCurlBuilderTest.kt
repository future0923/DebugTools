package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import junit.framework.TestCase

class ControllerHttpCurlBuilderTest : TestCase() {

    fun testBuildsJsonCurlWithEffectiveHeadersAndShellEscaping() {
        val command = ControllerHttpCurlBuilder.build(
            ControllerHttpRequest(
                method = HttpMethod.POST,
                url = "http://localhost:8080/orders?name=O'Reilly",
                pathWithQuery = "/orders?name=O'Reilly",
                headers = linkedMapOf(
                    "Authorization" to "Bearer token",
                    "Host" to "ignored.example.com",
                    "Content-Length" to "999",
                    "Connection" to "close",
                    "Transfer-Encoding" to "chunked",
                    "Content-Type" to "application/json; charset=UTF-8",
                ),
                bodyMode = ControllerHttpBodyMode.JSON,
                body = """{"name":"O'Reilly"}""",
            )
        )

        assertTrue(command.startsWith("curl \\\n  --globoff"))
        assertTrue(command.contains("--request 'POST'"))
        assertTrue(command.contains("--url 'http://localhost:8080/orders?name=O'\"'\"'Reilly'"))
        assertTrue(command.contains("--header 'Authorization: Bearer token'"))
        assertTrue(command.contains("--header 'User-Agent: DebugTools'"))
        assertTrue(command.contains("--header 'Accept: */*'"))
        assertTrue(command.contains("--data-raw '{\"name\":\"O'\"'\"'Reilly\"}'"))
        assertFalse(command.contains("Host:"))
        assertFalse(command.contains("Content-Length:"))
        assertFalse(command.contains("Connection:"))
        assertFalse(command.contains("Transfer-Encoding:"))
    }

    fun testBuildsMultipartCurlAndLetsCurlCreateBoundary() {
        val command = ControllerHttpCurlBuilder.build(
            ControllerHttpRequest(
                method = HttpMethod.POST,
                url = "http://localhost:8080/upload",
                pathWithQuery = "/upload",
                headers = mapOf("Content-Type" to "multipart/form-data; boundary=DebugToolsFormBoundary"),
                bodyMode = ControllerHttpBodyMode.FORM_DATA,
                body = "",
                formDataItems = listOf(
                    HttpFormDataItem(true, "description", HttpFormDataValueType.TEXT, "@literal"),
                    HttpFormDataItem(true, "file", HttpFormDataValueType.FILE, "/tmp/a file.txt"),
                    HttpFormDataItem(true, "emptyFile", HttpFormDataValueType.FILE, ""),
                    HttpFormDataItem(false, "disabled", HttpFormDataValueType.TEXT, "ignored"),
                ),
            )
        )

        assertTrue(command.contains("--form-string 'description=@literal'"))
        assertTrue(command.contains("--form 'file=@/tmp/a file.txt'"))
        assertFalse(command.contains("emptyFile"))
        assertFalse(command.contains("disabled"))
        assertFalse(command.contains("Content-Type:"))
    }

    fun testBuildsBinaryCurlFromLocalFile() {
        val command = ControllerHttpCurlBuilder.build(
            ControllerHttpRequest(
                method = HttpMethod.PUT,
                url = "http://localhost:8080/files",
                pathWithQuery = "/files",
                headers = emptyMap(),
                bodyMode = ControllerHttpBodyMode.BINARY,
                body = "",
                binaryFilePath = "/tmp/debug tools.bin",
            )
        )

        assertTrue(command.contains("--header 'Content-Type: application/octet-stream'"))
        assertTrue(command.contains("--data-binary '@/tmp/debug tools.bin'"))
    }

    fun testGetRequestDoesNotCopyBody() {
        val command = ControllerHttpCurlBuilder.build(
            ControllerHttpRequest(
                method = HttpMethod.GET,
                url = "http://localhost:8080/search",
                pathWithQuery = "/search",
                headers = emptyMap(),
                bodyMode = ControllerHttpBodyMode.JSON,
                body = """{"ignored":true}""",
            )
        )

        assertFalse(command.contains("--data-raw"))
    }
}
