package io.github.future0923.debug.tools.idea.ui.table.cell

import io.github.future0923.debug.tools.idea.ui.button.AbstractButton
import io.github.future0923.debug.tools.idea.ui.table.panel.ActionTablePanel
import java.awt.Component
import javax.swing.JTable
import javax.swing.table.DefaultTableCellRenderer

/**
 * @author future0923
 */
class ActionTableCellRenderer(
    private val actionTablePanel: ActionTablePanel
) : DefaultTableCellRenderer() {

    constructor(vararg buttons: AbstractButton) : this(ActionTablePanel(*buttons))

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        actionTablePanel.background = if (isSelected) table.selectionBackground else table.background
        return actionTablePanel
    }
}