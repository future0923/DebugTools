package io.github.future0923.debug.tools.idea.mcp.tools.listattachablejvms

import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO

/**
 * `list_attachable_jvms` 的 MCP 返回模型。
 *
 * 返回值保留 attach UI 使用的主要诊断字段，方便 MCP client 选择 PID 后再触发
 * 后续 attach 或提示用户确认目标进程。
 */
data class ListAttachableJvmsResult(
    /**
     * 当前项目可附着 JVM 数量。
     */
    val count: Int,

    /**
     * 可附着 JVM 列表。
     */
    val jvms: List<VirtualMachineDescriptorDTO>,
)
