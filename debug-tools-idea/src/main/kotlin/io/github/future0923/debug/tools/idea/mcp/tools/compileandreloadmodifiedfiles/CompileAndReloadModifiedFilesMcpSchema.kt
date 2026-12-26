package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpCommonSchema

/**
 * `compile_and_reload_modified_files` 工具的 MCP schema 定义。
 */
internal object CompileAndReloadModifiedFilesMcpSchema {

    /**
     * 默认可对单个可用调试会话直接执行，多个会话时由 service 返回候选列表。
     */
    val requiredProperties: Set<String> = emptySet()

    val INPUT_SCHEMA_JSON: String = """
        {
          ${DebugToolsMcpCommonSchema.PROJECT_PATH_PROPERTY},
          "sessionName": {
            "type": "string",
            "description": "Optional Java debugger session name. Required when multiple attached Java debugger sessions can hotswap."
          },
          "compileBeforeReload": {
            "type": "boolean",
            "description": "Whether IDEA should compile its Java Debugger HotSwap changed files/classes before reloading them. The changed set is tracked by IDEA since debugger session start or the previous reload, not by VCS/git. Defaults to the current Java Debugger setting."
          },
          "waitMillis": {"type":"integer","description":"Maximum time to wait for the IDEA hotswap request."},
          "operationId": {"type":"string","description":"Reserved operation id for asynchronous hotswap status queries."}
        }
    """
}
