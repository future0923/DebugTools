package io.github.future0923.debug.tools.idea.toolwindow

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBPanel
import com.intellij.util.IconUtil
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsLanguageListener
import io.github.future0923.debug.tools.idea.toolwindow.action.HttpUrlSearchGotoAction
import io.github.future0923.debug.tools.idea.toolwindow.action.SettingsAction
import io.github.future0923.debug.tools.idea.toolwindow.connection.ConnectionManagementPanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokeMainPanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokePanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokeSession
import io.github.future0923.debug.tools.idea.toolwindow.invoke.ReleasedMethodInvokeSession
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel
import io.github.future0923.debug.tools.idea.toolwindow.sql.SqlHistoryPanel
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.BorderLayout
import java.awt.CardLayout
import javax.swing.Icon
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * 左侧页面工具栏和右侧 CardLayout 内容区。
 * 页面按钮使用 ToggleAction，选中高亮由 IDE 原生 Toggleable 渲染，无需手绘图标。
 */
class DebugToolsToolWindowPanel(
    project: Project,
) : SimpleToolWindowPanel(false, false), Disposable, LocalizableUi {

    private val cardLayout = CardLayout()
    private val contentPanel = JBPanel<JBPanel<*>>(cardLayout)
    private val connectionPanel = ConnectionManagementPanel(project) { applicationName ->
        openSqlHistory(applicationName)
    }
    private val methodInvokePanel = MethodInvokeMainPanel(project)
    private val invokeRecordPanel = InvokeRecordPanel(project)
    private val sqlHistoryPanel = SqlHistoryPanel(project)

    @Volatile
    var currentPage: ToolWindowPageType = ToolWindowPageType.CONNECT
        private set

    private var pageToolbar: ActionToolbar
    private lateinit var pageNavigationPanel: JPanel

    init {
        Disposer.register(this, connectionPanel)
        Disposer.register(this, methodInvokePanel)
        Disposer.register(this, invokeRecordPanel)
        Disposer.register(this, sqlHistoryPanel)
        ApplicationManager.getApplication().messageBus.connect(this).subscribe(
            DebugToolsLanguageListener.TOPIC,
            DebugToolsLanguageListener { refreshBundle() }
        )

        contentPanel.apply {
            name = CONTENT_PANEL_NAME
            border = JBUI.Borders.empty(CONTENT_TOP_INSET, CONTENT_LEFT_INSET, CONTENT_BOTTOM_INSET, CONTENT_RIGHT_INSET)
            add(connectionPanel, ToolWindowPageType.CONNECT.id)
            add(methodInvokePanel, ToolWindowPageType.INVOKE.id)
            add(invokeRecordPanel, ToolWindowPageType.RECORD.id)
            add(sqlHistoryPanel, ToolWindowPageType.SQL_HISTORY.id)
        }

        pageToolbar = createPageToolbar()
        setContent(createRootPanel())
        showPage(ToolWindowPageType.CONNECT)
    }

    fun openMethodTab(methodDataContext: MethodDataContext): MethodInvokePanel {
        showPage(ToolWindowPageType.INVOKE)
        return methodInvokePanel.openOrSelect(methodDataContext)
    }

    fun dockMethodSession(session: MethodInvokeSession): MethodInvokePanel {
        showPage(ToolWindowPageType.INVOKE)
        return methodInvokePanel.dockSession(session)
    }

    fun releaseMethodSession(sessionId: String): ReleasedMethodInvokeSession? {
        return methodInvokePanel.releaseSession(sessionId)
    }

    fun restoreMethodSession(released: ReleasedMethodInvokeSession) {
        showPage(ToolWindowPageType.INVOKE)
        methodInvokePanel.restoreSession(released)
    }

    fun restoreInvokeRecord(methodDataContext: MethodDataContext, record: InvokeRecordDTO) {
        openMethodTab(methodDataContext).restoreFromRecord(record)
    }

    fun openSqlHistory(applicationName: String) {
        showPage(ToolWindowPageType.SQL_HISTORY)
        sqlHistoryPanel.showApplicationHistory(applicationName)
    }

    fun showPage(pageType: ToolWindowPageType) {
        // 页面未变化时不重复刷新 toolbar，避免 action update 会话被无意义排队。
        if (currentPage == pageType) {
            return
        }
        currentPage = pageType
        if (pageType == ToolWindowPageType.RECORD) {
            invokeRecordPanel.refreshRecords()
        }
        cardLayout.show(contentPanel, pageType.id)
    }

    private fun createPageToolbar(): ActionToolbar {
        val pageActions = listOf(
            PageToggleAction(
                pageType = ToolWindowPageType.CONNECT,
                icon = IconUtil.resizeSquared(DebugToolsIcons.ToolWindow.ConnectInfo,20),
                tooltip = DebugToolsBundle.message("toolwindow.nav.connect"),
            ),
            PageToggleAction(
                pageType = ToolWindowPageType.INVOKE,
                icon = IconUtil.resizeSquared(DebugToolsIcons.ToolWindow.Invoke,20),
                tooltip = DebugToolsBundle.message("toolwindow.nav.invoke"),
            ),
            PageToggleAction(
                pageType = ToolWindowPageType.RECORD,
                icon = IconUtil.resizeSquared(DebugToolsIcons.ToolWindow.History,20),
                tooltip = DebugToolsBundle.message("toolwindow.record.title"),
            ),
            PageToggleAction(
                pageType = ToolWindowPageType.SQL_HISTORY,
                icon = IconUtil.resizeSquared(DebugToolsIcons.ToolWindow.Database,20),
                tooltip = DebugToolsBundle.message("toolwindow.nav.sql.history"),
            ),
        )
        val group = DefaultActionGroup().apply {
            pageActions.forEach { add(it) }
            addSeparator()
            add(SettingsAction())
            add(HttpUrlSearchGotoAction())
        }
        return ActionManager.getInstance().createActionToolbar(ACTION_PLACE, group, false).apply {
            targetComponent = contentPanel
            minimumButtonSize = JBUI.size(32, 32)
            component.name = PAGE_TOOLBAR_NAME
            component.putClientProperty(
                PAGE_ACTION_CLASSES_PROPERTY,
                listOf(
                    PageToggleAction::class.java.name,
                    SettingsAction::class.java.name,
                    HttpUrlSearchGotoAction::class.java.name,
                )
            )
            component.putClientProperty(
                PAGE_TYPES_PROPERTY,
                ToolWindowPageType.entries.map { it.id }
            )
            component.putClientProperty(
                PAGE_ACTIONS_PROPERTY,
                pageActions
            )
        }
    }

    /**
     * 创建工具窗口根面板，只承载页面切换区和页面内容。
     */
    private fun createRootPanel(): JBPanel<*> {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.empty()
            add(createWorkspacePanel(), BorderLayout.CENTER)
        }
    }

    /**
     * 左侧竖向页面工具栏独立于右侧页面，右侧页面自行管理自己的顶部区域。
     */
    private fun createWorkspacePanel(): JPanel {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.empty()
            add(
                JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    name = PAGE_NAVIGATION_PANEL_NAME
                    border = JBUI.Borders.emptyTop(PAGE_TOOLBAR_TOP_INSET)
                    add(pageToolbar.component, BorderLayout.NORTH)
                    pageNavigationPanel = this
                },
                BorderLayout.WEST,
            )
            add(
                JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    add(contentPanel, BorderLayout.CENTER)
                },
                BorderLayout.CENTER,
            )
        }
    }

    override fun refreshBundle() {
        val newToolbar = createPageToolbar()
        if (::pageNavigationPanel.isInitialized) {
            pageNavigationPanel.remove(pageToolbar.component)
            pageToolbar = newToolbar
            pageNavigationPanel.add(pageToolbar.component, BorderLayout.NORTH)
        } else {
            pageToolbar = newToolbar
        }
        listOf(connectionPanel, methodInvokePanel, invokeRecordPanel, sqlHistoryPanel)
            .filterIsInstance<LocalizableUi>()
            .forEach { it.refreshBundle() }
        revalidate()
        repaint()
    }

    private fun createPlaceholder(text: String): JBPanel<*> {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            add(JLabel(text).apply { foreground = JBColor.GRAY }, BorderLayout.NORTH)
        }
    }

    override fun dispose() = Unit

    /**
     * 页面页签 ToggleAction：isSelected 驱动 IDE 原生方块高亮，setSelected 切换页面。
     */
    private inner class PageToggleAction(
        private val pageType: ToolWindowPageType,
        icon: Icon,
        tooltip: String,
    ) : ToggleAction(tooltip, tooltip, icon) {

        override fun isSelected(e: AnActionEvent): Boolean = currentPage == pageType

        override fun setSelected(e: AnActionEvent, state: Boolean) {
            if (state) showPage(pageType)
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
    }

    private companion object {
        const val ACTION_PLACE = "toolbar@DebugToolsToolWindow"
        const val PAGE_BUTTON_SIZE = 24
        const val PAGE_TOOLBAR_TOP_INSET = 4
        const val CONTENT_PANEL_NAME = "debug-tools-content-panel"
        const val PAGE_TOOLBAR_NAME = "debug-tools-page-toolbar"
        const val PAGE_ACTION_CLASSES_PROPERTY = "debug-tools-page-action-classes"
        const val PAGE_ACTIONS_PROPERTY = "debug-tools-page-actions"
        const val PAGE_TYPES_PROPERTY = "debug-tools-page-types"
        const val PAGE_NAVIGATION_PANEL_NAME = "debug-tools-page-navigation-panel"
        const val CONTENT_TOP_INSET = 4
        const val CONTENT_LEFT_INSET = 4
        const val CONTENT_RIGHT_INSET = 12
        const val CONTENT_BOTTOM_INSET = 12
    }
}
