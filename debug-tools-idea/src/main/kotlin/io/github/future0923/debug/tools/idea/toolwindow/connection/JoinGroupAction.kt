package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开 DebugTools 交流群入口弹窗。
 */
class JoinGroupAction : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("toolwindow.connection.join.group.title")
        templatePresentation.description = DebugToolsBundle.message("toolwindow.connection.join.group.title")
        templatePresentation.icon = DebugToolsIcons.JoinGroup
    }

    override fun actionPerformed(e: AnActionEvent) {
        JoinGroupDialog(e.project).show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
