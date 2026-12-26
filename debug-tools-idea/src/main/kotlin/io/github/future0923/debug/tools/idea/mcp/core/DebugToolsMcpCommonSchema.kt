package io.github.future0923.debug.tools.idea.mcp.core

/**
 * MCP tools share this optional field for clients that need to disambiguate
 * IntelliJ projects before the MCP Server can provide a Project in call context.
 */
internal object DebugToolsMcpCommonSchema {

    const val PROJECT_PATH_PROPERTY: String = """
          "projectPath": {
            "type": "string",
            "description": "Optional IntelliJ project path used by MCP clients when the active project is ambiguous."
          }
    """
}
