package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.notifyHeaderSettingsChanged
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTableMode
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 打开连接管理页的全局 Header 设置入口，保存后通知列表刷新展示。
 */
class GlobalHeaderAction(
    private val project: Project,
    private val afterSave: () -> Unit,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("toolwindow.connection.header.global")
        templatePresentation.description = DebugToolsBundle.message("toolwindow.connection.header.global")
        templatePresentation.icon = DebugToolsIcons.HttpMethod.Http
    }

    override fun actionPerformed(e: AnActionEvent) {
        showGlobalHeaderDialog()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    /**
     * 使用全局配置初始化 Header 表格，确认后覆盖保存全局 Header。
     */
    private fun showGlobalHeaderDialog() {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        HeaderSettingsDialog(
            project = project,
            titleText = DebugToolsBundle.message("toolwindow.connection.header.global.title"),
            initialHeaders = linkedMapOf<String, String>().apply { putAll(settingState.globalHeader) },
            saveNotificationKey = "global.param.panel.notification.header.save",
            mode = HeaderTableMode.PROJECT_SETTINGS,
        ) { headers ->
            settingState.clearGlobalHeaderCache()
            headers.forEach { (key, value) -> settingState.putGlobalHeader(key, value) }
            notifyHeaderSettingsChanged()
            afterSave()
        }.show()
    }
}
