package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * Parses optional filters for `list_debug_tools_run_configurations`.
 */
internal object ListDebugToolsRunConfigurationsMcpArgumentReader {

    fun request(args: Array<Any?>?): ListDebugToolsRunConfigurationsMcpRequest {
        val rawArguments = args?.firstOrNull()?.toString()
        val arguments = if (rawArguments.isNullOrBlank() || rawArguments == "null") {
            emptyMap<Any?, Any?>()
        } else {
            DebugToolsJsonUtils.toBean(rawArguments, Map::class.java)
        }
        return ListDebugToolsRunConfigurationsMcpRequest(
            moduleName = arguments.stringValue("moduleName"),
            mainClassNameContains = arguments.stringValue("mainClassNameContains"),
            typeDisplayName = arguments.stringValue("typeDisplayName"),
        )
    }

    private fun Map<*, *>.stringValue(key: String): String? {
        val value = this[key] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }
}
