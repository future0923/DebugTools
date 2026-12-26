package io.github.future0923.debug.tools.idea.search.enums

import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import javax.swing.Icon

/**
 * HTTP 请求方法及其展示图标。
 */
enum class HttpMethod {
    REQUEST,
    GET,
    OPTIONS,
    POST,
    PUT,
    DELETE,
    PATCH,
    HEAD,
    TRACE;

    companion object {
        fun parse(method: Any?): HttpMethod {
            return try {
                when (method) {
                    null -> REQUEST
                    is HttpMethod -> method
                    else -> valueOf(method.toString())
                }
            } catch (_: Exception) {
                REQUEST
            }
        }

        fun getIcon(httpMethod: HttpMethod?): Icon {
            return when (httpMethod) {
                null, REQUEST -> DebugToolsIcons.HttpMethod.Request
                GET -> DebugToolsIcons.HttpMethod.Get
                OPTIONS -> DebugToolsIcons.HttpMethod.Options
                POST -> DebugToolsIcons.HttpMethod.Post
                PUT -> DebugToolsIcons.HttpMethod.Put
                DELETE -> DebugToolsIcons.HttpMethod.Delete
                PATCH -> DebugToolsIcons.HttpMethod.Patch
                HEAD -> DebugToolsIcons.HttpMethod.Head
                TRACE -> DebugToolsIcons.HttpMethod.Trace
            }
        }
    }
}
