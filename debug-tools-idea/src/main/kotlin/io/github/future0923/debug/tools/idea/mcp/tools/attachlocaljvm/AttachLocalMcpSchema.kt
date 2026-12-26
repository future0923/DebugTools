package io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `attach_local_jvm` 工具的 MCP schema 定义。
 */
internal object AttachLocalMcpSchema {

    /**
     * 本地 attach 至少需要目标 JVM 进程 ID。
     */
    val requiredProperties: Set<String> = linkedSetOf("pid")

    /**
     * `attach_local_jvm` 的 MCP input schema。
     */
    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
          "pid": {
            "type": "string",
            "description": "Local JVM process id selected from list_attachable_jvms."
          },
          "attachName": {
            "type": "string",
            "description": "Optional application name used for attach. Usually omit attachName; DebugTools resolves it from list_attachable_jvms by pid."
          },
          "waitForConnectionMillis": {
            "type": "integer",
            "description": "Optional time in milliseconds to wait for the DebugTools connection after attach. When a connection appears, the result includes connectionId, host, port, and httpPort."
          }
        }
    """
}
