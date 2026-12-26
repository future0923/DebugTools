package io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `execute_debug_tools_run_configuration` 工具的 MCP schema 定义。
 */
internal object ExecuteDebugToolsRunConfigurationMcpSchema {

    /**
     * 启动运行配置必须指定配置名。
     */
    val requiredProperties: Set<String> = linkedSetOf("configurationName")

    /**
     * `execute_debug_tools_run_configuration` 的 MCP input schema。
     */
    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
          "configurationName": {
            "type": "string",
            "description": "Name of the run configuration to start with DebugTools Hotswap executor."
          }
        }
    """
}
