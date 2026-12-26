package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.toolwindow.connection.AttachAction
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.JComponent

/**
 * 方法调用页内工具栏动作回调。
 */
internal interface MethodInvokePageToolbarController {
    val project: Project
    val toolbarTargetComponent: JComponent
    val transferController: MethodInvokeTransferController?
    val canCopyAsCurl: Boolean

    fun navigateToCurrentMethod()
    fun refreshApplicationsFromToolbar()
    fun copyCurrentRequest()
    fun copyCurrentRequestAsCurl()
    fun saveCurrentRequest()
}

/**
 * 页内工具栏使用 IntelliJ ActionToolbar 承载当前请求快捷动作，和连接管理页保持一致。
 */
internal fun createMethodInvokePageToolbar(
    controller: MethodInvokePageToolbarController,
): JComponent {
    val attachAction = AttachAction(controller.project)
    val locateAction = LocateMethodAction(controller)
    val refreshAction = RefreshApplicationsAction(controller)
    val copyRequestAction = CopyRequestAction(controller)
    val copyCurlAction = CopyCurlAction(controller)
    val saveRequestAction = SaveRequestAction(controller)
    val actions = mutableListOf<AnAction>(
        attachAction,
        locateAction,
        refreshAction,
        copyRequestAction,
        copyCurlAction,
        saveRequestAction,
    )
    controller.transferController?.let { actions.add(TransferMethodInvokeHostAction(it)) }
    val actionGroup = DefaultActionGroup().apply {
        add(attachAction)
        add(locateAction)
        add(refreshAction)
        addSeparator()
        add(copyRequestAction)
        add(copyCurlAction)
        add(saveRequestAction)
        controller.transferController?.let {
            addSeparator()
            add(actions.last())
        }
    }
    val toolbar: ActionToolbar = ActionManager.getInstance().createActionToolbar(
        MethodInvokePanel.PAGE_TOOLBAR_PLACE,
        actionGroup,
        true
    ).apply {
        targetComponent = controller.toolbarTargetComponent
    }
    val toolbarComponent = toolbar.component.apply {
        name = MethodInvokePanel.PAGE_TOOLBAR_NAME
        putClientProperty(
            MethodInvokePanel.PAGE_ACTION_CLASSES_PROPERTY,
            actions.map { it.javaClass.name }
        )
        putClientProperty(MethodInvokePanel.PAGE_ACTION_OBJECTS_PROPERTY, actions)
        alignmentX = JComponent.LEFT_ALIGNMENT
    }
    return JBPanel<JBPanel<*>>(BorderLayout()).apply {
        isOpaque = false
        add(toolbarComponent, BorderLayout.WEST)
    }
}

/**
 * 根据当前承载位置在“移入工具窗口”和“弹出窗口”之间动态切换。
 */
private class TransferMethodInvokeHostAction(
    private val controller: MethodInvokeTransferController,
) : AnAction() {

    override fun actionPerformed(e: AnActionEvent) {
        controller.transferToOtherHost()
    }

    override fun update(e: AnActionEvent) {
        val dialogHost = controller.hostType == MethodInvokeHostType.DIALOG
        val key = if (dialogHost) {
            "toolwindow.invoke.action.dock"
        } else {
            "toolwindow.invoke.action.pop.out"
        }
        e.presentation.text = DebugToolsBundle.message(key)
        e.presentation.description = DebugToolsBundle.message(key)
        e.presentation.icon = if (dialogHost) {
            DebugToolsIcons.Action.Dock
        } else {
            DebugToolsIcons.Action.PopOut
        }
        e.presentation.isEnabled = !controller.transferring && !controller.disposed
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

/**
 * 快速跳回当前方法源码位置，方便在请求参数和方法实现之间切换。
 */
private class LocateMethodAction(
    private val controller: MethodInvokePageToolbarController,
) : AnAction(
    DebugToolsBundle.message("toolwindow.invoke.action.locate"),
    DebugToolsBundle.message("toolwindow.invoke.action.locate"),
    AllIcons.General.Locate,
) {
    override fun actionPerformed(e: AnActionEvent) {
        controller.navigateToCurrentMethod()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

/**
 * 刷新可选应用和 ClassLoader，保持当前请求页目标列表最新。
 */
private class RefreshApplicationsAction(
    private val controller: MethodInvokePageToolbarController,
) : AnAction(
    DebugToolsBundle.message("action.refresh"),
    DebugToolsBundle.message("action.refresh"),
    AllIcons.Actions.Refresh,
) {
    override fun actionPerformed(e: AnActionEvent) {
        controller.refreshApplicationsFromToolbar()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

/**
 * 复制当前请求 JSON，便于在外部或其他请求页复用。
 */
private class CopyRequestAction(
    private val controller: MethodInvokePageToolbarController,
) : AnAction(
    DebugToolsBundle.message("toolwindow.invoke.action.copy"),
    DebugToolsBundle.message("toolwindow.invoke.action.copy"),
    AllIcons.Actions.Copy,
) {
    override fun actionPerformed(e: AnActionEvent) {
        controller.copyCurrentRequest()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

/**
 * 仅为可转换的 Controller 方法提供一键复制 cURL，普通方法不展示该动作。
 */
private class CopyCurlAction(
    private val controller: MethodInvokePageToolbarController,
) : AnAction(
    DebugToolsBundle.message("toolwindow.invoke.action.copy.curl"),
    DebugToolsBundle.message("toolwindow.invoke.action.copy.curl"),
    DebugToolsIcons.Action.CopyCurl,
) {
    override fun actionPerformed(e: AnActionEvent) {
        controller.copyCurrentRequestAsCurl()
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isVisible = controller.canCopyAsCurl
        e.presentation.isEnabled = controller.canCopyAsCurl
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}

/**
 * 保存当前请求参数到方法缓存，供下次打开同一方法时恢复。
 */
private class SaveRequestAction(
    private val controller: MethodInvokePageToolbarController,
) : AnAction(
    DebugToolsBundle.message("toolwindow.invoke.action.save"),
    DebugToolsBundle.message("toolwindow.invoke.action.save"),
    AllIcons.Actions.MenuSaveall,
) {
    override fun actionPerformed(e: AnActionEvent) {
        controller.saveCurrentRequest()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
}
