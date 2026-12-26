package io.github.future0923.debug.tools.idea.ui.table.definition

import com.intellij.openapi.project.Project
import com.intellij.ui.AnActionButton
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import javax.swing.table.DefaultTableModel

/**
 * @author future0923
 */

interface TableDefinition<T: KeyValue> {

    fun project(): Project

    fun tableModel(tableOperator: TableOperator<T>): DefaultTableModel

    fun isCellEditable(row: Int, column: Int, tableOperator: TableOperator<T>): Boolean

    fun getKey(rowData: Array<Any?>): String

    fun columnDefinitions(tableOperator: TableOperator<T>): List<TableColumnDefinition>

    fun createRowData(): Array<Any?>

    fun createRowData(key: String, value: String): Array<Any?>

    fun createRowData(t: T): Array<Any?>

    fun actionButtons(tableOperator: TableOperator<T>): List<AnActionButton>

    fun getInstance(): T
}