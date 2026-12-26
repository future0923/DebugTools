package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.dialog.AboutDialogWrapper
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开 About/Help 对话框。
 */
class HelpAction : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.help.text")
        templatePresentation.icon = DebugToolsIcons.Help
    }

    override fun actionPerformed(e: AnActionEvent) {
        AboutDialogWrapper(e.project).show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
