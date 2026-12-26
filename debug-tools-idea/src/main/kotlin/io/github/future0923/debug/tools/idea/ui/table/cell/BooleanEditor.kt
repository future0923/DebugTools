package io.github.future0923.debug.tools.idea.ui.table.cell

import com.intellij.ui.components.JBCheckBox
import javax.swing.DefaultCellEditor

/**
 * @author future0923
 */
class BooleanEditor : DefaultCellEditor(JBCheckBox()) {
    init {
        val checkBox = component as JBCheckBox
        checkBox.border = null
        checkBox.horizontalAlignment = 0
        checkBox.isBorderPainted = false
    }
}
