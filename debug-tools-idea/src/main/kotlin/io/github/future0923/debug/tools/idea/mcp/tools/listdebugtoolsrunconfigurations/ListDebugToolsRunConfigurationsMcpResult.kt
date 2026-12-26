package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations

/**
 * DebugTools Hotswap 可选择的运行配置列表。
 */
data class ListDebugToolsRunConfigurationsMcpResult(
    /**
     * 当前项目运行配置数量。
     */
    val count: Int,

    /**
     * 运行配置明细；列表不按 Hotswap 支持情况过滤，保持和 IDEA 原生列表一致。
     */
    val configurations: List<DebugToolsRunConfigurationInfo>,
)

/**
 * MCP 返回的运行配置摘要。
 */
data class DebugToolsRunConfigurationInfo(
    /**
     * 运行配置名称，后续 execute 工具按该名称精确匹配。
     */
    val name: String,

    /**
     * 配置类型名称。
     */
    val typeName: String,

    /**
     * 配置类型展示名。
     */
    val typeDisplayName: String,

    /**
     * 能通过通用反射读取到的主类名。
     */
    val mainClassName: String?,

    /**
     * 能通过通用反射读取到的配置模块名。
     */
    val moduleName: String?,
)
