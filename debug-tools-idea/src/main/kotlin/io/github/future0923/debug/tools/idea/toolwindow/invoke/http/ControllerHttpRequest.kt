package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Controller 方法转换后的 HTTP 请求预览数据。
 */
data class ControllerHttpRequest(
    val method: HttpMethod,
    val url: String,
    val displayUrl: String = url,
    val pathWithQuery: String,
    val headers: Map<String, String>,
    val bodyMode: ControllerHttpBodyMode = ControllerHttpBodyMode.NONE,
    val body: String,
    val bodyBytes: ByteArray? = null,
    val formDataItems: List<HttpFormDataItem> = emptyList(),
    val binaryFilePath: String = "",
)

/**
 * HTTP Client 发送前补齐的显式 Header，实际请求预览和发送层共用，避免展示与发送不一致。
 */
fun ControllerHttpRequest.httpClientHeaders(): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    this.headers.forEach { (key, value) -> putHeaderIfAbsent(headers, key, value) }
    putHeaderIfAbsent(headers, "User-Agent", "DebugTools")
    putHeaderIfAbsent(headers, "Accept", "*/*")
    if (bodyMode == ControllerHttpBodyMode.JSON &&
        body.isNotBlank() &&
        binaryFilePath.isBlank() &&
        headers.keys.none { it.equals("Content-Type", ignoreCase = true) }
    ) {
        putHeaderIfAbsent(headers, "Content-Type", "application/json; charset=UTF-8")
    }
    if (binaryFilePath.isNotBlank() && headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
        putHeaderIfAbsent(headers, "Content-Type", "application/octet-stream")
    }
    return headers
}

/**
 * 实际请求页展示的 Header：包含发送层显式 Header 和 JDK HttpClient 自动生成的可推导 Header。
 */
fun ControllerHttpRequest.actualRequestHeaders(): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    httpClientHeaders().forEach { (key, value) -> putHeaderIfAbsent(headers, key, value) }
    val uri = URI.create(url)
    putHeaderIfAbsent(headers, "Host", hostHeaderValue(uri))
    requestContentLength()?.let { length ->
        putHeaderIfAbsent(headers, "Content-Length", length.toString())
    }
    putHeaderIfAbsent(headers, "Connection", "keep-alive")
    return headers
}

private fun ControllerHttpRequest.requestContentLength(): Long? {
    if (method == HttpMethod.GET || method == HttpMethod.HEAD) {
        return null
    }
    if (binaryFilePath.isNotBlank()) {
        return runCatching {
            val path = Path.of(binaryFilePath)
            if (Files.isRegularFile(path)) Files.size(path) else null
        }.getOrNull()
    }
    if (formDataItems.isNotEmpty()) {
        return ControllerHttpBody.multipartFormContentLength(formDataItems)
    }
    return bodyBytes?.size?.toLong() ?: body.takeIf { it.isNotBlank() }?.toByteArray(StandardCharsets.UTF_8)?.size?.toLong()
}

private fun hostHeaderValue(uri: URI): String {
    val host = uri.host ?: return uri.authority.orEmpty()
    val port = uri.port
    return if (port > 0) "$host:$port" else host
}

private fun putHeaderIfAbsent(headers: MutableMap<String, String>, key: String, value: String) {
    if (value.isNotBlank() && headers.keys.none { it.equals(key, ignoreCase = true) }) {
        headers[key] = value
    }
}
