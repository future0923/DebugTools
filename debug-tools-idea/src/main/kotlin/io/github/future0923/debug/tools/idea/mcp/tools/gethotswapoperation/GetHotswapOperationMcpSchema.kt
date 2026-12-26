package io.github.future0923.debug.tools.idea.mcp.tools.gethotswapoperation

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/** 操作属于项目，查询必须允许指定同一个 projectPath。 */
internal object GetHotswapOperationMcpSchema {
    val requiredProperties = setOf("operationId")
    val INPUT_SCHEMA_JSON = """{
        ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
        "operationId":{"type":"string","description":"HotSwap operation id returned by compile_and_reload_modified_files in this project."}
    }"""
}
