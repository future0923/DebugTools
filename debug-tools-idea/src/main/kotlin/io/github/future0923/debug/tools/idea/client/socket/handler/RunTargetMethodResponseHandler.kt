package io.github.future0923.debug.tools.idea.client.socket.handler

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.common.handler.PacketHandler
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpMethodInvokeService
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokeResponseService
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordStorageService
import io.github.future0923.debug.tools.idea.ui.main.ResponseDialog
import io.netty.channel.ChannelHandlerContext

/**
 * 目标 JVM 方法调用响应处理器。
 *
 * 普通 UI 调用和 MCP 调用都复用同一套 DebugTools socket 响应包。
 * 因此这里负责按优先级分流：先尝试完成 MCP pending future，再交给
 * 方法调用面板和调用记录逻辑处理，最后才弹出独立响应窗口。
 *
 * @author future0923
 */
class RunTargetMethodResponseHandler(
    /**
     * 响应所属项目，用于查找 MCP 等待服务、UI 调用服务和调用记录服务。
     */
    private val project: Project,
) : PacketHandler<RunTargetMethodResponsePacket> {

    /**
     * 分发目标 JVM 方法调用响应。
     *
     * MCP 调用复用了现有 socket 协议，因此响应到达时必须先交给
     * `DebugToolsMcpMethodInvokeService` 按 identity 匹配 pending future。
     * 如果 MCP 没有消费，再走原有方法调用面板、调用记录和弹窗展示逻辑，
     * 保持普通 UI 调用行为不变。
     */
    override fun handle(ctx: ChannelHandlerContext, packet: RunTargetMethodResponsePacket) {
        if (project.isDisposed) return
        if (DebugToolsMcpMethodInvokeService.getInstance(project).handleResponse(packet)) return
        ApplicationManager.getApplication().invokeLater(
            {
                if (project.isDisposed) {
                    return@invokeLater
                }
                if (MethodInvokeResponseService.getInstance(project).handle(packet)) {
                    return@invokeLater
                }
                AppExecutorUtil.getAppExecutorService().execute {
                    InvokeRecordStorageService.getInstance(project).updateResponse(packet.identity, packet)
                }
                val dialog = ResponseDialog(project, packet)
                dialog.show()
            },
            project.disposed,
        )
    }
}
