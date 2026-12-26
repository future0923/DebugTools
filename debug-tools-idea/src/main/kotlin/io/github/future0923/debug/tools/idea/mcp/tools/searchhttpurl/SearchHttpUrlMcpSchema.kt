package io.github.future0923.debug.tools.idea.mcp.tools.searchhttpurl

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

internal object SearchHttpUrlMcpSchema {
    val requiredProperties: Set<String> = emptySet()
    val INPUT_SCHEMA_JSON: String = """{
      ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
      "path": {"type": "string", "description": "Optional URL path substring."},
      "method": {"type": "string", "description": "Optional HTTP method."},
      "moduleName": {"type": "string", "description": "Optional IntelliJ module name."},
      "limit": {"type": "integer", "description": "Maximum results, defaults to 50 and is capped at 200."}
    }"""
}
