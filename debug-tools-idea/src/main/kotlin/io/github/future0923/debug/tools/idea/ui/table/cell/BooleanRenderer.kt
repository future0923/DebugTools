package io.github.future0923.debug.tools.idea.ui.table.cell

import com.intellij.ui.components.JBCheckBox
import java.awt.Component
import javax.accessibility.AccessibleAction
import javax.accessibility.AccessibleContext
import javax.swing.JTable
import javax.swing.plaf.UIResource
import javax.swing.table.TableCellRenderer

/**
 * @author future0923
 */
class BooleanRenderer : JBCheckBox(), TableCellRenderer, UIResource {

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        val checkBox = RendererCheckBox()
        checkBox.horizontalAlignment = 0
        checkBox.isBorderPainted = false
        checkBox.border = null
        if (isSelected) {
            checkBox.foreground = table.selectionForeground
            checkBox.background = table.selectionBackground
        } else {
            checkBox.foreground = table.foreground
            checkBox.background = table.background
        }
        checkBox.isSelected = value is Boolean && value
        return checkBox
    }

    private class RendererCheckBox : JBCheckBox() {
        override fun getAccessibleContext(): AccessibleContext {
            if (accessibleContext == null) {
                accessibleContext = AccessibleBooleanRenderer()
            }
            return accessibleContext
        }

        private inner class AccessibleBooleanRenderer : AccessibleJCheckBox() {
            override fun getAccessibleAction(): AccessibleAction? = null
        }
    }
}
