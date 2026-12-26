package io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm

/**
 * `attach_local_jvm` 的 MCP 返回模型。
 *
 * attachLocal 的实际 socket 连接是异步建立的；这里返回的是“已触发 attach 流程”
 * 或本地参数校验失败的结果。
 */
data class AttachLocalMcpResult(
    /**
     * 是否成功触发 attach 流程。
     */
    val success: Boolean,

    /**
     * 本次 attach 使用的进程 ID。
     */
    val pid: String,

    /**
     * 本次 attach 使用的应用名。
     */
    val attachName: String?,

    /**
     * 成功或失败的说明文本。
     */
    val message: String,

    /**
     * 等待期间建立的 DebugTools connection id。
     */
    val connectionId: String? = null,

    /**
     * 连接主机。
     */
    val host: String? = null,

    /**
     * DebugTools TCP 端口。
     */
    val port: Int? = null,

    /**
     * DebugTools HTTP 端口。
     */
    val httpPort: Int? = null,
)
