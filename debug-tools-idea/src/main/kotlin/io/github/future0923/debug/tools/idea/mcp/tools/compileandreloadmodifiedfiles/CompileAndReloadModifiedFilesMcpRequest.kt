package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

/**
 * `compile_and_reload_modified_files` 的 MCP 请求参数。
 */
data class CompileAndReloadModifiedFilesMcpRequest(
    val projectPath: String? = null,
    /**
     * 可选调试会话名称；存在多个可热重载会话时必须传入。
     */
    val sessionName: String? = null,

    /**
     * 是否先编译再热重载；为空时沿用 IDEA Java Debugger 设置。
     */
    val compileBeforeReload: Boolean? = null,
    val waitMillis: Long? = null,
    val operationId: String? = null,
)
