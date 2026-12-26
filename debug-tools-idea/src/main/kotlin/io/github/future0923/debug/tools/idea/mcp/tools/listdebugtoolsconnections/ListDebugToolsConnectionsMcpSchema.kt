package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsconnections

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `list_debug_tools_connections` 工具的 MCP schema 定义。
 */
internal object ListDebugToolsConnectionsMcpSchema {

    /**
     * 当前连接列表工具没有必填参数。
     */
    val requiredProperties: Set<String> = emptySet()

    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY}
        }
    """
}
