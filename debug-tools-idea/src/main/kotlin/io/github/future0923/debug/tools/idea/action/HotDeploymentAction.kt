package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbAwareAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.dialog.HotDeployDialogWrapper
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开 Java/资源热部署对话框。
 */
class HotDeploymentAction(
    private val connectionId: String,
    applicationName: String,
) : DumbAwareAction(
    DebugToolsBundle.message("action.hotswap.deployment.text"),
    applicationName,
    DebugToolsIcons.Hotswap.Deploy,
) {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.hotswap.deployment.text")
        templatePresentation.description = DebugToolsBundle.message("action.hotswap.deployment.description")
        templatePresentation.icon = DebugToolsIcons.Hotswap.Deploy
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        ApplicationManager.getApplication().runWriteAction {
            FileDocumentManager.getInstance().saveAllDocuments()
        }
        val hotDeployDialog = HotDeployDialogWrapper(project, connectionId)
        hotDeployDialog.show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
