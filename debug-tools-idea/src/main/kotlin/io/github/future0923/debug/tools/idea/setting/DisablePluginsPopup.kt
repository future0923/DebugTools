package io.github.future0923.debug.tools.idea.setting

import com.intellij.ide.DataManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ex.CheckboxAction
import com.intellij.openapi.ui.popup.JBPopupFactory
import java.awt.Component

/**
 * 热部署禁用插件列表的选择弹窗。
 */
object DisablePluginsPopup {

    fun showActionPopup(
        component: Component,
        selectedValues: Set<String>,
        options: Map<String, List<String>>,
        onChanged: (Set<String>) -> Unit
    ) {
        val context = DataManager.getInstance().getDataContext(component)
        val workingSet = LinkedHashSet(selectedValues)

        val group = DefaultActionGroup().apply {
            options.entries.forEachIndexed { index, (groupTitle, items) ->
                if (index > 0 || groupTitle.isNotBlank()) {
                    if (groupTitle.isNotBlank()) {
                        addSeparator(groupTitle)
                    } else {
                        addSeparator()
                    }
                }

                items.forEach { itemName ->
                    add(object : CheckboxAction(itemName) {
                        override fun isSelected(e: AnActionEvent): Boolean {
                            return itemName in workingSet
                        }

                        override fun setSelected(e: AnActionEvent, state: Boolean) {
                            if (state) {
                                workingSet.add(itemName)
                            } else {
                                workingSet.remove(itemName)
                            }
                            onChanged(LinkedHashSet(workingSet))
                        }

                        override fun getActionUpdateThread(): ActionUpdateThread {
                            return ActionUpdateThread.EDT
                        }
                    })
                }
            }
        }

        JBPopupFactory.getInstance()
            .createActionGroupPopup(
                null,
                group,
                context,
                JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
                false
            )
            .showInBestPositionFor(context)
    }
}
