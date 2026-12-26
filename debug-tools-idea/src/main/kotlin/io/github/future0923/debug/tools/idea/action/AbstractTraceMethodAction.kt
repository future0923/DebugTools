package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import io.github.future0923.debug.tools.base.utils.DebugToolsClassUtils
import io.github.future0923.debug.tools.common.protocal.packet.request.ChangeTraceMethodRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 添加/取消方法 Trace 的公共右键动作。
 */
abstract class AbstractTraceMethodAction : AnAction() {

    /**
     * true 表示添加 Trace，false 表示取消 Trace。
     */
    protected abstract fun isAddTraceMethod(): Boolean

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = DebugToolsIdeaClassUtil.getCaretPsiMethod(e) != null
        if (isAddTraceMethod()) {
            e.presentation.text = DebugToolsBundle.message("action.trace.method.add.text")
            e.presentation.description = DebugToolsBundle.message("action.trace.method.add.description")
        } else {
            e.presentation.text = DebugToolsBundle.message("action.trace.method.cancel.text")
            e.presentation.description = DebugToolsBundle.message("action.trace.method.cancel.description")
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val file = e.getData(CommonDataKeys.PSI_FILE) ?: return
        val offset = editor.caretModel.offset
        val dataContext = e.dataContext
        val addTraceMethod = isAddTraceMethod()
        ApplicationManager.getApplication().executeOnPooledThread {
            val request = DebugToolsReadAction.compute {
                val psiMethod = PsiTreeUtil.getParentOfType(file.findElementAt(offset), PsiMethod::class.java)
                    ?: return@compute null
                val containingClass = psiMethod.containingClass ?: return@compute null
                val packet = ChangeTraceMethodRequestPacket()
                packet.trace = addTraceMethod
                packet.className = containingClass.qualifiedName
                packet.methodName = psiMethod.name
                packet.methodDescription = DebugToolsIdeaClassUtil.getMethodDescriptor(psiMethod)
                val qualifierMethod = DebugToolsClassUtils.getQualifierMethod(
                    packet.className,
                    packet.methodName,
                    packet.methodDescription
                )
                TraceMethodRequest(packet, qualifierMethod)
            } ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater {
                performTraceChange(project, dataContext, request.packet, request.qualifierMethod, addTraceMethod)
            }
        }
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    protected fun performTraceChange(
        project: Project,
        dataContext: DataContext,
        packet: ChangeTraceMethodRequestPacket,
        qualifierMethod: String,
        addTraceMethod: Boolean,
    ) {
        packet.trace = addTraceMethod
        val projectState = ProjectState.getInstance(project)
        val connections = projectState.getConnectionInfos()
        val selection = if (addTraceMethod) {
            TraceMethodConnectionSelector.resolveSelection(connections)
        } else {
            TraceMethodConnectionSelector.resolveSelectionByConnectionIds(
                connections,
                projectState.getTraceMethodConnectionIds(qualifierMethod)
            )
        }
        when (selection) {
            TraceMethodConnectionSelector.Selection.None -> DebugToolsActionUtil.showConnectionIdRequired(project)
            is TraceMethodConnectionSelector.Selection.Direct -> sendTraceRequest(
                project,
                selection.info.connectionId,
                packet,
                qualifierMethod,
                addTraceMethod
            )

            is TraceMethodConnectionSelector.Selection.Popup -> showConnectionPopup(
                project,
                dataContext,
                selection.connections,
                packet,
                qualifierMethod,
                addTraceMethod
            )
        }
    }

    private fun showConnectionPopup(
        project: Project,
        dataContext: DataContext,
        connections: List<ProjectState.ConnectionInfo>,
        packet: ChangeTraceMethodRequestPacket,
        qualifierMethod: String,
        addTraceMethod: Boolean,
    ) {
        ConnectionActionSelector.showConnectionPopup(project, dataContext, connections) { info ->
            sendTraceRequest(project, info.connectionId, packet, qualifierMethod, addTraceMethod)
        }
    }

    private fun sendTraceRequest(
        project: Project,
        connectionId: String,
        packet: ChangeTraceMethodRequestPacket,
        qualifierMethod: String,
        addTraceMethod: Boolean,
    ) {
        SocketSendUtils.sendAsync(project, connectionId, packet) {
            // Socket 发送成功后更新本地状态，并刷新行标记显示。
            if (addTraceMethod) {
                ProjectState.getInstance(project).addTraceMethod(qualifierMethod, connectionId)
            } else {
                ProjectState.getInstance(project).removeTraceMethod(qualifierMethod, connectionId)
            }
            DebugToolsPlatformCompat.restartCodeAnalyzer(project)
        }
    }

    private data class TraceMethodRequest(
        val packet: ChangeTraceMethodRequestPacket,
        val qualifierMethod: String,
    )
}
