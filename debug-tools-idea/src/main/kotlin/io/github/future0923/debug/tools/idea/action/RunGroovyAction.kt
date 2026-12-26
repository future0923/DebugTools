package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFile
import io.github.future0923.debug.tools.common.protocal.packet.request.RunGroovyScriptRequestPacket
import io.github.future0923.debug.tools.idea.debugger.GroovyDebugService
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsDocumentUtil

/**
 * 将当前 Groovy 文件内容发送到 agent 执行。
 */
open class RunGroovyAction(private val debug: Boolean = false) : AnAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message(if (debug) "action.debug.groovy.text" else "action.run.groovy.text")
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val editor = event.getData(CommonDataKeys.EDITOR) ?: return
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return
        val projectState = ProjectState.getInstance(project)
        val connectionId = projectState.getGroovyConsoleConnectionId(file.path)
            ?: GroovyConsoleFile.parseConnectionId(editor.document.text)
                ?.takeIf { projectState.getConnectionInfo(it) != null }
                ?.also { projectState.bindGroovyConsoleConnection(file.path, it) }
        if (connectionId.isNullOrBlank()) {
            runWithSelectedConnection(event, file, editor.document.text)
            return
        }
        runGroovyScript(projectState, project, file, connectionId, editor.document.text)
    }

    private fun runWithSelectedConnection(event: AnActionEvent, file: VirtualFile, content: String) {
        val project = event.project ?: return
        val projectState = ProjectState.getInstance(project)
        when (val selection = ConnectionActionSelector.resolveSelection(projectState.getConnectionInfos())) {
            ConnectionActionSelector.Selection.None -> {
                Messages.showErrorDialog(
                    project,
                    DebugToolsBundle.message("error.groovy.console.connection.required"),
                    DebugToolsBundle.message("dialog.title.execution.failed")
                )
            }

            is ConnectionActionSelector.Selection.Direct -> {
                projectState.bindGroovyConsoleConnection(file.path, selection.info.connectionId)
                runGroovyScript(projectState, project, file, selection.info.connectionId, content)
            }

            is ConnectionActionSelector.Selection.Popup -> {
                ConnectionActionSelector.showConnectionPopup(
                    project,
                    event.dataContext,
                    selection.connections,
                ) { info ->
                    projectState.bindGroovyConsoleConnection(file.path, info.connectionId)
                    runGroovyScript(projectState, project, file, info.connectionId, content)
                }
            }
        }
    }

    private fun runGroovyScript(
        projectState: ProjectState,
        project: Project,
        file: VirtualFile,
        connectionId: String,
        content: String,
    ) {
        if (DebugToolsActionUtil.checkAttachSocketError(project, connectionId)) {
            return
        }
        val projectDefaultClassLoader = projectState.getDefaultClassLoader(connectionId)
        if (projectDefaultClassLoader == null) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("error.select.default.classloader"),
                DebugToolsBundle.message("dialog.title.execution.failed")
            )
            return
        }
        DebugToolsDocumentUtil.saveDocumentSafely(file)
        val packet = RunGroovyScriptRequestPacket()
        packet.script = content
        packet.identity = projectDefaultClassLoader.identity
        packet.connectionId = connectionId
        if (debug) {
            GroovyDebugService.debug(project, file, connectionId, packet)
        } else {
            SocketSendUtils.sendAsync(project, connectionId, packet)
        }
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val presentation = e.presentation
        if (e.project == null) {
            presentation.isEnabledAndVisible = false
            return
        }
        val file = e.getData(CommonDataKeys.PSI_FILE) ?: run {
            presentation.isEnabledAndVisible = false
            return
        }
        if ("Groovy".equals(file.fileType.name, ignoreCase = true)) {
            presentation.text = DebugToolsBundle.message(if (debug) "action.debug.groovy.text" else "action.run.groovy.text") + " '${file.name}'"
            presentation.isEnabledAndVisible = true
        } else {
            presentation.isEnabledAndVisible = false
        }
    }
}
