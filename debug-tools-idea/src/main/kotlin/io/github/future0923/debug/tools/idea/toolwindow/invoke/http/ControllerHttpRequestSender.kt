package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import io.github.future0923.debug.tools.base.hutool.http.HttpRequest
import io.github.future0923.debug.tools.base.hutool.http.HttpConfig
import io.github.future0923.debug.tools.base.hutool.http.Method
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/**
 * 使用项目内置 Hutool HTTP 客户端发送 Controller 请求，不复用 DebugTools 反射调用通道。
 */
class ControllerHttpRequestSender(
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) : ControllerHttpSender {

    override fun send(request: ControllerHttpRequest): ControllerHttpResponse {
        val started = System.nanoTime()
        return try {
            val response = createHttpRequest(request).execute()
            ControllerHttpResponse(
                statusCode = response.status,
                headers = response.headers(),
                body = response.body().orEmpty(),
                durationMillis = elapsedMillis(started),
                errorMessage = null,
            )
        } catch (e: Exception) {
            ControllerHttpResponse(
                statusCode = null,
                headers = emptyMap(),
                body = "",
                durationMillis = elapsedMillis(started),
                errorMessage = e.message ?: e.javaClass.simpleName,
            )
        }
    }

    private fun createHttpRequest(request: ControllerHttpRequest): HttpRequest {
        val httpRequest = HttpRequest.of(request.url)
            .method(request.method.requestMethod())
            .setConfig(HttpConfig.create().timeout(timeoutMillis.toInt()).setUseDefaultContentTypeIfNull(false))
            .headerMap(request.httpClientHeaders(), true)
            .disableCookie()
        requestBody(request)?.let { body ->
            httpRequest.body(body)
            httpRequest.setFixedContentLength(body.size.toLong())
        }
        return httpRequest
    }

    private fun requestBody(request: ControllerHttpRequest): ByteArray? {
        if (!request.method.allowsRequestBody()) {
            return null
        }
        if (request.binaryFilePath.isNotBlank()) {
            return Files.readAllBytes(Path.of(request.binaryFilePath))
        }
        if (request.formDataItems.isNotEmpty()) {
            return ControllerHttpBody.formData(request.formDataItems).toMultipartBodyBytes()
        }
        request.bodyBytes?.let { return it }
        if (request.body.isBlank()) {
            return null
        }
        return request.body.toByteArray(StandardCharsets.UTF_8)
    }

    private fun HttpMethod.requestMethod(): Method {
        return when (this) {
            HttpMethod.REQUEST -> Method.POST
            else -> Method.valueOf(name)
        }
    }

    private fun HttpMethod.allowsRequestBody(): Boolean {
        return when (this) {
            HttpMethod.GET,
            HttpMethod.HEAD,
            HttpMethod.TRACE,
            -> false
            HttpMethod.REQUEST,
            HttpMethod.OPTIONS,
            HttpMethod.POST,
            HttpMethod.PUT,
            HttpMethod.DELETE,
            HttpMethod.PATCH,
            -> true
        }
    }

    private fun elapsedMillis(started: Long): Long {
        return Duration.ofNanos(System.nanoTime() - started).toMillis()
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MILLIS = 60_000L
    }
}
