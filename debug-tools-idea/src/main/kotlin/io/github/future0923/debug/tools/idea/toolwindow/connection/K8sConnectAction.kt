package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.k8s.ui.K8sTargetDialog
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 连接到 Kubernetes 目标微服务 Action。
 */
class K8sConnectAction(
    private val project: Project? = null,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.k8s.connect.title")
        templatePresentation.description = DebugToolsBundle.message("action.k8s.connect.desc")
        templatePresentation.icon = DebugToolsIcons.K8s
    }

    override fun actionPerformed(e: AnActionEvent) {
        val currentProject = project ?: e.project ?: return
        K8sTargetDialog(currentProject).show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
