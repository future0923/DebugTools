package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayout
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import javax.swing.Icon

/**
 * 方法调用工作台页签右键菜单回调，避免菜单 action 直接持有主面板细节。
 */
internal interface MethodInvokeTabPopupController {
    val currentTabLayout: MethodInvokeTabLayout
    val hasSelectedTab: Boolean
    val hasClosableOtherTabs: Boolean
    val hasClosableTabsToLeft: Boolean
    val hasClosableTabsToRight: Boolean
    val hasAnyTabs: Boolean
    val canPopOutSelectedTab: Boolean

    fun popOutSelectedSession()
    fun closeSelectedTab()
    fun closeOtherTabs()
    fun closeAllTabs()
    fun closeTabsToLeft()
    fun closeTabsToRight()
    fun applyTabLayout(layout: MethodInvokeTabLayout)
    fun closeActiveTabPopup()
}

/**
 * 创建页签右键菜单，关闭类操作只处理当前工作台内的请求页。
 */
internal fun createMethodInvokeTabPopupActionGroup(
    controller: MethodInvokeTabPopupController,
): DefaultActionGroup {
    return DefaultActionGroup().apply {
        add(PopOutSelectedTabAction(controller))
        addSeparator()
        add(CloseSelectedTabAction(controller))
        add(CloseOtherTabsAction(controller))
        add(CloseAllTabsAction(controller))
        addSeparator()
        add(CloseTabsToLeftAction(controller))
        add(CloseTabsToRightAction(controller))
        addSeparator()
        add(TabLayoutActionGroup(controller))
    }
}

private class PopOutSelectedTabAction(
    private val controller: MethodInvokeTabPopupController,
) : AnAction(
    DebugToolsBundle.message("toolwindow.invoke.action.pop.out"),
    DebugToolsBundle.message("toolwindow.invoke.action.pop.out"),
    DebugToolsIcons.Action.PopOut,
) {
    override fun actionPerformed(e: AnActionEvent) {
        controller.popOutSelectedSession()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = controller.canPopOutSelectedTab
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

private abstract class MethodTabCloseAction(
    textKey: String,
    icon: Icon? = null,
) : AnAction(DebugToolsBundle.message(textKey), DebugToolsBundle.message(textKey), icon) {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

private class TabLayoutActionGroup(
    controller: MethodInvokeTabPopupController,
) : DefaultActionGroup(
    DebugToolsBundle.message("toolwindow.invoke.tab.layout"),
    true,
) {
    init {
        add(SetTabLayoutAction(controller, MethodInvokeTabLayout.SINGLE_ROW))
        add(SetTabLayoutAction(controller, MethodInvokeTabLayout.MULTI_ROW))
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

private class SetTabLayoutAction(
    private val controller: MethodInvokeTabPopupController,
    private val layout: MethodInvokeTabLayout,
) : ToggleAction(
    DebugToolsBundle.message(layout.bundleKey),
    DebugToolsBundle.message(layout.bundleKey),
    null,
) {
    override fun isSelected(e: AnActionEvent): Boolean {
        return controller.currentTabLayout == layout
    }

    override fun setSelected(e: AnActionEvent, state: Boolean) {
        if (state) {
            controller.applyTabLayout(layout)
            controller.closeActiveTabPopup()
        }
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

private class CloseSelectedTabAction(
    private val controller: MethodInvokeTabPopupController,
) : MethodTabCloseAction("toolwindow.invoke.tab.close") {
    override fun actionPerformed(e: AnActionEvent) {
        controller.closeSelectedTab()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = controller.hasSelectedTab
    }
}

private class CloseOtherTabsAction(
    private val controller: MethodInvokeTabPopupController,
) : MethodTabCloseAction("toolwindow.invoke.tab.close.others") {
    override fun actionPerformed(e: AnActionEvent) {
        controller.closeOtherTabs()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = controller.hasClosableOtherTabs
    }
}

private class CloseAllTabsAction(
    private val controller: MethodInvokeTabPopupController,
) : MethodTabCloseAction("toolwindow.invoke.tab.close.all") {
    override fun actionPerformed(e: AnActionEvent) {
        controller.closeAllTabs()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = controller.hasAnyTabs
    }
}

private class CloseTabsToLeftAction(
    private val controller: MethodInvokeTabPopupController,
) : MethodTabCloseAction("toolwindow.invoke.tab.close.left") {
    override fun actionPerformed(e: AnActionEvent) {
        controller.closeTabsToLeft()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = controller.hasClosableTabsToLeft
    }
}

private class CloseTabsToRightAction(
    private val controller: MethodInvokeTabPopupController,
) : MethodTabCloseAction("toolwindow.invoke.tab.close.right") {
    override fun actionPerformed(e: AnActionEvent) {
        controller.closeTabsToRight()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = controller.hasClosableTabsToRight
    }
}
