package io.github.future0923.debug.tools.idea.ui.table.panel

import io.github.future0923.debug.tools.idea.ui.table.listener.TableCellListener
import io.github.future0923.debug.tools.idea.utils.EventUtils
import com.intellij.ui.table.JBTable
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.EventObject
import javax.swing.table.DefaultTableModel
import javax.swing.table.TableCellEditor

/**
 * 点击表头可以选中排序的JBTable
 *
 * @author future0923
 */
class SelectableSortableTable : JBTable() {

    private val tableCellListeners = mutableListOf<TableCellListener>()

    init {
        tableHeader.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (EventUtils.isMouseLeftDoubleClickEvent(e)) {
                    sortRowData()
                }
            }
        })
    }

    override fun editCellAt(row: Int, column: Int, e: EventObject?): Boolean {
        val canEdit = super.editCellAt(row, column, e)
        if (canEdit) {
            tableCellListeners.forEach { it.onEditCellAt(row, column, e) }
        }
        return canEdit
    }

    fun addTableCellListener(tableCellListener: TableCellListener) {
        tableCellListeners.add(tableCellListener)
    }

    fun sortRowData() {
        if (isEditing) {
            val editor: TableCellEditor? = cellEditor
            editor?.stopCellEditing()
        }

        val model = dataModel as DefaultTableModel
        val rowCount = model.rowCount
        val columnCount = model.columnCount

        val selectedRows = mutableListOf<Array<Any?>>()
        val unselectedRows = mutableListOf<Array<Any?>>()
        val removableIndexes = mutableListOf<Int>()

        for (row in 0 until rowCount) {
            val firstCell = model.getValueAt(row, 0)
            val data = Array<Any?>(columnCount) { col -> model.getValueAt(row, col) }
            val selected = firstCell is Boolean && firstCell
            if (selected) {
                selectedRows.add(data)
            } else {
                unselectedRows.add(data)
            }
            removableIndexes.add(row)
        }

        for (i in removableIndexes.size - 1 downTo 0) {
            model.removeRow(removableIndexes[i])
        }

        selectedRows.forEach(model::addRow)
        unselectedRows.forEach(model::addRow)
    }
}