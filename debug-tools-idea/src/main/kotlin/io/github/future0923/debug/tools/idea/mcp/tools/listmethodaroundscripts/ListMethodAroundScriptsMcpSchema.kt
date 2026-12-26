package io.github.future0923.debug.tools.idea.mcp.tools.listmethodaroundscripts

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

internal object ListMethodAroundScriptsMcpSchema {
    val requiredProperties: Set<String> = emptySet()
    val INPUT_SCHEMA_JSON: String = """{
      ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY}
    }"""
}
