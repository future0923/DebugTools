package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开连接管理页顶部的缓存清理菜单。
 */
class ClearCacheAction(
    private val project: Project,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.tool.clear.cache.text")
        templatePresentation.icon = DebugToolsIcons.Clear
    }

    override fun actionPerformed(e: AnActionEvent) {
        val component = e.inputEvent?.component ?: return
        ClearCacheMenu(project).show(component, 0, component.height)
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
