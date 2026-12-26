package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import io.github.future0923.debug.tools.common.protocal.packet.request.ResourceHotDeployRequestPacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsDocumentUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.io.IOException

/**
 * 将当前非 Java 文件热部署到已选择的默认 ClassLoader。
 */
class DeployResourceAction : AnAction() {

    init {
        templatePresentation.icon = DebugToolsIcons.Hotswap.Publish
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val virtualFile = e.getData(CommonDataKeys.VIRTUAL_FILE)
            ?: e.getData(CommonDataKeys.PSI_FILE)?.virtualFile
            ?: return
        if (!isSupportedFile(virtualFile)) {
            return
        }
        val projectState = ProjectState.getInstance(project)
        when (val selection = ConnectionActionSelector.resolveSelection(projectState.getConnectionInfos())) {
            ConnectionActionSelector.Selection.None -> DebugToolsActionUtil.showConnectionIdRequired(project)
            is ConnectionActionSelector.Selection.Direct -> deployResource(project, selection.info.connectionId, virtualFile)
            is ConnectionActionSelector.Selection.Popup -> ConnectionActionSelector.showConnectionPopup(
                project,
                e.dataContext,
                selection.connections,
            ) { info ->
                deployResource(project, info.connectionId, virtualFile)
            }
        }
    }

    override fun update(e: AnActionEvent) {
        val presentation = e.presentation
        if (e.project == null) {
            presentation.isEnabledAndVisible = false
            return
        }
        val virtualFile = e.getData(CommonDataKeys.VIRTUAL_FILE)
            ?: e.getData(CommonDataKeys.PSI_FILE)?.virtualFile
            ?: run {
                presentation.isEnabledAndVisible = false
                return
            }
        if (!isSupportedFile(virtualFile)) {
            presentation.isEnabledAndVisible = false
            return
        }
        val project = e.project ?: return
        val canDeploy = DebugToolsReadAction.compute {
            ModuleUtilCore.findModuleForFile(virtualFile, project) != null &&
                ProjectFileIndex.getInstance(project).getSourceRootForFile(virtualFile) != null
        }
        if (!canDeploy) {
            presentation.isEnabledAndVisible = false
            return
        }
        presentation.text = DebugToolsBundle.message("action.deploy.file.text") +
            " '${virtualFile.name}' " +
            DebugToolsBundle.message("action.deploy.file.description")
        presentation.isEnabledAndVisible = true
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    /**
     * 将当前文件作为资源热部署到指定连接，避免多应用场景误发到旧的默认应用。
     */
    private fun deployResource(project: Project, connectionId: String, virtualFile: VirtualFile) {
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
        DebugToolsDocumentUtil.saveDocumentSafely(virtualFile)
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val resource = DebugToolsReadAction.compute {
                    val sourceRootForFile = ProjectFileIndex.getInstance(project).getSourceRootForFile(virtualFile)
                        ?: return@compute null
                    val filePath = VfsUtilCore.getRelativePath(virtualFile, sourceRootForFile, '/') ?: return@compute null
                    filePath to virtualFile.contentsToByteArray()
                } ?: run {
                    ApplicationManager.getApplication().invokeLater {
                        Messages.showErrorDialog(
                            DebugToolsBundle.message("action.deploy.file.unavailable", virtualFile.name),
                            DebugToolsBundle.message("dialog.title.execution.failed")
                        )
                    }
                    return@executeOnPooledThread
                }
                val packet = ResourceHotDeployRequestPacket().apply {
                    this.connectionId = connectionId
                    this.identity = projectDefaultClassLoader.identity
                    add(resource.first, resource.second)
                }
                SocketSendUtils.sendAsync(project, connectionId, packet)
            } catch (ex: IOException) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(
                        DebugToolsBundle.message("error.load.file"),
                        DebugToolsBundle.message("dialog.title.execution.failed")
                    )
                }
            }
        }
    }

    private fun isSupportedFile(file: VirtualFile): Boolean {
        return !file.isDirectory && !"JAVA".equals(file.fileType.name, ignoreCase = true)
    }
}
