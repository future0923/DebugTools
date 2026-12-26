package io.github.future0923.debug.tools.idea.ui.table.listener

import java.util.EventObject

/**
 * @author future0923
 */
interface TableCellListener {

    /**
     * 监听当单元格编辑时
     *
     * @param row    行
     * @param column 列
     * @param event  事件
     */
    fun onEditCellAt(row: Int, column: Int, event: EventObject?)
}