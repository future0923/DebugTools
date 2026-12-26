package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBPanel
import com.intellij.ui.tabs.TabInfo
import com.intellij.ui.tabs.impl.JBEditorTabs
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayout
import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayoutListener
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import java.awt.BorderLayout
import java.awt.Component
import java.awt.GridBagLayout
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants

/**
 * @author future0923
 */
@Suppress("UnstableApiUsage")
class MethodInvokeMainPanel(
    private val project: Project,
) : JBPanel<MethodInvokeMainPanel>(BorderLayout()), Disposable, MethodInvokeTabPopupController, LocalizableUi {

    private val tabs = JBEditorTabs(project, this).apply {
        // 标记方法请求工作台的外层 Tab，便于测试和后续样式调整定位。
        name = REQUEST_TABS_NAME
        val popupActionGroup = createMethodInvokeTabPopupActionGroup(this@MethodInvokeMainPanel)
        setPopupGroup(popupActionGroup, "Tab Popup Group", true)
    }

    override var currentTabLayout = DebugToolsGlobalSettingState.getInstance().methodInvokeTabLayout
        private set
    private val emptyStatePanel = createEmptyStatePanel()
    private lateinit var emptyTitleLabel: JLabel
    private lateinit var emptyDescriptionLabel: JLabel
    private val tabMap = LinkedHashMap<String, SessionTabEntry>()
    private val sessionService = MethodInvokeSessionService.getInstance(project)
    private var tabsVisible = false

    init {
        // Settings 应用后即时覆盖当前工作台的临时布局选择。
        ApplicationManager.getApplication().messageBus.connect(this).subscribe(
            MethodInvokeTabLayoutListener.TOPIC,
            MethodInvokeTabLayoutListener { layout -> applyTabLayout(layout) },
        )
        applyTabLayout(currentTabLayout)
        add(emptyStatePanel, BorderLayout.CENTER)
    }

    fun openOrSelect(methodDataContext: MethodDataContext): MethodInvokePanel {
        val requestKey = methodDataContext.cacheKey
        val selectedEntry = targetTabKey()?.let(tabMap::get)
        val reusableEntry = selectedEntry?.takeIf { it.session.methodDataContext.cacheKey == requestKey }
            ?: tabMap.values.lastOrNull { it.session.methodDataContext.cacheKey == requestKey }
        if (reusableEntry != null) {
            tabs.select(reusableEntry.tabInfo, true)
            return reusableEntry.session.panel
        }

        val session = sessionService.createSession(methodDataContext, MethodInvokeHostType.TOOL_WINDOW)
        dockSession(session)
        return session.panel
    }

    /**
     * 将已有 Session 挂到新标签，允许同一方法存在多个独立调用页。
     */
    fun dockSession(session: MethodInvokeSession, preferredTitle: String? = null): MethodInvokePanel {
        tabMap[session.sessionId]?.let { existing ->
            tabs.select(existing.tabInfo, true)
            return session.panel
        }
        showTabs()
        val title = allocateTabTitle(session.methodDataContext.displayRequestName, preferredTitle)
        val tabInfo = TabInfo(session.panel).apply {
            setText(title)
            setTooltipText(session.methodDataContext.displayMethodSignature)
            setIcon(MethodInvokePanel.methodIcon(session.methodDataContext))
            setObject(session)
            isHidden = false
            setTabLabelActions(createTabLabelActions(session.sessionId), "Tab Actions")
        }
        val entry = SessionTabEntry(session, tabInfo, title)
        tabMap[session.sessionId] = entry
        tabs.addTab(tabInfo)
        tabs.select(tabInfo, true)
        tabs.setTabLabelActionsAutoHide(false)
        session.hostType = MethodInvokeHostType.TOOL_WINDOW
        session.panel.refreshTransferAction()
        return session.panel
    }

    /**
     * 从标签容器卸载 Session，但不释放 Panel，供弹出失败时恢复。
     */
    fun releaseSession(sessionId: String): ReleasedMethodInvokeSession? {
        val entry = tabMap.remove(sessionId) ?: return null
        tabs.removeTab(entry.tabInfo)
        if (tabMap.isEmpty()) {
            showEmptyState()
        }
        return ReleasedMethodInvokeSession(entry.session, entry.displayTitle)
    }

    fun restoreSession(released: ReleasedMethodInvokeSession) {
        dockSession(released.session, released.displayTitle)
    }

    override fun popOutSelectedSession() {
        targetTabKey()?.let { sessionId ->
            tabMap[sessionId]?.session?.let(sessionService::popOutSession)
        }
    }

    fun closeTab(sessionId: String) {
        val released = releaseSession(sessionId) ?: return
        sessionService.closeSession(released.session)
    }

    override fun closeSelectedTab() {
        targetTabKey()?.let(::closeTab)
    }

    override fun closeOtherTabs() {
        closeTabs(MethodInvokeTabCloseSelection.others(tabMap.keys.toList(), targetTabKey()))
    }

    override fun closeAllTabs() {
        closeTabs(tabMap.keys.toList())
    }

    override fun closeTabsToLeft() {
        closeTabs(MethodInvokeTabCloseSelection.leftOf(tabMap.keys.toList(), targetTabKey()))
    }

    override fun closeTabsToRight() {
        closeTabs(MethodInvokeTabCloseSelection.rightOf(tabMap.keys.toList(), targetTabKey()))
    }

    private fun closeTabs(keys: List<String>) {
        keys.forEach(::closeTab)
    }

    private fun targetTabKey(): String? {
        // 右键菜单打开期间优先使用鼠标命中的标签，避免误操作当前选中标签。
        val targetInfo = MethodInvokeTabCloseSelection.targetInfo(tabs.targetInfo, tabs.selectedInfo) ?: return null
        return keyOf(targetInfo)
    }

    private fun keyOf(tabInfo: TabInfo): String? {
        return tabMap.entries.firstOrNull { it.value.tabInfo == tabInfo }?.key
    }

    override val hasSelectedTab: Boolean
        get() = targetTabKey() != null

    override val hasClosableOtherTabs: Boolean
        get() = MethodInvokeTabCloseSelection.others(tabMap.keys.toList(), targetTabKey()).isNotEmpty()

    override val hasClosableTabsToLeft: Boolean
        get() = MethodInvokeTabCloseSelection.leftOf(tabMap.keys.toList(), targetTabKey()).isNotEmpty()

    override val hasClosableTabsToRight: Boolean
        get() = MethodInvokeTabCloseSelection.rightOf(tabMap.keys.toList(), targetTabKey()).isNotEmpty()

    override val hasAnyTabs: Boolean
        get() = tabMap.isNotEmpty()

    override val canPopOutSelectedTab: Boolean
        get() = targetTabKey()?.let(tabMap::get)?.session?.let { !it.transferring && !it.disposed } == true

    override fun applyTabLayout(layout: MethodInvokeTabLayout) {
        currentTabLayout = layout
        tabs.presentation.setSingleRow(MethodInvokeTabCloseSelection.singleRowFlag(layout))
        tabs.revalidate()
        tabs.repaint()
    }

    override fun refreshBundle() {
        tabs.setPopupGroup(createMethodInvokeTabPopupActionGroup(this@MethodInvokeMainPanel), "Tab Popup Group", true)
        if (::emptyTitleLabel.isInitialized) {
            emptyTitleLabel.text = DebugToolsBundle.message("toolwindow.invoke.empty.title")
        }
        if (::emptyDescriptionLabel.isInitialized) {
            emptyDescriptionLabel.text = DebugToolsBundle.message("toolwindow.invoke.empty.description")
        }
        tabMap.values.forEach { refreshTabLabelActions(it) }
        tabMap.values
            .map { it.session.panel }
            .forEach { it.refreshBundle() }
        revalidate()
        repaint()
    }

    override fun closeActiveTabPopup() {
        // JBEditorTabs 没有公开的活动弹窗访问器；动作执行后平台会自行关闭当前 popup。
    }

    override fun dispose() {
        val all = tabMap.values.toList()
        tabMap.clear()
        all.forEach { entry ->
            tabs.removeTab(entry.tabInfo)
            sessionService.closeSession(entry.session)
        }
        showEmptyState()
    }

    /**
     * 页签关闭按钮的 Presentation 创建后会缓存文案，语言切换时重建动作组。
     */
    private fun refreshTabLabelActions(entry: SessionTabEntry) {
        entry.tabInfo.setTabLabelActions(createTabLabelActions(entry.session.sessionId), "Tab Actions")
    }

    private fun createTabLabelActions(sessionId: String): DefaultActionGroup {
        val closeAction = object : AnAction(
            DebugToolsBundle.message("toolwindow.invoke.tab.close"),
            DebugToolsBundle.message("toolwindow.invoke.tab.close"),
            AllIcons.Actions.Close,
        ) {
            override fun actionPerformed(e: AnActionEvent) {
                closeTab(sessionId)
            }

            override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
        }
        return DefaultActionGroup(closeAction)
    }

    private fun allocateTabTitle(baseTitle: String, preferredTitle: String?): String {
        val occupied = tabMap.values.mapTo(linkedSetOf()) { it.displayTitle }
        if (!preferredTitle.isNullOrBlank() && preferredTitle !in occupied) {
            return preferredTitle
        }
        if (baseTitle !in occupied) {
            return baseTitle
        }
        var suffix = 2
        while ("$baseTitle ($suffix)" in occupied) {
            suffix++
        }
        return "$baseTitle ($suffix)"
    }

    /**
     * 初始没有请求标签时显示轻量空态，避免工具窗口中央留白。
     */
    private fun createEmptyStatePanel(): JPanel {
        val content = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }
        content.add(JLabel(DebugToolsBundle.message("toolwindow.invoke.empty.title"), SwingConstants.CENTER).apply {
            emptyTitleLabel = this
            alignmentX = Component.CENTER_ALIGNMENT
            font = font.deriveFont(font.style or java.awt.Font.BOLD, font.size2D + 2f)
        })
        content.add(Box.createVerticalStrut(8))
        content.add(JLabel(DebugToolsBundle.message("toolwindow.invoke.empty.description"), SwingConstants.CENTER).apply {
            emptyDescriptionLabel = this
            alignmentX = Component.CENTER_ALIGNMENT
            foreground = com.intellij.ui.JBColor.GRAY
        })

        return JBPanel<JBPanel<*>>(GridBagLayout()).apply {
            border = JBUI.Borders.empty(24)
            add(content)
        }
    }

    private fun showTabs() {
        if (tabsVisible) {
            return
        }
        remove(emptyStatePanel)
        add(tabs.component, BorderLayout.CENTER)
        tabsVisible = true
        revalidate()
        repaint()
    }

    private fun showEmptyState() {
        if (!tabsVisible) {
            return
        }
        remove(tabs.component)
        add(emptyStatePanel, BorderLayout.CENTER)
        tabsVisible = false
        revalidate()
        repaint()
    }

    private companion object {
        const val REQUEST_TABS_NAME = "method-request-tabs"
    }

    private data class SessionTabEntry(
        val session: MethodInvokeSession,
        val tabInfo: TabInfo,
        val displayTitle: String,
    )
}

data class ReleasedMethodInvokeSession(
    val session: MethodInvokeSession,
    val displayTitle: String,
)
