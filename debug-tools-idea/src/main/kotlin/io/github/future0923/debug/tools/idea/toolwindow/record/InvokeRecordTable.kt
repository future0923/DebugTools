package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.ide.DataManager
import com.intellij.openapi.project.Project
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.ui.table.panel.ActionTablePanel
import javax.swing.BorderFactory
import javax.swing.JTable
import javax.swing.table.AbstractTableModel
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.TableCellRenderer

internal class InvokeRecordTableModel : AbstractTableModel() {
    private val items = mutableListOf<InvokeRecordDTO>()

    fun setItems(newItems: List<InvokeRecordDTO>) {
        items.clear()
        items.addAll(newItems)
        fireTableDataChanged()
    }

    fun itemAt(row: Int): InvokeRecordDTO? = items.getOrNull(row)

    override fun getRowCount(): Int = items.size

    override fun getColumnCount(): Int = 5

    override fun getColumnName(column: Int): String = when (column) {
        0 -> DebugToolsBundle.message("toolwindow.record.column.status")
        1 -> DebugToolsBundle.message("toolwindow.record.column.method")
        2 -> DebugToolsBundle.message("toolwindow.record.column.application")
        3 -> DebugToolsBundle.message("toolwindow.record.column.time")
        else -> DebugToolsBundle.message("toolwindow.record.column.action")
    }

    override fun getValueAt(rowIndex: Int, columnIndex: Int): Any {
        val item = items[rowIndex]
        return when (columnIndex) {
            0 -> item.statusDurationText
            1 -> item.methodDisplayName
            2 -> item.applicationShortName
            3 -> item.runTimeText
            else -> item
        }
    }

    override fun isCellEditable(rowIndex: Int, columnIndex: Int): Boolean = columnIndex == 4
}

internal class InvokeRecordCellRenderer(project: Project) : DefaultTableCellRenderer() {
    private val projectState = ProjectState.getInstance(project)

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): java.awt.Component {
        val component = super.getTableCellRendererComponent(table, value, isSelected, false, row, column)
        border = JBUI.Borders.empty(0, 8)
        toolTipText = (table.model as? InvokeRecordTableModel)
            ?.itemAt(table.convertRowIndexToModel(row))
            ?.tooltipText(column, projectState)
            ?: value?.toString()
        foreground = if (!isSelected && column == 0 && value?.toString()?.endsWith("ms") == true) {
            JBColor(0x1A7F37, 0x6AAB73)
        } else {
            if (isSelected) table.selectionForeground else table.foreground
        }
        return component
    }
}

internal class InvokeRecordActionCell(
    private val project: Project,
    private val onShowResult: (InvokeRecordDTO) -> Unit,
    private val onFillRequest: (InvokeRecordDTO) -> Unit,
    private val onDeleteRecords: (List<InvokeRecordDTO>) -> Unit,
) : javax.swing.AbstractCellEditor(), TableCellRenderer, javax.swing.table.TableCellEditor {

    private val rendererPanel = ActionTablePanel(
        LocateInvokeRecordButton(),
        RerunInvokeRecordButton(),
        FillInvokeRecordRequestButton(),
        MoreInvokeRecordButton(),
    ).apply {
        putClientProperty(
            INVOKE_RECORD_ACTION_CLASSES_PROPERTY,
            listOf(
                LocateInvokeRecordButton::class.java.name,
                RerunInvokeRecordButton::class.java.name,
                FillInvokeRecordRequestButton::class.java.name,
                MoreInvokeRecordButton::class.java.name,
            )
        )
    }

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): java.awt.Component {
        rendererPanel.background = if (isSelected) table.selectionBackground else table.background
        rendererPanel.isOpaque = true
        rendererPanel.border = invokeRecordActionCellBorder()
        rendererPanel.preferredSize = JBUI.size(table.columnModel.getColumn(column).preferredWidth, table.rowHeight)
        return rendererPanel
    }

    override fun getTableCellEditorComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        row: Int,
        column: Int
    ): java.awt.Component {
        val item = value as? InvokeRecordDTO
        return ActionTablePanel(
            LocateInvokeRecordButton { item?.let { locateInvokeRecord(project, it) } },
            RerunInvokeRecordButton {
                item?.let { rerunInvokeRecord(project, it, DataManager.getInstance().getDataContext(table)) }
            },
            FillInvokeRecordRequestButton { item?.let(onFillRequest) },
            MoreInvokeRecordButton(
                MoreInvokeRecordActions(
                    ShowInvokeRecordResultMenuAction { item?.let(onShowResult) },
                    DeleteInvokeRecordMenuAction { item?.let { onDeleteRecords(listOf(it)) } },
                )
            ),
        ).apply {
            background = table.selectionBackground
            isOpaque = true
            border = invokeRecordActionCellBorder()
            preferredSize = JBUI.size(table.columnModel.getColumn(column).preferredWidth, table.rowHeight)
            putClientProperty(
                INVOKE_RECORD_ACTION_CLASSES_PROPERTY,
                listOf(
                    LocateInvokeRecordButton::class.java.name,
                    RerunInvokeRecordButton::class.java.name,
                    FillInvokeRecordRequestButton::class.java.name,
                    MoreInvokeRecordButton::class.java.name,
                )
            )
        }
    }

    override fun getCellEditorValue(): Any? = null
}

private fun invokeRecordActionCellBorder() = BorderFactory.createMatteBorder(0, 1, 1, 0, JBColor.border())
