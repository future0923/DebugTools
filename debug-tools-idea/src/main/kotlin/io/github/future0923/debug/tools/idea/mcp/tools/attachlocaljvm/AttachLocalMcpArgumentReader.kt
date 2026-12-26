package io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 负责解析 `attach_local_jvm` 的 MCP call arguments。
 */
internal object AttachLocalMcpArgumentReader {

    /**
     * 把 MCP 原始 arguments 解析成 attach 请求。
     *
     * 缺失或空白 `pid` 会抛出参数异常，由 handler 转成 MCP error result。
     */
    fun request(args: Array<Any?>?): AttachLocalMcpRequest {
        val arguments = DebugToolsJsonUtils.toBean(args?.firstOrNull().toString(), Map::class.java)
        return AttachLocalMcpRequest(
            pid = arguments.requiredStringValue("pid"),
            attachName = arguments.stringValue("attachName"),
            waitForConnectionMillis = arguments.longValue("waitForConnectionMillis"),
        )
    }

    /**
     * 读取必填字符串参数。
     */
    private fun Map<*, *>.requiredStringValue(key: String): String {
        return stringValue(key)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required MCP argument: $key")
    }

    /**
     * 读取可选字符串参数。
     */
    private fun Map<*, *>.stringValue(key: String): String? {
        val value = this[key] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }

    private fun Map<*, *>.longValue(key: String): Long? {
        return stringValue(key)?.toLongOrNull()
    }
}
