package io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration

/**
 * `execute_debug_tools_run_configuration` 的 MCP 请求。
 */
data class ExecuteDebugToolsRunConfigurationMcpRequest(
    /**
     * 要通过 DebugTools Hotswap executor 启动的运行配置名。
     */
    val configurationName: String,
)
