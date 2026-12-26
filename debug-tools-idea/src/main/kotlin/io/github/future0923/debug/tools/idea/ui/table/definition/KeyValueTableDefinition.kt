package io.github.future0923.debug.tools.idea.ui.table.definition

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.ui.AnActionButton
import com.intellij.ui.LanguageTextField
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.notifyHeaderSettingsChanged
import io.github.future0923.debug.tools.idea.ui.button.AbstractAnActionButton
import io.github.future0923.debug.tools.idea.ui.button.RemoveButton
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.cell.*
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderCheckBoxRenderer
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.ui.text.TextField
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import javax.swing.table.TableCellRenderer

/**
 * @author future0923
 */
open class KeyValueTableDefinition(
    project: Project,
    private val keyMax: Int? = null,
    private val resetHeaderProvider: () -> Map<String, String> = { DebugToolsGlobalSettingState.getInstance().globalHeader },
    private val saveHeaderHandler: (Map<String, String>) -> Unit = { headers ->
        DebugToolsGlobalSettingState.getInstance().clearGlobalHeaderCache()
        headers.forEach { (key, value) ->
            DebugToolsGlobalSettingState.getInstance().putGlobalHeader(key, value)
        }
        notifyHeaderSettingsChanged()
    },
    private val saveNotificationKey: String = "global.param.panel.notification.header.save",
) : AbstractTableDefinition<KeyValue>(project) {

    protected open fun getKeyTextField(): LanguageTextField = TextField(project)

    protected open fun getValueTextField(): LanguageTextField = TextField(project)

    protected open fun getKeyCellRenderer(tableOperator: TableOperator<KeyValue>): TableCellRenderer =
        TextAutoCompletionCellRenderer()

    override fun columnDefinitions(tableOperator: TableOperator<KeyValue>): List<TableColumnDefinition> {
        return listOf(
            DefaultColumnDefinition(
                HeaderCheckBoxRenderer(tableOperator),
                BooleanRenderer(),
                BooleanEditor()
            ),
            DefaultColumnDefinition(
                header = DebugToolsBundle.message("common.key"),
                max = keyMax,
                cellRenderer = getKeyCellRenderer(tableOperator),
                cellEditor = TextAutoCompletionCellEditor(project, { getKeyTextField() }, tableOperator)
            ),
            DefaultColumnDefinition(
                DebugToolsBundle.message("common.value"),
                TextAutoCompletionCellRenderer(),
                TextAutoCompletionCellEditor(project, { getValueTextField() }, tableOperator)
            ),
            DefaultColumnDefinition(
                DebugToolsBundle.message("common.action"),
                30,
                80,
                null,
                ActionTableCellRenderer(RemoveButton()),
                ActionTableCellEditor(RemoveButton { tableOperator.removeSelectRow() })
            )
        )
    }

    override fun createRowData(): Array<Any?> = arrayOf(true, "", "", "")

    override fun createRowData(key: String, value: String): Array<Any?> = arrayOf(true, key, value, "")

    override fun createRowData(t: KeyValue): Array<Any?> {
        return arrayOf(t.selected == null || t.selected == true, t.key, t.value, "")
    }

    override fun actionButtons(tableOperator: TableOperator<KeyValue>): List<AnActionButton> {
        return listOf(
            object : AbstractAnActionButton(DebugToolsBundle.message("action.add"), AllIcons.General.Add) {
                override fun actionPerformed(anActionEvent: AnActionEvent) {
                    tableOperator.addRowData(createRowData())
                }
            },
            object : AbstractAnActionButton(DebugToolsBundle.message("action.remove"), AllIcons.General.Remove) {
                override fun actionPerformed(anActionEvent: AnActionEvent) {
                    tableOperator.removeAllRow()
                }
            },
            object : AbstractAnActionButton(DebugToolsBundle.message("action.reset"), AllIcons.General.Reset) {
                override fun actionPerformed(anActionEvent: AnActionEvent) {
                    tableOperator.stopCellEditing()
                    tableOperator.removeAllRow()
                    resetHeaderProvider().forEach { (key, value) ->
                        tableOperator.addRowData(createRowData(key, value))
                    }
                }
            },
            object : AbstractAnActionButton(DebugToolsBundle.message("action.save"), AllIcons.Actions.MenuSaveall) {
                override fun actionPerformed(anActionEvent: AnActionEvent) {
                    tableOperator.stopCellEditing()
                    saveHeaderHandler(tableOperator.getData(DataType.SELECTED).toHeaderMap())
                    DebugToolsNotifierUtil.notifyInfo(
                        project,
                        DebugToolsBundle.message(saveNotificationKey)
                    )
                }
            }
        )
    }

    override fun getInstance(): KeyValue = KeyValue()

    private fun List<KeyValue>.toHeaderMap(): Map<String, String> {
        return linkedMapOf<String, String>().apply {
            this@toHeaderMap.forEach { kv ->
                val key = kv.key?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                val value = kv.value?.trim() ?: ""
                put(key, value)
            }
        }
    }
}
