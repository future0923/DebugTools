package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations

/**
 * Optional filters for listing IDEA run configurations through MCP.
 */
data class ListDebugToolsRunConfigurationsMcpRequest(
    val moduleName: String? = null,
    val mainClassNameContains: String? = null,
    val typeDisplayName: String? = null,
)
