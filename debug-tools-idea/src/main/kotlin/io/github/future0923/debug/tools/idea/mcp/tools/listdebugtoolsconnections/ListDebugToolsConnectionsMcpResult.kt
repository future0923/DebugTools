package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsconnections

/**
 * `list_debug_tools_connections` 的 MCP 返回模型。
 */
internal data class ListDebugToolsConnectionsMcpResult(
    val count: Int,
    val connections: List<DebugToolsConnectionInfo>,
)

/**
 * 当前项目内单个 DebugTools 连接的只读快照。
 */
internal data class DebugToolsConnectionInfo(
    val connectionId: String,
    val applicationName: String,
    val pid: String?,
    val source: String,
    val host: String,
    val port: Int,
    val httpPort: Int?,
    val remark: String?,
    val state: String,
    val active: Boolean,
    val defaultClassLoader: ClassLoaderInfo?,
    val headers: Map<String, String>,
    val printSqlType: String?,
)

/**
 * 当前连接选中的默认 ClassLoader。
 */
internal data class ClassLoaderInfo(
    val name: String,
    val identity: String,
)
