package io.github.future0923.debug.tools.idea.ui.table.listener

/**
 * @author future0923
 */
interface TableDataChangeListener {

    fun onInsert(row: Int, column: Int)

    fun onDelete(row: Int, column: Int)

    fun onUpdate(row: Int, column: Int)

}