package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.ui.AnActionButton
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.button.AbstractAnActionButton
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.definition.KeyValueTableDefinition
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTablePanel

/**
 * HTTP 专用参数表，只保留增删行，不提供全局 Header 保存/重置动作。
 */
class HttpParameterTablePanel(
    project: Project,
) : AutoCompletionTablePanel<KeyValue>(HttpParameterTableDefinition(project)), HttpTableInput {

    fun addRowData(key: String, value: String = "") {
        super.addRowData(arrayOf(true, key, value, ""))
    }

    fun getSelectedMap(): Map<String, String> {
        return getSelectedMap(stopEditing = true)
    }

    fun getSelectedMap(stopEditing: Boolean): Map<String, String> {
        return toHttpSelectedMap(stopEditing)
    }

    override fun getInstance(
        enable: Boolean,
        key: String,
        value: String,
    ): KeyValue {
        return KeyValue(enable, key, value)
    }
}

private class HttpParameterTableDefinition(
    project: Project,
) : KeyValueTableDefinition(project) {

    override fun actionButtons(tableOperator: TableOperator<KeyValue>): List<AnActionButton> {
        return httpTableActionButtons(tableOperator)
    }
}

internal interface HttpTableInput {
    fun stopCellEditing()
    fun getData(dataType: DataType): List<KeyValue>
}

internal fun HttpTableInput.toHttpSelectedMap(stopEditing: Boolean = true): Map<String, String> {
    if (stopEditing) {
        stopCellEditing()
    }
    return getData(DataType.SELECTED).toMap()
}

internal fun httpTableActionButtons(tableOperator: TableOperator<KeyValue>): List<AnActionButton> {
    return listOf(
        object : AbstractAnActionButton(DebugToolsBundle.message("action.add"), AllIcons.General.Add) {
            override fun actionPerformed(anActionEvent: AnActionEvent) {
                tableOperator.addRowData(arrayOf(true, "", "", ""))
            }
        },
        object : AbstractAnActionButton(DebugToolsBundle.message("action.remove"), AllIcons.General.Remove) {
            override fun actionPerformed(anActionEvent: AnActionEvent) {
                tableOperator.removeAllRow()
            }
        },
    )
}

private fun List<KeyValue>.toMap(): Map<String, String> {
    return linkedMapOf<String, String>().apply {
        this@toMap.forEach { item ->
            val key = item.key?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
            put(key, item.value?.trim().orEmpty())
        }
    }
}
