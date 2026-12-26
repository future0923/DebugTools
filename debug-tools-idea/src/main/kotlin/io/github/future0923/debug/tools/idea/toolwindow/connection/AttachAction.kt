package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.Component
import java.awt.GraphicsEnvironment
import java.awt.MouseInfo
import java.awt.Point

/**
 * 打开本地 JVM attach 弹窗。
 */
class AttachAction(
    private val project: Project,
) : DumbAwareAction() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.attach")
        templatePresentation.icon = DebugToolsIcons.Add
    }

    override fun actionPerformed(e: AnActionEvent) {
        showPopup(project, e.inputEvent?.component)
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    /**
     * 按当前鼠标位置展示 attach 弹窗。
     */
    private fun showPopup(project: Project, component: Component?) {
        val popup = AttachServerPopup(project)
        popup.show(popupLocation(component))
    }

    /**
     * 优先贴近鼠标展示；无鼠标环境下退回到触发组件左下角。
     */
    private fun popupLocation(component: Component?): Point {
        pointerLocation()?.let { return it }
        if (component != null && component.isShowing) {
            return component.locationOnScreen.apply {
                x += component.width
                y += component.height
            }
        }
        return Point(0, 0)
    }

    private fun pointerLocation(): Point? {
        if (GraphicsEnvironment.isHeadless()) {
            return null
        }
        return MouseInfo.getPointerInfo()?.location?.apply {
            x += 10
            y -= 10
        }
    }
}
