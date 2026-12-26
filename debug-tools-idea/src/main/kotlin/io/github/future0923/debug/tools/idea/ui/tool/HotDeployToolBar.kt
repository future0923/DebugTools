package io.github.future0923.debug.tools.idea.ui.tool

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.listener.data.MulticasterEventPublisher
import io.github.future0923.debug.tools.idea.listener.data.event.DeployFileDataEvent
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import javax.swing.JPanel

/**
 * 热部署文件列表工具栏。
 */
class HotDeployToolBar(
    private val publisher: MulticasterEventPublisher,
    private val expandAll: () -> Unit,
    private val collapseAll: () -> Unit,
) : JPanel() {

    init {
        isOpaque = false
        layout = java.awt.BorderLayout()
        val actionGroup = DefaultActionGroup().apply {
            add(HotDeployAction(DebugToolsBundle.message("hot.deploy.toolbar.add"), AllIcons.General.Add) {
                publisher.multicastEvent(DeployFileDataEvent.ofAdd())
            })
            add(HotDeployAction(DebugToolsBundle.message("hot.deploy.toolbar.delete"), AllIcons.General.Remove) {
                publisher.multicastEvent(DeployFileDataEvent.ofDelete())
            })
            add(HotDeployAction(DebugToolsBundle.message("hot.deploy.toolbar.clear"), DebugToolsIcons.Action.Clear) {
                publisher.multicastEvent(DeployFileDataEvent.ofClear())
            })
            add(HotDeployAction(DebugToolsBundle.message("hot.deploy.toolbar.reset"), AllIcons.Actions.Refresh) {
                publisher.multicastEvent(DeployFileDataEvent.ofReset())
            })
            addSeparator()
            add(HotDeployAction(DebugToolsBundle.message("hot.deploy.toolbar.expand.all"), AllIcons.Actions.Expandall) {
                expandAll()
            })
            add(HotDeployAction(DebugToolsBundle.message("hot.deploy.toolbar.collapse.all"), AllIcons.Actions.Collapseall) {
                collapseAll()
            })
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("DebugToolsHotDeployToolbar", actionGroup, true).apply {
            targetComponent = this@HotDeployToolBar
            minimumButtonSize = JBUI.size(24, 24)
        }
        add(toolbar.component, java.awt.BorderLayout.WEST)
    }

    private class HotDeployAction(
        text: String,
        icon: javax.swing.Icon,
        private val action: () -> Unit,
    ) : AnAction(text, text, icon) {

        override fun actionPerformed(event: AnActionEvent) {
            action()
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
    }
}
