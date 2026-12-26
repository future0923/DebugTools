package io.github.future0923.debug.tools.idea.client.socket.handler

import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.handler.PacketHandler
import io.github.future0923.debug.tools.common.protocal.packet.response.RunGroovyScriptResponsePacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.connection.AttachServerPanel
import io.github.future0923.debug.tools.idea.ui.tab.ExceptionTabbedPane
import io.github.future0923.debug.tools.idea.ui.tab.GroovyResult
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.netty.channel.ChannelHandlerContext
import javax.swing.Icon
import javax.swing.JComponent

/**
 * 执行 groovy 响应
 *
 * @author future0923
 */
class RunGroovyScriptResponseHandler(
    private val project: Project,
) : PacketHandler<RunGroovyScriptResponsePacket> {

    override fun handle(ctx: ChannelHandlerContext, packet: RunGroovyScriptResponsePacket) {
        val consoleTitle = consoleTitle(packet)
        DebugToolsRunContent.showReplacing(project, consoleTitle) {
            getRunContentDescriptor(packet, project, consoleTitle)
        }
    }

    private fun getRunContentDescriptor(
        packet: RunGroovyScriptResponsePacket,
        project: Project,
        consoleTitle: String,
    ): RunContentDescriptor {
        val resultTabbedPane: JComponent = if (packet.isSuccess) {
            GroovyResult(project, packet.printResult, packet.connectionId, packet.offsetPath, packet.resultClassType)
        } else {
            ExceptionTabbedPane(project, packet.throwable, packet.connectionId, packet.offsetPath)
        }
        return object : RunContentDescriptor(null, null, resultTabbedPane, consoleTitle) {
            override fun isContentReuseProhibited(): Boolean {
                return true
            }

            override fun getIcon(): Icon {
                return DebugToolsIcons.DebugTools
            }

            override fun dispose() = Unit
        }
    }

    /**
     * 响应包带回连接 id 后，Run 工具窗口按应用名区分多连接 Groovy 结果。
     */
    private fun consoleTitle(packet: RunGroovyScriptResponsePacket): String {
        val baseTitle = DebugToolsBundle.message("client.run.content.groovy.result")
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
