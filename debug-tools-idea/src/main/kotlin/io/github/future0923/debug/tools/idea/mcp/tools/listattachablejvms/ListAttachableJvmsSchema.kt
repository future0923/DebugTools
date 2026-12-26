package io.github.future0923.debug.tools.idea.mcp.tools.listattachablejvms

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `list_attachable_jvms` 工具的 MCP schema 定义。
 *
 * 该工具不需要入参，Project 从 MCP call context 中解析。
 * 工具级 description 会提示 AI：已有连接时不必先枚举 JVM。
 */
internal object ListAttachableJvmsSchema {

    /**
     * JVM 列表工具没有必填参数。
     */
    val requiredProperties: Set<String> = emptySet()

    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY}
        }
    """
}
