package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.MethodInvokeOpenMode
import io.github.future0923.debug.tools.idea.toolwindow.DebugToolsToolWindowService
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext

/**
 * 按全局偏好将代码方法入口分发到工具窗口或独立弹窗。
 */
object MethodInvokePresenter {

    fun open(project: Project, methodDataContext: MethodDataContext) {
        open(
            mode = DebugToolsGlobalSettingState.getInstance().methodInvokeOpenMode,
            openToolWindow = {
                DebugToolsToolWindowService.getInstance(project).openMethodTab(methodDataContext)
            },
            openDialog = {
                val sessionService = MethodInvokeSessionService.getInstance(project)
                val session = sessionService.createSession(methodDataContext, MethodInvokeHostType.DIALOG)
                sessionService.showDialog(session)
            },
        )
    }

    /**
     * 将模式判断保持为无 UI 副作用的分支，便于聚焦测试入口路由。
     */
    internal fun open(
        mode: MethodInvokeOpenMode,
        openToolWindow: () -> Unit,
        openDialog: () -> Unit,
    ) {
        when (mode) {
            MethodInvokeOpenMode.TOOL_WINDOW -> openToolWindow()
            MethodInvokeOpenMode.DIALOG -> openDialog()
        }
    }
}
