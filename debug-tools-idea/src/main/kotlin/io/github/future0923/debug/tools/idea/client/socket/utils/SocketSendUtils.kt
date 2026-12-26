package io.github.future0923.debug.tools.idea.client.socket.utils

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.common.protocal.packet.request.ClearRunResultRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.DebugToolsToolWindowService

/**
 * Socket 发送辅助方法，统一处理后台发送、错误提示和 ToolWindow 引导。
 */
object SocketSendUtils {

    /**
     * 清理指定运行结果；这里失败可忽略，因为它只影响远端结果缓存。
     */
    fun clearRunResult(project: Project, connectionId: String, filedOffset: String?, traceOffset: String?) {
        if (DebugToolsStringUtils.isNotBlank(filedOffset)) {
            ApplicationManager.getApplication().executeOnPooledThread {
                val info = ProjectState.getInstance(project).getConnectionInfo(connectionId)
                if (info != null) {
                    try {
                        info.client.send(ClearRunResultRequestPacket(filedOffset, traceOffset))
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun sendAsync(project: Project, connectionId: String, packet: Packet) {
        sendAsync(project, connectionId, packet, null)
    }

    /**
     * 重连恢复类请求静默发送，失败时等待下一次连接恢复事件再次补领。
     */
    fun sendRecover(project: Project, connectionId: String, packet: Packet) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                ProjectState.getInstance(project).getConnectionInfo(connectionId)?.client?.send(packet)
            } catch (_: Exception) {
            }
        }
    }

    fun sendThrowException(project: Project, connectionId: String, packet: Packet) {
        sendThrowException(project, connectionId, packet, null)
    }

    /**
     * 同步发送，连接不存在时把异常抛给调用方处理。
     */
    fun sendThrowException(project: Project, connectionId: String, packet: Packet, runnable: Runnable?) {
        val info = ProjectState.getInstance(project).getConnectionInfo(connectionId) ?: throw NullPointerException("Connection not found: $connectionId")
        info.client.send(packet)
        runnable?.run()
    }

    /**
     * 在后台线程发送包，并把连接错误转成用户可见的对话框。
     */
    fun sendAsync(project: Project, connectionId: String, packet: Packet, successUiCallback: Runnable?) {
        val app = ApplicationManager.getApplication()
        app.executeOnPooledThread {
            val info = ProjectState.getInstance(project).getConnectionInfo(connectionId)
            if (info == null) {
                app.invokeLater {
                    Messages.showErrorDialog(
                        project,
                        DebugToolsBundle.message("dialog.error.connection.id.required"),
                        DebugToolsBundle.message("client.send.error.title"),
                    )
                    DebugToolsToolWindowService.getInstance(project).show()
                }
                return@executeOnPooledThread
            }
            try {
                info.client.send(packet)
                if (successUiCallback != null) {
                    app.invokeLater(successUiCallback)
                }
            } catch (e: Exception) {
                app.invokeLater {
                    Messages.showErrorDialog(
                        project,
                        DebugToolsBundle.message("client.send.socket.error.detail", e.message.orEmpty()),
                        DebugToolsBundle.message("client.send.error.title"),
                    )
                    DebugToolsToolWindowService.getInstance(project).show()
                }
            }
        }
    }
}
