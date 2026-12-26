package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开作者赞赏弹窗。
 */
class AppreciationAction : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("toolwindow.connection.appreciation.title")
        templatePresentation.description = DebugToolsBundle.message("toolwindow.connection.appreciation.title")
        templatePresentation.icon = DebugToolsIcons.Appreciation
    }

    override fun actionPerformed(e: AnActionEvent) {
        AppreciationDialog(e.project).show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
