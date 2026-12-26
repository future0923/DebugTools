package io.github.future0923.debug.tools.idea.ui.table.definition

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import javax.swing.table.DefaultTableModel

/**
 * @author future0923
 */

abstract class AbstractTableDefinition<T: KeyValue>(
    protected var project: Project,
) : TableDefinition<T> {

    override fun project(): Project = project

    override fun tableModel(tableOperator: TableOperator<T>): DefaultTableModel {
        val columnNames = columnDefinitions(tableOperator).map { it.headerName() }.toTypedArray()
        return object : DefaultTableModel(null, columnNames) {
            override fun isCellEditable(row: Int, column: Int): Boolean {
                return this@AbstractTableDefinition.isCellEditable(row, column, tableOperator)
            }
        }
    }

    override fun isCellEditable(row: Int, column: Int, tableOperator: TableOperator<T>): Boolean = true

    override fun getKey(rowData: Array<Any?>): String {
        return if (rowData.size > 1) rowData[1]?.toString().orEmpty() else ""
    }
}
