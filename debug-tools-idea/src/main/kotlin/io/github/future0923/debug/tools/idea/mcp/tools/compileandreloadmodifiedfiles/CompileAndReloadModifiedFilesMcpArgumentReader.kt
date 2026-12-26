package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 负责解析 `compile_and_reload_modified_files` 的 MCP call arguments。
 */
internal object CompileAndReloadModifiedFilesMcpArgumentReader {

    fun request(args: Array<Any?>?): CompileAndReloadModifiedFilesMcpRequest {
        val rawArguments = args?.firstOrNull()?.toString()
        val arguments = if (rawArguments.isNullOrBlank() || rawArguments == "null") {
            emptyMap<Any?, Any?>()
        } else {
            DebugToolsJsonUtils.toBean(rawArguments, Map::class.java)
        }
        return CompileAndReloadModifiedFilesMcpRequest(
            projectPath = arguments.stringValue("projectPath"),
            sessionName = arguments.stringValue("sessionName"),
            compileBeforeReload = arguments.booleanValue("compileBeforeReload"),
            waitMillis = arguments.stringValue("waitMillis")?.toLongOrNull(),
            operationId = arguments.stringValue("operationId"),
        )
    }

    private fun Map<*, *>.stringValue(key: String): String? {
        val value = this[key] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }

    private fun Map<*, *>.booleanValue(key: String): Boolean? {
        return stringValue(key)?.toBooleanStrictOrNull()
    }
}
