package io.github.future0923.debug.tools.idea.ui.table.listener

/**
 * @author future0923
 */
abstract class TableDataChangeAdapter : TableDataChangeListener {

    override fun onInsert(row: Int, column: Int) = Unit

    override fun onDelete(row: Int, column: Int) = Unit

    override fun onUpdate(row: Int, column: Int) = Unit
}