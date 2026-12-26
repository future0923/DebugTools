package io.github.future0923.debug.tools.idea.mcp.tools.getmethodaroundscript

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

internal object GetMethodAroundScriptMcpSchema {
    val requiredProperties: Set<String> = linkedSetOf("name")
    val INPUT_SCHEMA_JSON: String = """{
      ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
      "name": {
        "type": "string",
        "description": "Saved Method Around script name without the .java suffix. Use list_method_around_scripts first when the name is unknown."
      }
    }"""
}
