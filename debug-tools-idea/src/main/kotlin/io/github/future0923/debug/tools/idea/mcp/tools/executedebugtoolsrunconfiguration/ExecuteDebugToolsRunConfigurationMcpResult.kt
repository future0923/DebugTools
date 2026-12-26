package io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration

/**
 * DebugTools Hotswap 启动运行配置的 MCP 返回结果。
 */
data class ExecuteDebugToolsRunConfigurationMcpResult(
    /**
     * 是否已成功发起启动请求。
     */
    val success: Boolean,

    /**
     * 本次请求的运行配置名。
     */
    val configurationName: String,

    /**
     * 实际使用的 DebugTools executor id。
     */
    val executorId: String,

    /**
     * 当前 DebugTools 全局自动 attach 开关。
     */
    val autoAttachEnabled: Boolean,

    /**
     * auto attach 关闭时，MCP client 需要在启动后枚举 JVM 并手动 attach。
     */
    val requiresManualAttach: Boolean,

    /**
     * 建议 MCP client 下一步执行的动作。
     */
    val nextAction: String?,

    /**
     * 启动配置的主类名，供后续匹配 attachable JVM。
     */
    val expectedMainClassName: String?,

    /**
     * 启动配置的模块名，供后续过滤运行配置或 attachable JVM。
     */
    val expectedModuleName: String?,

    /**
     * 可读结果说明。
     */
    val message: String,

    /**
     * 查找配置失败时返回当前项目可用配置名。
     */
    val availableConfigurationNames: List<String>,
)
