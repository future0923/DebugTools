package io.github.future0923.debug.tools.idea.ui.table.cell

import io.github.future0923.debug.tools.idea.ui.button.AbstractButton
import io.github.future0923.debug.tools.idea.ui.table.panel.ActionTablePanel
import java.awt.Component
import javax.swing.DefaultCellEditor
import javax.swing.JCheckBox
import javax.swing.JTable

/**
 * @author future0923
 */
class ActionTableCellEditor(
    private val actionTablePanel: ActionTablePanel
) : DefaultCellEditor(JCheckBox()) {

    constructor(vararg buttons: AbstractButton) : this(ActionTablePanel(*buttons))

    override fun getTableCellEditorComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        row: Int,
        column: Int
    ): Component {
        actionTablePanel.background = if (isSelected) table.selectionBackground else table.background
        return actionTablePanel
    }
}
