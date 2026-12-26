package io.github.future0923.debug.tools.idea.client.socket.handler

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.handler.PacketHandler
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodStreamResponsePacket
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokeResponseService
import io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod.DebugToolsMcpMethodInvokeService
import io.netty.channel.ChannelHandlerContext

/**
 * 将 Flux/ServerSentEvent 分段响应投递到发起调用的 ToolWindow 页。
 */
class RunTargetMethodStreamResponseHandler(
    private val project: Project,
) : PacketHandler<RunTargetMethodStreamResponsePacket> {

    override fun handle(ctx: ChannelHandlerContext, packet: RunTargetMethodStreamResponsePacket) {
        if (project.isDisposed) return
        // 同步写入有界缓冲保持 socket 事件顺序；MCP 结果后处理由后台 executor 执行。
        if (DebugToolsMcpMethodInvokeService.getInstance(project).handleStream(packet)) return
        ApplicationManager.getApplication().invokeLater(
            {
                if (project.isDisposed) {
                    return@invokeLater
                }
                MethodInvokeResponseService.getInstance(project).handleStream(packet)
            },
            project.disposed,
        )
    }
}
