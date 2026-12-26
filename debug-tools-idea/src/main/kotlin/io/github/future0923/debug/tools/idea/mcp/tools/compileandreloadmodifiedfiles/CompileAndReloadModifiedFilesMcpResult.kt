package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

/**
 * IDEA Java Debugger 编译并热重载请求的 MCP 返回结果。
 */
data class CompileAndReloadModifiedFilesMcpResult(
    val success: Boolean,
    val sessionName: String?,
    val compileBeforeReload: Boolean,
    val message: String,
    val availableSessionNames: List<String>,
    val operationId: String? = null,
    val status: String = if (success) "REQUESTED" else "FAILED",
    val changedFiles: List<String> = emptyList(),
    val compiledClasses: List<String> = emptyList(),
    val reloadedClasses: List<String> = emptyList(),
    val skippedClasses: List<String> = emptyList(),
    val classResults: List<HotSwapClassResult> = emptyList(),
    val error: String? = if (success) null else message,
    val errorCode: String? = if (success) null else "HOTSWAP_FAILED",
)

data class HotSwapClassResult(val className: String, val status: String, val message: String? = null)
