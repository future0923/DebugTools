package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import io.github.future0923.debug.tools.common.protocal.packet.request.ServerCloseRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 从连接管理列表删除当前连接记录，并同步释放对应的 client 资源。
 */
class DeleteConnectionAction(
    private val project: Project,
    private val connectionId: String,
    private val title: String,
    private val confirmDelete: (Project, String) -> Boolean = { currentProject, currentTitle ->
        Messages.showOkCancelDialog(
            currentProject,
            DebugToolsBundle.message("toolwindow.connection.delete.confirm.message", currentTitle),
            DebugToolsBundle.message("toolwindow.connection.delete.confirm.title"),
            DebugToolsBundle.message("action.delete"),
            DebugToolsBundle.message("action.cancel"),
            Messages.getQuestionIcon(),
        ) == Messages.OK
    },
) : DumbAwareAction(
    DebugToolsBundle.message("toolwindow.connection.delete"),
    DebugToolsBundle.message("toolwindow.connection.delete"),
    DebugToolsIcons.Action.Remove,
) {

    override fun actionPerformed(e: AnActionEvent) {
        if (!confirmDelete(project, title)) {
            return
        }
        val projectState = ProjectState.getInstance(project)
        val info = projectState.getConnectionInfo(connectionId)
        info?.k8sMetadata?.let { meta ->
            io.github.future0923.debug.tools.idea.k8s.service.K8sPortForwardManager.getInstance(project).stopTunnel(
                podName = meta.podName,
                localTcpPort = info.port,
                targetName = meta.targetName,
                namespace = meta.namespace,
                context = meta.context,
            )
        }
        info?.takeIf { it.client.isActive }?.let {
            runCatching {
                // 删除仍在线的连接时先停掉目标 JVM 内的 agent，避免旧端口截走下一次 attach。
                projectState.send(connectionId, ServerCloseRequestPacket())
            }
        }
        projectState.closeConnection(connectionId)
    }
}
