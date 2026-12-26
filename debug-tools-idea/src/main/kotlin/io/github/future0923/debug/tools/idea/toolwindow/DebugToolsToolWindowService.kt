package io.github.future0923.debug.tools.idea.toolwindow

import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowManager
import io.github.future0923.debug.tools.base.constants.ProjectConstants
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokeSession
import io.github.future0923.debug.tools.idea.toolwindow.invoke.ReleasedMethodInvokeSession
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat

/**
 * @author future0923
 */
@Service(Service.Level.PROJECT)
class DebugToolsToolWindowService (
    private val project: Project
) {

    @Volatile
    private var panel: DebugToolsToolWindowPanel? = null

    private var toolWindow: ToolWindow? = null

    fun bind(panel: DebugToolsToolWindowPanel, toolWindow: ToolWindow) {
        this.panel = panel
        this.toolWindow = toolWindow
    }

    fun toolWindow(): ToolWindow? {
        return this.toolWindow
    }

    fun show(view: ToolWindowPageType = ToolWindowPageType.CONNECT) {
        activateToolWindow {
            panel?.showPage(view)
        }
    }

    fun openMethodTab(methodDataContext: MethodDataContext) {
        activateToolWindow {
            panel?.openMethodTab(methodDataContext)
        }
    }

    fun dockMethodSession(session: MethodInvokeSession, completed: (Boolean) -> Unit) {
        if (project.isDisposed) {
            completed(false)
            return
        }
        val targetToolWindow = toolWindow
            ?: ToolWindowManager.getInstance(project).getToolWindow(ProjectConstants.NAME)
        if (targetToolWindow == null) {
            val boundPanel = panel
            if (boundPanel == null) {
                completed(false)
            } else {
                boundPanel.dockMethodSession(session)
                completed(true)
            }
            return
        }
        targetToolWindow.activate {
            val boundPanel = panel
            if (project.isDisposed || boundPanel == null) {
                completed(false)
            } else {
                boundPanel.dockMethodSession(session)
                completed(true)
            }
        }
    }

    fun releaseMethodSession(sessionId: String): ReleasedMethodInvokeSession? {
        return panel?.releaseMethodSession(sessionId)
    }

    fun restoreMethodSession(released: ReleasedMethodInvokeSession) {
        panel?.restoreMethodSession(released)
    }

    fun restoreInvokeRecord(methodDataContext: MethodDataContext, record: InvokeRecordDTO) {
        activateToolWindow {
            panel?.restoreInvokeRecord(methodDataContext, record)
        }
    }

    private fun activateToolWindow(afterActivated: () -> Unit) {
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(ProjectConstants.NAME)
        if (toolWindow == null) {
            afterActivated()
            return
        }
        toolWindow.activate {
            afterActivated()
        }
    }

    companion object {
        fun getInstance(project: Project): DebugToolsToolWindowService =
            DebugToolsPlatformCompat.service(project, DebugToolsToolWindowService::class.java)
    }
}
