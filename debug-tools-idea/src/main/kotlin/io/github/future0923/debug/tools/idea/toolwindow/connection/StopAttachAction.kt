package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import io.github.future0923.debug.tools.common.protocal.packet.request.ServerCloseRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * 停止连接列表中单个应用连接，命令发送限定在当前卡片的 connectionId。
 */
class StopAttachAction(
    private val project: Project,
    private val connectionId: String,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.stop")
        templatePresentation.description = DebugToolsBundle.message("action.stop")
        templatePresentation.icon = AllIcons.Actions.Suspend
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val info = ProjectState.getInstance(project).getConnectionInfo(connectionId)
        e.presentation.isEnabled = isConnectionActive()
        if (info?.k8sMetadata != null) {
            e.presentation.description = "停止 Agent 运行并关闭 K8s 端口转发隧道"
        } else {
            e.presentation.description = DebugToolsBundle.message("action.stop")
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        stop()
    }

    /**
     * 当前连接只有仍处于 active 通道时才允许发送远端停止命令。
     */
    fun isConnectionActive(): Boolean {
        return ProjectState.getInstance(project).getConnectionInfo(connectionId)?.client?.isActive == true
    }

    /**
     * 向当前连接发送停止命令，若为 K8s 远程连接则联动停止端口转发隧道，连接数据保留在列表中。
     */
    fun stop() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.getConnectionInfo(connectionId)
        try {
            projectState.send(connectionId, ServerCloseRequestPacket())
            projectState.stopConnection(connectionId)
        } catch (ex: Exception) {
            Messages.showErrorDialog(project, ex.message, DebugToolsBundle.message("action.stop"))
        } finally {
            info?.k8sMetadata?.let { meta ->
                io.github.future0923.debug.tools.idea.k8s.service.K8sPortForwardManager.getInstance(project).stopTunnel(
                    podName = meta.podName,
                    localTcpPort = info.port,
                    targetName = meta.targetName,
                    namespace = meta.namespace,
                    context = meta.context,
                )
            }
        }
    }
}
