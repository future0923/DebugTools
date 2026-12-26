package io.github.future0923.debug.tools.idea.auth.action

import com.intellij.icons.AllIcons
import com.intellij.ide.DataManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.ex.CustomComponentAction
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.auth.service.IdeaAuthService
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.Cursor
import java.awt.FlowLayout
import java.awt.Point
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.JPanel

class IdeaAccountToolbarAction(
    private val project: Project,
) : DumbAwareAction(), CustomComponentAction {

    override fun createCustomComponent(presentation: com.intellij.openapi.actionSystem.Presentation, place: String): JComponent {
        return AccountToolbarComponent(project, place)
    }

    override fun actionPerformed(e: AnActionEvent) = Unit

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    private class AccountToolbarComponent(
        private val project: Project,
        private val place: String,
    ) : JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0)), Disposable {

        private val authService = IdeaAuthService.getInstance()
        private val iconLabel = JBLabel(AllIcons.General.User)
        private val textLabel = JBLabel()
        private val arrowLabel = JBLabel(AllIcons.General.ArrowDown)
        private val removeListener = authService.addListener { refresh() }

        init {
            isOpaque = false
            border = JBUI.Borders.empty(0, 8)
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            add(iconLabel)
            add(textLabel)
            add(arrowLabel)
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    val user = authService.user()
                    if (user == null) {
                        authService.startBrowserLogin(project)
                    } else {
                        showPopup(this@AccountToolbarComponent, project)
                    }
                }
            })
            refresh()
        }

        private fun refresh() {
            val user = authService.user()
            iconLabel.isVisible = true
            arrowLabel.isVisible = user != null
            textLabel.isVisible = user != null
            textLabel.text = authService.displayName()
            toolTipText = user?.email ?: DebugToolsBundle.message("auth.account.login")
            revalidate()
            repaint()
        }

        override fun dispose() {
            removeListener()
        }
    }

    companion object {
        const val PLACE = "toolbar@DebugToolsConnectionAccount"

        private fun showPopup(component: JComponent, project: Project) {
            val context = DataManager.getInstance().getDataContext(component)
            val popup = JBPopupFactory.getInstance()
                .createActionGroupPopup(
                    null,
                    IdeaAccountActionGroup(project),
                    context,
                    JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
                    false,
                )
            val location = calculatePopupLocation(component.height)
            popup.show(RelativePoint(component, location))
        }

        internal fun calculatePopupLocationForTest(componentHeight: Int): Point {
            return calculatePopupLocation(componentHeight)
        }

        private fun calculatePopupLocation(componentHeight: Int): Point {
            // 账号菜单使用 IDEA 平台动作弹窗，贴着账号入口左下方展开。
            return Point(0, componentHeight + JBUI.scale(4))
        }
    }
}
