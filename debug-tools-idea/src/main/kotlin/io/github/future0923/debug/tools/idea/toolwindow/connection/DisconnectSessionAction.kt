package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 断开连接列表中单个应用连接，只关闭当前卡片绑定的 client，保留连接数据。
 */
class DisconnectSessionAction(
    private val project: Project,
    private val connectionId: String,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.disconnect")
        templatePresentation.description = DebugToolsBundle.message("action.disconnect")
        templatePresentation.icon = DebugToolsIcons.Action.Disconnect
    }

    override fun update(e: AnActionEvent) {
        val info = ProjectState.getInstance(project).getConnectionInfo(connectionId)
        if (info?.k8sMetadata != null) {
            e.presentation.description = "断开连接并关闭 K8s 端口转发隧道 (释放本地端口)"
        } else {
            e.presentation.description = DebugToolsBundle.message("action.disconnect")
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        disconnect()
    }

    /**
     * 按 connectionId 断开 client，若为 K8s 远程连接则联动停止端口转发隧道。
     */
    fun disconnect() {
        val projectState = ProjectState.getInstance(project)
        val info = projectState.getConnectionInfo(connectionId)
        projectState.disconnectConnection(connectionId)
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
