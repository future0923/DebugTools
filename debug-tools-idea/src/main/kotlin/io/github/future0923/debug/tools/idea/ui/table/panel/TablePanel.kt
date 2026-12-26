package io.github.future0923.debug.tools.idea.ui.table.panel

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.ui.AnActionButton
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.hutool.core.convert.Convert
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.button.AbstractAnActionButton
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.definition.TableColumnDefinition
import io.github.future0923.debug.tools.idea.ui.table.definition.TableDefinition
import io.github.future0923.debug.tools.idea.ui.table.listener.TableCellListener
import io.github.future0923.debug.tools.idea.ui.table.listener.TableDataChangeListener
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.BorderLayout
import java.awt.event.MouseListener
import javax.swing.JPanel
import javax.swing.JComponent
import javax.swing.event.TableModelEvent
import javax.swing.table.DefaultTableModel
import javax.swing.table.TableCellEditor
import javax.swing.table.TableCellRenderer
import javax.swing.table.TableColumnModel

/**
 * @author future0923
 */
abstract class TablePanel<T : KeyValue>(
    private val tableDefinition: TableDefinition<T>,
) : JBPanel<TablePanel<T>>(), TableOperator<T>, TableCellListener, LocalizableUi {

    private val tableCardLayout = TableCardLayout()
    private val tablePanel = JPanel(tableCardLayout)
    protected val tableModel: DefaultTableModel = tableDefinition.tableModel(this)
    private val table = SelectableSortableTable()
    private val dataChangeListeners = mutableListOf<TableDataChangeListener>()
    private val actionButtons = mutableListOf<AnActionButton>()
    private val toolbarContent = JBPanel<Nothing>(BorderLayout())
    private val pairPanel = PairPanel(tableDefinition.project())
    private var showTableUi = true
    protected var suppressDataChangeEvents = false
    private val convertAction = object : AbstractAnActionButton(
        "Table ⇄ Pair",
        DebugToolsIcons.TableConvertPair
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            showTableUi = !showTableUi
            tableCardLayout.show(
                tablePanel,
                if (showTableUi) TableCardLayout.TABLE_KEY else TableCardLayout.PAIR_KEY
            )
        }
    }
    val rightActionGroup = DefaultActionGroup().apply {
        add(convertAction)
    }

    init {
        layout = BorderLayout()
        table.model = tableModel
        table.autoResizeMode = JBTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS
        table.border = null
        table.selectionBackground = null
        table.rowHeight = 35
        table.fillsViewportHeight = true
        // 焦点移出表格时提交当前单元格，避免点击其它区域后输入值仍停留在编辑器里。
        table.putClientProperty("terminateEditOnFocusLost", true)

        val columnDefinitions = tableDefinition.columnDefinitions(this)
        val columnModel: TableColumnModel = table.columnModel
        for (i in 0 until columnModel.columnCount) {
            val tableColumn = columnModel.getColumn(i)
            val columnDefinition: TableColumnDefinition = columnDefinitions[i]

            val tableHeaderRenderer: TableCellRenderer? = columnDefinition.tableHeaderRenderer()
            if (tableHeaderRenderer != null) {
                tableColumn.headerRenderer = tableHeaderRenderer
                table.tableHeader.addMouseListener(tableHeaderRenderer as MouseListener)
            }

            val tableCellRenderer: TableCellRenderer? = columnDefinition.tableCellRenderer()
            if (tableCellRenderer != null) {
                tableColumn.cellRenderer = tableCellRenderer
            }

            val tableCellEditor: TableCellEditor? = columnDefinition.tableCellEditor()
            if (tableCellEditor != null) {
                tableColumn.cellEditor = tableCellEditor
            }

            columnDefinition.minWidth()?.let { tableColumn.minWidth = it }
            columnDefinition.maxWidth()?.let {
                tableColumn.maxWidth = it
                tableColumn.preferredWidth = it
                tableColumn.width = it
            }
        }

        val keyValuePanel = JPanel(BorderLayout())
        actionButtons.addAll(tableDefinition.actionButtons(this))
        if (CollUtil.isNotEmpty(actionButtons)) {
            val actionToolbar = ActionManager.getInstance()
                .createActionToolbar("tableActionToolbar", DefaultActionGroup(actionButtons), true)
            actionToolbar.targetComponent = this
            actionToolbar.component.border = null
            val rightToolbar = ActionManager.getInstance()
                .createActionToolbar("tableActionToolbarRight", rightActionGroup, true)
            rightToolbar.targetComponent = this
            rightToolbar.component.border = null
            val toolbar = JPanel(BorderLayout()).apply {
                add(actionToolbar.component, BorderLayout.WEST)
                add(toolbarContent, BorderLayout.CENTER)
                add(rightToolbar.component, BorderLayout.EAST)
            }
            add(toolbar, BorderLayout.NORTH)
        }
        val jbScrollPane = JBScrollPane(table).apply {
            border = JBUI.Borders.empty()
            minimumSize = JBUI.size(100, 140)
        }
        keyValuePanel.add(jbScrollPane, BorderLayout.CENTER)
        tablePanel.add(keyValuePanel, TableCardLayout.TABLE_KEY)
        tablePanel.add(pairPanel, TableCardLayout.PAIR_KEY)
        add(tablePanel, BorderLayout.CENTER)
        tableCardLayout.show(tablePanel, TableCardLayout.TABLE_KEY)
        initListener()
    }

    /** 在左右原生工具栏之间插入轻量配置组件，保持表格工具栏为单行。 */
    protected fun setToolbarContent(component: JComponent) {
        toolbarContent.removeAll()
        toolbarContent.add(component, BorderLayout.WEST)
        toolbarContent.revalidate()
        toolbarContent.repaint()
    }

    private fun initListener() {
        table.addTableCellListener(this)
        tableModel.addTableModelListener { event ->
            if (suppressDataChangeEvents) {
                return@addTableModelListener
            }
            when (event.type) {
                TableModelEvent.INSERT -> dataChangeListeners.forEach { it.onInsert(event.firstRow, event.column) }
                TableModelEvent.DELETE -> dataChangeListeners.forEach { it.onDelete(event.firstRow, event.column) }
                TableModelEvent.UPDATE -> dataChangeListeners.forEach { it.onUpdate(event.firstRow, event.column) }
            }
        }
        tableCardLayout.register(TableCardLayout.PAIR_KEY, ::convertTableToPair)
        tableCardLayout.register(TableCardLayout.TABLE_KEY, ::convertPairToTable)
    }

    override fun getTable(): JBTable = table

    override open fun insertRowData(row: Int, data: Array<Any?>) {
        tableModel.insertRow(row, data)
    }

    override open fun addRowData(data: Array<Any?>) {
        stopCellEditing()
        tableModel.addRow(data)
    }

    override fun setValueAt(row: Int, data: Array<Any?>) {
        data.forEachIndexed { index, item -> tableModel.setValueAt(item, row, index) }
    }

    override fun setValueAt(row: Int, column: Int, data: Any?) {
        tableModel.setValueAt(data, row, column)
    }

    override fun getValueAt(row: Int, column: Int): Any? = tableModel.getValueAt(row, column)

    override open fun removeSelectRow() {
        stopCellEditing()
        val selectedRow = table.selectedRow
        if (selectedRow != -1) {
            tableModel.removeRow(selectedRow)
        }
    }

    override open fun removeAllRow() {
        stopCellEditing()
        tableModel.rowCount = 0
    }

    override fun stopCellEditing() {
        if (table.isEditing) {
            table.cellEditor?.stopCellEditing()
        }
    }

    override fun addDataChangeListener(listener: TableDataChangeListener) {
        dataChangeListeners.add(listener)
    }

    private fun convertTableToPair() {
        stopCellEditing()
        pairPanel.text = getPairText()
    }

    protected fun getPairText(): String {
        val keyValues = getTableData(DataType.ALL)
        if (CollUtil.isEmpty(keyValues)) {
            return ""
        }
        val sb = StringBuilder()
        keyValues.forEach { keyValue ->
            if (keyValue.selected != true) {
                sb.append("#")
            }
            sb.append(keyValue.key).append(": ").append(keyValue.value).append("\n")
        }
        return sb.toString()
    }

    private fun convertPairToTable() {
        stopCellEditing()
        removeAllRow()
        getPairData().forEach { keyValue ->
            addRowData(
                arrayOf(
                    keyValue.selected,
                    keyValue.key,
                    keyValue.value
                )
            )
        }
    }

    override open fun getTableData(dataType: DataType): List<T> {
        val result = mutableListOf<T>()
        for (row in 0 until tableModel.rowCount) {
            val selected = Convert.toBool(tableModel.getValueAt(row, 0), true)
            if (selected && dataType == DataType.UNSELECTED) {
                continue
            }
            if (!selected && dataType == DataType.SELECTED) {
                continue
            }

            val instance = tableDefinition.getInstance().apply {
                this.selected = selected
                tableModel.getValueAt(row, 1)?.let { key = it.toString() }
                tableModel.getValueAt(row, 2)?.let { value = it.toString() }
                if (tableModel.columnCount > 3) {
                    otherValues = (3 until tableModel.columnCount)
                        .map { column -> tableModel.getValueAt(row, column) }
                }
            }

            result.add(instance)
        }
        return result
    }

    override fun getPairData(dataType: DataType): List<T> {
        return pairPanel.text
            .lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                val normalized = line.replace("：", ":")

                val index = normalized.indexOf(":")
                if (index <= 0) return@mapNotNull null

                val rawKey = normalized.substring(0, index).trim()
                val value = normalized.substring(index + 1).trim()
                val selected = !rawKey.startsWith("#")

                if (selected && dataType == DataType.UNSELECTED) {
                    return@mapNotNull null
                }
                if (!selected && dataType == DataType.SELECTED) {
                    return@mapNotNull null
                }

                getInstance(
                    selected,
                    rawKey.removePrefix("#").trim(),
                    value
                )
            }
            .toList()
    }

    override open fun getData(dataType: DataType): List<T> {
        return if (currentShowTable()) getTableData(dataType) else getPairData(dataType)
    }

    override fun currentShowTable(): Boolean {
        return showTableUi
    }

    override fun refreshBundle() {
        val columnDefinitions = tableDefinition.columnDefinitions(this)
        for (i in 0 until minOf(table.columnModel.columnCount, columnDefinitions.size)) {
            table.columnModel.getColumn(i).headerValue = columnDefinitions[i].headerName()
        }

        val refreshedActions = tableDefinition.actionButtons(this)
        actionButtons.zip(refreshedActions).forEach { (current, refreshed) ->
            current.templatePresentation.text = refreshed.templatePresentation.text
            current.templatePresentation.description = refreshed.templatePresentation.description
        }

        table.tableHeader.revalidate()
        table.tableHeader.repaint()
        revalidate()
        repaint()
    }
}
