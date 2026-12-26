package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.wsl.WslAutoAttachService

/**
 * 使用卡片中保留的连接参数重新建立本地附着或远程连接。
 */
class ReconnectSessionAction(
    private val project: Project,
    private val connectionId: String,
    private val localReconnect: (ProjectState.ConnectionInfo) -> Unit = { info ->
        reconnectLocal(project, info)
    },
    private val remoteReconnect: (ProjectState.ConnectionInfo) -> Unit = { info ->
        DebugToolsAttachUtils.attachRemote(project, info.host, info.port, info.httpPort, info.remark)
    },
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.reconnect")
        templatePresentation.description = DebugToolsBundle.message("action.reconnect")
        templatePresentation.icon = AllIcons.Actions.Refresh
    }

    override fun update(e: AnActionEvent) {
        val info = ProjectState.getInstance(project).getConnectionInfo(connectionId)
        if (info?.k8sMetadata != null) {
            e.presentation.description = "重新建立 K8s 端口转发隧道并连接调试"
        } else {
            e.presentation.description = DebugToolsBundle.message("action.reconnect")
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        reconnect()
    }

    /**
     * WSL 回到原启动会话核验身份；Local 解析当前 PID，Remote/K8s 按各自网络连接方式恢复。
     */
    fun reconnect() {
        val info = ProjectState.getInstance(project).getConnectionInfo(connectionId) ?: return
        info.wslMetadata?.let {
            WslAutoAttachService.getInstance(project).reconnect(it.startupId)
            return
        }
        if (info.source == ProjectState.ConnectionSource.LOCAL) {
            localReconnect(info)
            return
        }
        val k8sMeta = info.k8sMetadata
        if (k8sMeta != null) {
            reconnectK8s(project, info, k8sMeta)
            return
        }
        remoteReconnect(info)
    }

    private companion object {
        /**
         * 应用重启后旧 PID 会失效，重连时先按应用名在当前 JVM 列表中寻找新 PID。
         */
        fun reconnectLocal(project: Project, info: ProjectState.ConnectionInfo) {
            when (
                val target = DebugToolsAttachUtils.resolveLocalReconnectTarget(
                    oldPid = info.pid,
                    applicationName = info.applicationName,
                    descriptors = DebugToolsAttachUtils.vmList(project),
                )
            ) {
                is DebugToolsAttachUtils.LocalReconnectTarget.Resolved -> {
                    DebugToolsAttachUtils.attachLocal(
                        project,
                        target.pid,
                        target.applicationName,
                        DebugToolsGlobalSettingState.getInstance().loadAgentPath(project),
                        null,
                    )
                }
                DebugToolsAttachUtils.LocalReconnectTarget.NotFound -> {
                    DebugToolsNotifierUtil.notifyError(
                        project,
                        DebugToolsBundle.message("attach.reconnect.local.not.found", info.applicationName)
                    )
                }
                DebugToolsAttachUtils.LocalReconnectTarget.Ambiguous -> {
                    DebugToolsNotifierUtil.notifyError(
                        project,
                        DebugToolsBundle.message("attach.reconnect.local.ambiguous", info.applicationName)
                    )
                }
            }
        }

        fun reconnectK8s(project: Project, info: ProjectState.ConnectionInfo, k8sMeta: ProjectState.K8sConnectionMetadata) {
            val portForwardManager = io.github.future0923.debug.tools.idea.k8s.service.K8sPortForwardManager.getInstance(project)
            val existingSession = portForwardManager.findSession(
                context = k8sMeta.context,
                namespace = k8sMeta.namespace,
                podName = k8sMeta.podName,
                targetName = k8sMeta.targetName,
                localTcpPort = info.port,
            )
            if (existingSession != null) {
                val actualTcp = existingSession.localTcpPort
                val actualHttp = existingSession.localHttpPort
                if (actualTcp != info.port) {
                    ProjectState.getInstance(project).closeConnection(info.connectionId)
                }
                DebugToolsAttachUtils.attachRemote(
                    project = project,
                    host = info.host,
                    tcpPort = actualTcp,
                    httpPort = actualHttp,
                    remark = info.remark,
                    k8sMetadata = k8sMeta,
                )
                return
            }
            com.intellij.openapi.progress.ProgressManager.getInstance().run(
                object : com.intellij.openapi.progress.Task.Backgroundable(project, "Re-establishing K8s Tunnel...", true) {
                    override fun run(indicator: com.intellij.openapi.progress.ProgressIndicator) {
                        try {
                            indicator.text = "Starting port-forward tunnel for ${k8sMeta.podName}..."
                            val session = portForwardManager.startTunnel(
                                context = k8sMeta.context,
                                namespace = k8sMeta.namespace,
                                podName = k8sMeta.podName,
                                targetName = k8sMeta.targetName,
                                localTcp = info.port,
                                remoteTcp = k8sMeta.remoteTcpPort,
                                localHttp = info.httpPort ?: k8sMeta.remoteHttpPort,
                                remoteHttp = k8sMeta.remoteHttpPort,
                                autoAllocateLocalPorts = true,
                            )
                            indicator.text = "Connecting DebugTools client..."
                            com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                                if (session.localTcpPort != info.port) {
                                    ProjectState.getInstance(project).closeConnection(info.connectionId)
                                }
                                DebugToolsAttachUtils.attachRemote(
                                    project = project,
                                    host = info.host,
                                    tcpPort = session.localTcpPort,
                                    httpPort = session.localHttpPort,
                                    remark = info.remark,
                                    k8sMetadata = k8sMeta,
                                )
                            }
                        } catch (e: Exception) {
                            DebugToolsNotifierUtil.notifyError(project, "Failed to reconnect K8s tunnel: ${e.message}")
                        }
                    }
                }
            )
        }
    }
}
