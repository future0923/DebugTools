package io.github.future0923.debug.tools.idea.client.socket.handler

import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.handler.PacketHandler
import io.github.future0923.debug.tools.common.protocal.packet.response.HotDeployResponsePacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.connection.AttachServerPanel
import io.github.future0923.debug.tools.idea.ui.console.MyConsolePanel
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.netty.channel.ChannelHandlerContext
import javax.swing.Icon

/**
 * 热部署响应
 *
 * @author future0923
 */
class HotDeployResponsePacketHandler(
    private val project: Project,
) : PacketHandler<HotDeployResponsePacket> {

    override fun handle(ctx: ChannelHandlerContext, packet: HotDeployResponsePacket) {
        val consoleTitle = consoleTitle(packet)
        DebugToolsRunContent.showReplacing(project, consoleTitle) {
            getRunContentDescriptor(packet, project, consoleTitle)
        }
    }

    private fun getRunContentDescriptor(
        packet: HotDeployResponsePacket,
        project: Project,
        consoleTitle: String,
    ): RunContentDescriptor {
        val consolePanel = MyConsolePanel(project)
        consolePanel.printWithTime(
            packet.printResult,
            if (packet.isSuccess) ConsoleViewContentType.NORMAL_OUTPUT else ConsoleViewContentType.ERROR_OUTPUT,
        )
        consolePanel.println()
        return object : RunContentDescriptor(null, null, consolePanel, consoleTitle) {
            override fun isContentReuseProhibited(): Boolean {
                return true
            }

            override fun getIcon(): Icon {
                return DebugToolsIcons.Hotswap.Deploy
            }
        }
    }

    /**
     * 响应包带回连接 id 后，Run 工具窗口按应用名区分多连接热部署结果。
     */
    private fun consoleTitle(packet: HotDeployResponsePacket): String {
        val baseTitle = DebugToolsBundle.message("client.run.content.remote.deploy.result")
        val connectionId = packet.connectionId?.takeIf { it.isNotBlank() } ?: return baseTitle
        val connectionName = ProjectState.getInstance(project)
            .getConnectionInfo(connectionId)
            ?.applicationName
            ?.let { applicationName -> AttachServerPanel.processShortName(applicationName).ifBlank { applicationName } }
            ?.takeIf { it.isNotBlank() }
            ?: connectionId
        return "$baseTitle - $connectionName"
    }
}
