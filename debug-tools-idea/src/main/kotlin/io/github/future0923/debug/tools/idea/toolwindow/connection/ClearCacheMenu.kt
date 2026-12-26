package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.JBPopupMenu
import com.intellij.ui.components.JBCheckBox
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import java.awt.BorderLayout
import java.awt.GridLayout
import javax.swing.AbstractButton
import javax.swing.JButton
import javax.swing.JPanel

/**
 * ToolWindow 中的缓存清理下拉菜单。
 */
class ClearCacheMenu(
    private val project: Project,
) : JBPopupMenu() {

    private val checkBoxList = mutableListOf<JBCheckBox>()

    init {
        layout = BorderLayout()
        initItem()
        initButton()
    }

    /**
     * 构建底部操作按钮，完成后关闭触发菜单所在的弹窗。
     */
    private fun initButton() {
        val buttonPane = JPanel()
        val cancel = JButton(DebugToolsBundle.message("action.cancel"))
        cancel.addActionListener { isVisible = false }
        buttonPane.add(cancel)

        val clear = JButton(DebugToolsBundle.message("clear.cache.menu.clear"))
        clear.addActionListener {
            checkBoxList.filter(AbstractButton::isSelected).forEach { box ->
                if (ClearCacheType.CORE_JAR.type == box.text) {
                    DebugToolsGlobalSettingState.getInstance().clearAgentCache()
                }
                if (ClearCacheType.METHOD_PARAM.type == box.text) {
                    DebugToolsGlobalSettingState.getInstance().clearMethodParamCache()
                }
            }
            isVisible = false
            DebugToolsNotifierUtil.notifyInfo(
                project,
                DebugToolsBundle.message("clear.cache.menu.notification.clear.successful")
            )
        }
        buttonPane.add(clear)

        val clearAll = JButton(DebugToolsBundle.message("clear.cache.menu.clear.all"))
        clearAll.addActionListener {
            DebugToolsGlobalSettingState.getInstance().clearAllCache()
            isVisible = false
            DebugToolsNotifierUtil.notifyInfo(
                project,
                DebugToolsBundle.message("clear.cache.menu.notification.cache.all.successful")
            )
        }
        buttonPane.add(clearAll)
        add(buttonPane, BorderLayout.SOUTH)
    }

    private fun initItem() {
        checkBoxList.add(JBCheckBox(ClearCacheType.CORE_JAR.type))
        checkBoxList.add(JBCheckBox(ClearCacheType.METHOD_PARAM.type))
        val panel = JPanel().apply {
            layout = GridLayout(3, 1, 3, 3)
        }
        for (box in checkBoxList) {
            panel.add(box)
        }
        add(panel, BorderLayout.CENTER)
    }
}