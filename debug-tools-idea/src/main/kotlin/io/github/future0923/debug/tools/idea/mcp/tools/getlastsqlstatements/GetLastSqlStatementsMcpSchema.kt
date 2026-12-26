package io.github.future0923.debug.tools.idea.mcp.tools.getlastsqlstatements
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema
internal object GetLastSqlStatementsMcpSchema {
    val requiredProperties: Set<String> = emptySet()
    val INPUT_SCHEMA_JSON: String = """{${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},"connectionId":{"type":"string"},"limit":{"type":"integer"},"since":{"type":"integer"},"keyword":{"type":"string"},"invocationId":{"type":"string"}}"""
}
