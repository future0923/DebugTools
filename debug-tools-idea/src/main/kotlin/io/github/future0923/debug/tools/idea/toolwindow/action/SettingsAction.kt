package io.github.future0923.debug.tools.idea.toolwindow.action

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsSettingDialog
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * @author future0923
 */
class SettingsAction: DumbAwareAction(
    DebugToolsBundle.message("action.tool.settings.text"),
    DebugToolsBundle.message("action.tool.settings.text"),
    DebugToolsIcons.ToolWindow.Setting,
) {
    override fun actionPerformed(e: AnActionEvent) {
        DebugToolsSettingDialog.show(e.project)
    }
}
