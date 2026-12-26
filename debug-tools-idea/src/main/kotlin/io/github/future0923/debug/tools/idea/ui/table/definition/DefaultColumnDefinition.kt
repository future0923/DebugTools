package io.github.future0923.debug.tools.idea.ui.table.definition

import javax.swing.table.TableCellEditor
import javax.swing.table.TableCellRenderer

/**
 * @author future0923
 */

class DefaultColumnDefinition(
    private val header: String,
    private val min: Int? = null,
    private val max: Int? = null,
    private val headerRenderer: TableCellRenderer? = null,
    private val cellRenderer: TableCellRenderer? = null,
    private val cellEditor: TableCellEditor? = null
) : TableColumnDefinition {

    constructor(
        tableHeaderRenderer: TableCellRenderer?,
        tableCellRenderer: TableCellRenderer?,
        tableCellEditor: TableCellEditor?
    ) : this("", 30, 30, tableHeaderRenderer, tableCellRenderer, tableCellEditor)

    constructor(
        headerName: String,
        tableCellRenderer: TableCellRenderer?,
        tableCellEditor: TableCellEditor?
    ) : this(headerName, null, null, null, tableCellRenderer, tableCellEditor)

    override fun headerName(): String = header
    override fun minWidth(): Int? = min
    override fun maxWidth(): Int? = max
    override fun tableHeaderRenderer(): TableCellRenderer? = headerRenderer
    override fun tableCellRenderer(): TableCellRenderer? = cellRenderer
    override fun tableCellEditor(): TableCellEditor? = cellEditor
}