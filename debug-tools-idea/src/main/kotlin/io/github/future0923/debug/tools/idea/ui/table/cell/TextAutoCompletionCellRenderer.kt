package io.github.future0923.debug.tools.idea.ui.table.cell

import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.base.hutool.core.util.ObjectUtil
import java.awt.Component
import javax.swing.JTable
import javax.swing.JTextField
import javax.swing.table.TableCellRenderer

/**
 * @author future0923
 */
class TextAutoCompletionCellRenderer : TableCellRenderer {

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        val textField = JTextField()
        textField.isEnabled = true
        textField.background = if (isSelected) table.selectionBackground else table.background
        textField.text = value?.toString().orEmpty()
        if (value is KeyValue) {
            textField.toolTipText = ObjectUtil.defaultIfBlank(value.keyToolTipText, "")
        }
        return textField
    }
}
