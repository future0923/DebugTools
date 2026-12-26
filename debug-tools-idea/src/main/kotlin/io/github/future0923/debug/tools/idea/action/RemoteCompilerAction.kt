package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.psi.PsiFile
import io.github.future0923.debug.tools.common.protocal.packet.request.RemoteCompilerHotDeployRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsDocumentUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.io.IOException

/**
 * 将当前 Java 文件源码发送到远端 agent 编译并热部署。
 */
class RemoteCompilerAction : AnAction() {

    init {
        templatePresentation.icon = DebugToolsIcons.Hotswap.RemoteCompiler
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val file = event.getData(CommonDataKeys.PSI_FILE) ?: return
        val projectState = ProjectState.getInstance(project)
        when (val selection = ConnectionActionSelector.resolveSelection(projectState.getConnectionInfos())) {
            ConnectionActionSelector.Selection.None -> DebugToolsActionUtil.showConnectionIdRequired(project)
            is ConnectionActionSelector.Selection.Direct -> remoteCompile(project, selection.info.connectionId, file)
            is ConnectionActionSelector.Selection.Popup -> ConnectionActionSelector.showConnectionPopup(
                project,
                event.dataContext,
                selection.connections,
            ) { info ->
                remoteCompile(project, info.connectionId, file)
            }
        }
    }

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
        if ("JAVA".equals(file.fileType.name, ignoreCase = true)) {
            presentation.text = DebugToolsBundle.message("action.remote.compiler.text") +
                " '${file.name}' " +
                DebugToolsBundle.message("action.remote.compiler.hot.deploy")
            presentation.isEnabledAndVisible = true
        } else {
            presentation.isEnabledAndVisible = false
        }
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    /**
     * 将当前 Java 源文件远程编译并热部署到指定连接。
     */
    private fun remoteCompile(project: Project, connectionId: String, file: PsiFile) {
        if (DebugToolsActionUtil.checkAttachSocketError(project, connectionId)) {
            return
        }
        val projectDefaultClassLoader = ProjectState.getInstance(project).getDefaultClassLoader(connectionId)
        if (projectDefaultClassLoader == null) {
            Messages.showErrorDialog(
                DebugToolsBundle.message("error.select.default.classloader"),
                DebugToolsBundle.message("dialog.title.execution.failed")
            )
            return
        }
        val virtualFile = file.virtualFile ?: return
        DebugToolsDocumentUtil.saveDocumentSafely(virtualFile)
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val content = DebugToolsReadAction.compute { VfsUtilCore.loadText(virtualFile) }
                val packet = buildRemoteCompilePacket(
                    connectionId = connectionId,
                    classLoaderIdentity = projectDefaultClassLoader.identity,
                    fileName = virtualFile.name,
                    content = content,
                ) ?: run {
                    ApplicationManager.getApplication().invokeLater {
                        Messages.showErrorDialog(
                            DebugToolsBundle.message("dialog.error.parse.package"),
                            DebugToolsBundle.message("dialog.title.execution.failed")
                        )
                    }
                    return@executeOnPooledThread
                }
                SocketSendUtils.sendAsync(project, connectionId, packet)
            } catch (_: IOException) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(
                        DebugToolsBundle.message("error.load.file"),
                        DebugToolsBundle.message("dialog.title.execution.failed")
                    )
                }
            }
        }
    }

    companion object {
        /**
         * 根据 Java 源码生成远程编译热部署请求，便于 action 和测试共用同一组包名解析规则。
         */
        internal fun buildRemoteCompilePacket(
            connectionId: String,
            classLoaderIdentity: String?,
            fileName: String,
            content: String,
        ): RemoteCompilerHotDeployRequestPacket? {
            val packageName = DebugToolsIdeaClassUtil.getPackageName(content) ?: return null
            val className = fileName.removeSuffix(".java")
            return RemoteCompilerHotDeployRequestPacket().apply {
                this.connectionId = connectionId
                this.identity = classLoaderIdentity
                add("$packageName.$className", content)
            }
        }
    }
}
