package io.github.future0923.debug.tools.idea.ui.table.definition

import javax.swing.table.TableCellEditor
import javax.swing.table.TableCellRenderer

/**
 * @author future0923
 */
interface TableColumnDefinition {

    /**
     * 表头列名称
     */
    fun headerName(): String

    /**
     * 最小列宽
     */
    fun minWidth(): Int?

    /**
     * 最大列宽
     */
    fun maxWidth(): Int?

    /**
     * 表头列渲染器
     */
    fun tableHeaderRenderer(): TableCellRenderer?

    /**
     * 表格单元格渲染器
     */
    fun tableCellRenderer(): TableCellRenderer?

    /**
     * 表格单元格编辑器
     */
    fun tableCellEditor(): TableCellEditor?

}
