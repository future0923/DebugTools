package io.github.future0923.debug.tools.idea.mcp.tools.readtargetapplicationlogs
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema
internal object ReadTargetApplicationLogsMcpSchema {
    val requiredProperties: Set<String> = emptySet()
    val INPUT_SCHEMA_JSON: String = """{
      ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
      "connectionId":{"type":"string"}, "limit":{"type":"integer"}, "since":{"type":"integer"},
      "level":{"type":"string"}, "keyword":{"type":"string"},"invocationId":{"type":"string"}
    }"""
}
