package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

/**
 * Controller HTTP 请求发送能力，便于 UI 层复用同一发送按钮并在测试中替换实现。
 */
interface ControllerHttpSender {
    fun send(request: ControllerHttpRequest): ControllerHttpResponse
}
