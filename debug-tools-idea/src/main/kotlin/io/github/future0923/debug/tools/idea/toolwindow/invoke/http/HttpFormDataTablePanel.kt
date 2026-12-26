package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.AnActionButton
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.button.AbstractAnActionButton
import io.github.future0923.debug.tools.idea.ui.button.RemoveButton
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.autocomplete.AutoCompletionTablePanel
import io.github.future0923.debug.tools.idea.ui.table.cell.ActionTableCellEditor
import io.github.future0923.debug.tools.idea.ui.table.cell.ActionTableCellRenderer
import io.github.future0923.debug.tools.idea.ui.table.cell.BooleanEditor
import io.github.future0923.debug.tools.idea.ui.table.cell.BooleanRenderer
import io.github.future0923.debug.tools.idea.ui.table.cell.TextAutoCompletionCellEditor
import io.github.future0923.debug.tools.idea.ui.table.cell.TextAutoCompletionCellRenderer
import io.github.future0923.debug.tools.idea.ui.table.definition.AbstractTableDefinition
import io.github.future0923.debug.tools.idea.ui.table.definition.DefaultColumnDefinition
import io.github.future0923.debug.tools.idea.ui.table.definition.TableColumnDefinition
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderCheckBoxRenderer
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.ui.text.TextField
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.awt.AWTEvent
import java.awt.Component
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DefaultCellEditor
import javax.swing.DefaultListCellRenderer
import javax.swing.JComboBox
import javax.swing.JList
import javax.swing.JPopupMenu
import javax.swing.JTable
import javax.swing.JTextField
import javax.swing.SwingUtilities
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener
import javax.swing.event.TableModelEvent
import javax.swing.table.DefaultTableCellRenderer

/**
 * HTTP form-data 专用参数表，保留 Key/Type/Value 的列顺序并单独读取类型信息。
 */
class HttpFormDataTablePanel(
    private val project: Project,
    private val fileChooser: (Project) -> String? = ::chooseFormDataFilePath,
) : AutoCompletionTablePanel<HttpFormDataItem>(HttpFormDataTableDefinition(project)) {

    private var outsideEditingStopper: AWTEventListener? = null

    init {
        rightActionGroup.removeAll()
        installBlankAreaEditingStopper()
        installTypeChangeValueRepaint()
    }

    fun addRowData(key: String, value: String = "") {
        addRowData(true, key, HttpFormDataValueType.TEXT, value)
    }

    fun addRowData(key: String, valueType: HttpFormDataValueType, value: String) {
        addRowData(true, key, valueType, value)
    }

    fun addRowData(selected: Boolean, key: String, valueType: HttpFormDataValueType, value: String) {
        super.addRowData(rowData(selected, key, valueType, value))
    }

    fun getSelectedItems(stopEditing: Boolean): List<HttpFormDataItem> {
        if (stopEditing) {
            stopCellEditing()
        }
        val table = getTable()
        return (0 until table.rowCount).mapNotNull { row ->
            val selected = table.getValueAt(row, SELECTED_COLUMN) as? Boolean ?: true
            if (!selected) {
                return@mapNotNull null
            }
            val key = table.getValueAt(row, KEY_COLUMN)?.toString()?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            HttpFormDataItem(
                selected = true,
                key = key,
                valueType = HttpFormDataValueType.from(table.getValueAt(row, TYPE_COLUMN)),
                value = table.getValueAt(row, VALUE_COLUMN)?.toString().orEmpty(),
            )
        }
    }

    override fun getInstance(enable: Boolean, key: String, value: String): HttpFormDataItem {
        return HttpFormDataItem(enable, key, HttpFormDataValueType.TEXT, value)
    }

    override fun onEditCellAt(row: Int, column: Int, event: java.util.EventObject?) {
        installOutsideEditingStopper()
    }

    override fun stopCellEditing() {
        super.stopCellEditing()
        removeOutsideEditingStopper()
    }

    override fun removeNotify() {
        removeOutsideEditingStopper()
        super.removeNotify()
    }

    private fun installBlankAreaEditingStopper() {
        addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                stopCellEditing()
            }
        })
        getTable().addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                if (handleFileValueBrowseClick(event)) {
                    return
                }
                val table = getTable()
                val row = table.rowAtPoint(event.point)
                val column = table.columnAtPoint(event.point)
                if (row < 0 || column < 0 || row != table.editingRow || column != table.editingColumn) {
                    stopCellEditing()
                }
            }
        })
    }

    private fun installOutsideEditingStopper() {
        if (outsideEditingStopper != null) {
            return
        }
        outsideEditingStopper = AWTEventListener { event ->
            val mouseEvent = event as? MouseEvent ?: return@AWTEventListener
            if (mouseEvent.id != MouseEvent.MOUSE_PRESSED) {
                return@AWTEventListener
            }
            stopEditingForOutsideMouseEvent(mouseEvent)
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(outsideEditingStopper, AWTEvent.MOUSE_EVENT_MASK)
    }

    private fun removeOutsideEditingStopper() {
        outsideEditingStopper?.let { Toolkit.getDefaultToolkit().removeAWTEventListener(it) }
        outsideEditingStopper = null
    }

    internal fun stopEditingForOutsideMouseEvent(event: MouseEvent) {
        val table = getTable()
        if (!table.isEditing) {
            removeOutsideEditingStopper()
            return
        }
        val source = event.component ?: return
        val editor = table.editorComponent
        if (editor is JComboBox<*> && editor.isPopupVisible && source.isInsideComboPopup()) {
            return
        }
        if (source == editor || SwingUtilities.isDescendingFrom(source, editor)) {
            return
        }
        if (source == table || SwingUtilities.isDescendingFrom(source, table)) {
            val tablePoint = SwingUtilities.convertPoint(source, event.point, table)
            val row = table.rowAtPoint(tablePoint)
            val column = table.columnAtPoint(tablePoint)
            if (row == table.editingRow && column == table.editingColumn) {
                return
            }
        }
        stopCellEditing()
    }

    private fun handleFileValueBrowseClick(event: MouseEvent): Boolean {
        val table = getTable()
        val row = table.rowAtPoint(event.point)
        val viewColumn = table.columnAtPoint(event.point)
        if (row < 0 || viewColumn < 0 || table.convertColumnIndexToModel(viewColumn) != VALUE_COLUMN) {
            return false
        }
        if (HttpFormDataValueType.from(table.getValueAtModelColumn(row, TYPE_COLUMN)) != HttpFormDataValueType.FILE) {
            return false
        }
        if (!isBrowseIconPoint(table, row, viewColumn, event.x)) {
            return false
        }
        event.consume()
        table.changeSelection(row, viewColumn, false, false)
        stopCellEditing()
        fileChooser(project)?.let { path ->
            table.setValueAt(path, row, viewColumn)
        }
        return true
    }

    private fun isBrowseIconPoint(table: JTable, row: Int, viewColumn: Int, x: Int): Boolean {
        val cellRect = table.getCellRect(row, viewColumn, true)
        return x >= cellRect.x + cellRect.width - BROWSE_BUTTON_HIT_WIDTH
    }

    private fun installTypeChangeValueRepaint() {
        getTable().model.addTableModelListener { event ->
            if (event.type != TableModelEvent.UPDATE) {
                return@addTableModelListener
            }
            if (event.column != TYPE_COLUMN && event.column != TableModelEvent.ALL_COLUMNS) {
                return@addTableModelListener
            }
            repaintValueCells(event.firstRow, event.lastRow)
        }
    }

    private fun repaintValueCells(firstModelRow: Int, lastModelRow: Int) {
        val table = getTable()
        val viewColumn = table.convertColumnIndexToView(VALUE_COLUMN)
        if (viewColumn < 0) {
            return
        }
        val firstRow = firstModelRow.coerceAtLeast(0)
        val lastRow = lastModelRow.coerceAtMost(table.model.rowCount - 1)
        for (modelRow in firstRow..lastRow) {
            val viewRow = table.convertRowIndexToView(modelRow)
            if (viewRow >= 0) {
                table.repaint(table.getCellRect(viewRow, viewColumn, true))
            }
        }
    }

    companion object {
        private const val SELECTED_COLUMN = 0
        private const val KEY_COLUMN = 1
        private const val TYPE_COLUMN = 2
        private const val VALUE_COLUMN = 3
        private const val BROWSE_BUTTON_HIT_WIDTH = 36

        fun rowData(
            selected: Boolean = true,
            key: String = "",
            valueType: HttpFormDataValueType = HttpFormDataValueType.TEXT,
            value: String = "",
        ): Array<Any?> = arrayOf(selected, key, valueType, value, "")
    }
}

private fun Component.isInsideComboPopup(): Boolean {
    return this is JList<*> || SwingUtilities.getAncestorOfClass(JPopupMenu::class.java, this) != null
}

private fun JTable.getValueAtModelColumn(viewRow: Int, modelColumn: Int): Any? {
    val viewColumn = convertColumnIndexToView(modelColumn)
    if (viewColumn < 0) {
        return null
    }
    return getValueAt(viewRow, viewColumn)
}

private fun chooseFormDataFilePath(project: Project): String? {
    return FileChooser.chooseFile(formDataFileChooserDescriptor(), project, null)?.path
}

private fun formDataFileChooserDescriptor() =
    DebugToolsPlatformCompat.singleFileChooserDescriptor()
        .withTitle(DebugToolsBundle.message("toolwindow.invoke.http.body.form.data.file.chooser.title"))

class HttpFormDataItem(
    selected: Boolean? = true,
    key: String? = null,
    var valueType: HttpFormDataValueType = HttpFormDataValueType.TEXT,
    value: String? = null,
) : KeyValue(selected, key, value)

enum class HttpFormDataValueType(private val messageKey: String) {
    TEXT("toolwindow.invoke.http.body.form.data.type.text"),
    FILE("toolwindow.invoke.http.body.form.data.type.file");

    override fun toString(): String = DebugToolsBundle.message(messageKey)

    companion object {
        fun from(value: Any?): HttpFormDataValueType {
            return when (value) {
                is HttpFormDataValueType -> value
                else -> entries.firstOrNull { it.name.equals(value?.toString(), ignoreCase = true) } ?: TEXT
            }
        }
    }
}

private class HttpFormDataTableDefinition(
    project: Project,
) : AbstractTableDefinition<HttpFormDataItem>(project) {

    override fun columnDefinitions(tableOperator: TableOperator<HttpFormDataItem>): List<TableColumnDefinition> {
        @Suppress("UNCHECKED_CAST")
        val keyValueOperator = tableOperator as TableOperator<KeyValue>
        return listOf(
            DefaultColumnDefinition(
                HeaderCheckBoxRenderer(tableOperator),
                BooleanRenderer(),
                BooleanEditor()
            ),
            DefaultColumnDefinition(
                DebugToolsBundle.message("common.key"),
                TextAutoCompletionCellRenderer(),
                TextAutoCompletionCellEditor(project, { TextField(project) }, keyValueOperator)
            ),
            DefaultColumnDefinition(
                DebugToolsBundle.message("toolwindow.invoke.http.body.form.data.type"),
                60,
                100,
                null,
                HttpFormDataValueTypeRenderer(),
                HttpFormDataValueTypeEditor()
            ),
            DefaultColumnDefinition(
                DebugToolsBundle.message("common.value"),
                HttpFormDataValueCellRenderer(),
                HttpFormDataValueCellEditor(project, keyValueOperator)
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

    override fun createRowData(): Array<Any?> = HttpFormDataTablePanel.rowData()

    override fun createRowData(key: String, value: String): Array<Any?> = HttpFormDataTablePanel.rowData(key = key, value = value)

    override fun createRowData(t: HttpFormDataItem): Array<Any?> {
        return HttpFormDataTablePanel.rowData(
            selected = t.selected == null || t.selected == true,
            key = t.key.orEmpty(),
            valueType = t.valueType,
            value = t.value.orEmpty(),
        )
    }

    override fun actionButtons(tableOperator: TableOperator<HttpFormDataItem>): List<AnActionButton> {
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
        )
    }

    override fun getInstance(): HttpFormDataItem = HttpFormDataItem()
}

private class HttpFormDataValueTypeRenderer : DefaultTableCellRenderer() {
    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        return super.getTableCellRendererComponent(
            table,
            HttpFormDataValueType.from(value).toString(),
            isSelected,
            hasFocus,
            row,
            column
        )
    }
}

private class HttpFormDataValueTypeEditor : DefaultCellEditor(ComboBox(HttpFormDataValueType.entries.toTypedArray())) {
    @Suppress("UNCHECKED_CAST")
    private val comboBox = component as ComboBox<HttpFormDataValueType>
    private var stopping = false

    init {
        clickCountToStart = 1
        comboBox.renderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: javax.swing.JList<*>?,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean
            ): Component {
                return super.getListCellRendererComponent(
                    list,
                    HttpFormDataValueType.from(value).toString(),
                    index,
                    isSelected,
                    cellHasFocus
                )
            }
        }
        comboBox.addActionListener {
            stopCellEditing()
        }
        comboBox.addFocusListener(object : FocusAdapter() {
            override fun focusLost(event: FocusEvent) {
                if (!comboBox.isPopupVisible) {
                    stopCellEditing()
                }
            }
        })
        comboBox.addPopupMenuListener(object : PopupMenuListener {
            override fun popupMenuWillBecomeVisible(event: PopupMenuEvent) = Unit
            override fun popupMenuCanceled(event: PopupMenuEvent) {
                stopCellEditing()
            }

            override fun popupMenuWillBecomeInvisible(event: PopupMenuEvent) {
                stopCellEditing()
            }
        })
    }

    override fun getCellEditorValue(): Any {
        return comboBox.item ?: HttpFormDataValueType.TEXT
    }

    override fun stopCellEditing(): Boolean {
        if (stopping) {
            return super.stopCellEditing()
        }
        stopping = true
        try {
            if (comboBox.isPopupVisible) {
                comboBox.hidePopup()
            }
            return super.stopCellEditing()
        } finally {
            stopping = false
        }
    }
}

private class HttpFormDataValueCellRenderer : DefaultTableCellRenderer() {
    private val textRenderer = TextAutoCompletionCellRenderer()

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        return if (HttpFormDataValueType.from(table.getValueAtModelColumn(row, 2)) == HttpFormDataValueType.FILE) {
            TextFieldWithBrowseButton().apply {
                text = value?.toString().orEmpty()
                applyTableCellBackground(table, isSelected)
            }
        } else {
            textRenderer.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column)
        }
    }
}

private class HttpFormDataValueCellEditor(
    private val project: Project,
    private val tableOperator: TableOperator<KeyValue>,
) : DefaultCellEditor(JTextField()) {

    private val textEditor = TextAutoCompletionCellEditor(project, { TextField(project) }, tableOperator)
    private var fileField: TextFieldWithBrowseButton? = null
    private var activeEditor: DefaultCellEditor = textEditor

    init {
        clickCountToStart = 1
        textEditor.clickCountToStart = 1
    }

    override fun getTableCellEditorComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        row: Int,
        column: Int
    ): Component {
        activeEditor = if (HttpFormDataValueType.from(table.getValueAtModelColumn(row, 2)) == HttpFormDataValueType.FILE) {
            fileEditor()
        } else {
            textEditor
        }
        return activeEditor.getTableCellEditorComponent(table, value, isSelected, row, column)
    }

    override fun getCellEditorValue(): Any {
        return activeEditor.cellEditorValue
    }

    private fun fileEditor(): DefaultCellEditor {
        val field = TextFieldWithBrowseButton().apply {
            addBrowseFolderListener(TextBrowseFolderListener(formDataFileChooserDescriptor(), project))
        }
        fileField = field
        return object : DefaultCellEditor(JTextField()) {
            init {
                clickCountToStart = 1
            }

            override fun getTableCellEditorComponent(
                table: JTable,
                value: Any?,
                isSelected: Boolean,
                row: Int,
                column: Int
            ): Component {
                field.text = value?.toString().orEmpty()
                field.applyTableCellBackground(table, isSelected)
                return field
            }

            override fun getCellEditorValue(): Any {
                return fileField?.text.orEmpty()
            }
        }
    }
}

private fun TextFieldWithBrowseButton.applyTableCellBackground(table: JTable, isSelected: Boolean) {
    val cellBackground = if (isSelected) {
        table.selectionBackground ?: table.background
    } else {
        table.background
    }
    background = cellBackground
    textField.background = cellBackground
    textField.isOpaque = true
}
