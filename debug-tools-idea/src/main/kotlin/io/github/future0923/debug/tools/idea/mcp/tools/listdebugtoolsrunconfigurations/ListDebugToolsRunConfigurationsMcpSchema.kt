package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `list_debug_tools_run_configurations` 工具的 MCP schema 定义。
 */
internal object ListDebugToolsRunConfigurationsMcpSchema {

    /**
     * 当前运行配置列表工具没有必填参数。
     */
    val requiredProperties: Set<String> = emptySet()

    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
          "moduleName": {
            "type": "string",
            "description": "Optional module name filter. Use when the target source path or JVM module is known."
          },
          "mainClassNameContains": {
            "type": "string",
            "description": "Optional substring filter for run configuration mainClassName."
          },
          "typeDisplayName": {
            "type": "string",
            "description": "Optional run configuration type display name filter, such as Spring Boot or Application."
          }
        }
    """
}
