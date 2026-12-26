package io.github.future0923.debug.tools.idea.ui.table.cell

import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.text.ExpandTextFieldPanel
import com.intellij.openapi.project.Project
import com.intellij.ui.LanguageTextField
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import java.awt.Component
import java.util.EventObject
import javax.swing.DefaultCellEditor
import javax.swing.JTable
import javax.swing.JTextField

/**
 * @author future0923
 */
class TextAutoCompletionCellEditor(
    private val project: Project,
    private val editorSupplier: () -> LanguageTextField,
    private val tableOperator: TableOperator<KeyValue>
) : DefaultCellEditor(JTextField()) {

    private var textFieldPanel: ExpandTextFieldPanel? = null

    override fun getTableCellEditorComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        row: Int,
        column: Int
    ): Component {

        // ⭐ 关键：这里才创建 editor（懒加载）
        val panel = ExpandTextFieldPanel(project, editorSupplier.invoke())

        panel.okRunnable = Runnable {
            this.tableOperator.stopCellEditing()
        }

        panel.textField.text = value?.toString() ?: ""

        val background = if (isSelected) table.selectionBackground ?: table.background else table.background
        panel.setBackgroundColor(background)

        textFieldPanel = panel
        return panel
    }

    override fun getCellEditorValue(): Any {
        return textFieldPanel?.textField?.text ?: ""
    }

    override fun shouldSelectCell(anEvent: EventObject?): Boolean {
        textFieldPanel?.textField?.requestFocusInWindow()
        return true
    }

    override fun isCellEditable(anEvent: EventObject?): Boolean {
        return true
    }
}
