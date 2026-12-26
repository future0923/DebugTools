package io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm

/**
 * `attach_local_jvm` 的 MCP 入参模型。
 *
 * MCP client 通常只需要传 `pid`；`attachName` 为空时会从当前可附着 JVM 列表里
 * 按 pid 查找，保持和 Attach 弹窗双击/确定按钮使用同一份描述信息。
 */
data class AttachLocalMcpRequest(
    /**
     * 要附着的本地 JVM 进程 ID。
     */
    val pid: String,

    /**
     * 可选应用名；为空时从 `DebugToolsAttachUtils.vmList(project)` 的 attachName 解析。
     */
    val attachName: String? = null,

    /**
     * 可选等待连接时间；大于 0 时 attach 后轮询当前 ProjectState 中的连接。
     */
    val waitForConnectionMillis: Long? = null,
)
