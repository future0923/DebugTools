package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

/**
 * Controller HTTP 真实发送后的轻量响应结果。
 */
data class ControllerHttpResponse(
    val statusCode: Int?,
    val headers: Map<String, List<String>>,
    val body: String,
    val durationMillis: Long,
    val errorMessage: String?,
)
