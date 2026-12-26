package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.awt.RelativePoint
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开远程服务连接菜单。
 */
class ConnectAction(
    private val project: Project,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.connect")
        templatePresentation.icon = DebugToolsIcons.Connect
    }

    override fun actionPerformed(e: AnActionEvent) {
        val component = e.inputEvent?.component ?: return
        var popup: JBPopup? = null
        val connectServerMenu = ConnectServerMenu(project, onCancel = { popup?.cancel() })
        popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(connectServerMenu, connectServerMenu.searchField)
            .setResizable(true)
            .setMovable(false)
            .setRequestFocus(true)
            .setCancelOnClickOutside(true)
            .setCancelOnOtherWindowOpen(true)
            .createPopup()
        popup.show(RelativePoint(component, java.awt.Point(0, component.height)))
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
