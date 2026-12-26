package io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils

/**
 * 提供 MCP 本地 JVM attach 的非 UI 调用入口。
 */
object AttachLocalMcpService {

    /**
     * 触发一次本地 JVM attach。
     *
     * 实际 attach 流程复用 Attach 弹窗确认/双击时调用的 `DebugToolsAttachUtils.attachLocal`。
     * 返回成功仅表示 attach 流程已触发；目标 JVM socket 是否最终连接成功仍由现有连接状态处理。
     */
    fun attach(project: Project, request: AttachLocalMcpRequest): AttachLocalMcpResult {
        val target = resolveAttachTarget(request, DebugToolsAttachUtils.vmList(project))
        val agentPath = DebugToolsGlobalSettingState.getInstance().loadAgentPath(project)
        if (DebugToolsStringUtils.isBlank(agentPath)) {
            return AttachLocalMcpResult(
                success = false,
                pid = target.pid,
                attachName = target.attachName,
                message = "DebugTools agent path is empty",
            )
        }

        DebugToolsAttachUtils.attachLocal(
            project,
            target.pid,
            target.attachName,
            agentPath,
            null,
        )
        val connectedInfo = waitForConnection(project, target, request.waitForConnectionMillis)
        if (connectedInfo != null) {
            return AttachLocalMcpResult(
                success = true,
                pid = target.pid,
                attachName = target.attachName,
                message = "Attach requested and connection established",
                connectionId = connectedInfo.connectionId,
                host = connectedInfo.host,
                port = connectedInfo.port,
                httpPort = connectedInfo.httpPort,
            )
        }
        return AttachLocalMcpResult(
            success = true,
            pid = target.pid,
            attachName = target.attachName,
            message = "Attach requested",
        )
    }

    /**
     * 根据 MCP 入参和当前可附着 JVM 列表解析最终 attach 目标。
     *
     * MCP client 传 `attachName` 时优先使用显式值；未传时按 pid 从列表中读取
     * `attachName`，这与 Attach 弹窗列表双击/确定时传入的 descriptor 保持一致。
     */
    fun resolveAttachTarget(
        request: AttachLocalMcpRequest,
        descriptors: List<VirtualMachineDescriptorDTO>,
    ): AttachTarget {
        val pid = request.pid.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required MCP argument: pid")
        val attachName = request.attachName?.takeIf { it.isNotBlank() }
            ?: descriptors.firstOrNull { descriptor -> descriptor.pid == pid }?.attachName
            ?: throw IllegalArgumentException("Attachable JVM not found for pid: $pid")
        return AttachTarget(pid, attachName)
    }

    /**
     * 解析后的 attach 目标。
     */
    data class AttachTarget(
        /**
         * 目标 JVM 进程 ID。
         */
        val pid: String,

        /**
         * 传给现有 attachLocal 的应用名。
         */
        val attachName: String,
    )

    private fun waitForConnection(
        project: Project,
        target: AttachTarget,
        waitForConnectionMillis: Long?,
    ): ProjectState.ConnectionInfo? {
        val timeoutMillis = waitForConnectionMillis?.takeIf { it > 0 } ?: return null
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() <= deadline) {
            findConnection(project, target)?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    private fun findConnection(project: Project, target: AttachTarget): ProjectState.ConnectionInfo? {
        return ProjectState.getInstance(project).getConnectionInfos().firstOrNull { info ->
            info.pid == target.pid || DebugToolsAttachUtils.localApplicationNameMatches(info.applicationName, target.attachName)
        }
    }
}
