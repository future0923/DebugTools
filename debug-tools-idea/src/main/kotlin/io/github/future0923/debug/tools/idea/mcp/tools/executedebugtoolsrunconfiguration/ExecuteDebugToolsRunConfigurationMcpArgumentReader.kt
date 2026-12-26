package io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 负责解析 `execute_debug_tools_run_configuration` 的 MCP call arguments。
 */
internal object ExecuteDebugToolsRunConfigurationMcpArgumentReader {

    /**
     * 把 MCP 原始 arguments 解析成 DebugTools Hotswap 启动请求。
     */
    fun request(args: Array<Any?>?): ExecuteDebugToolsRunConfigurationMcpRequest {
        val arguments = DebugToolsJsonUtils.toBean(args?.firstOrNull().toString(), Map::class.java)
        return ExecuteDebugToolsRunConfigurationMcpRequest(
            configurationName = arguments.requiredStringValue("configurationName"),
        )
    }

    private fun Map<*, *>.requiredStringValue(key: String): String {
        return stringValue(key)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required MCP argument: $key")
    }

    private fun Map<*, *>.stringValue(key: String): String? {
        val value = this[key] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }
}
