package io.github.future0923.debug.tools.idea.ui.table.cell

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.table.JBTable
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.listener.TableDataChangeListener
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import io.github.future0923.debug.tools.idea.ui.text.TextField
import java.awt.Color
import javax.swing.table.DefaultTableModel

/**
 * 校验选中背景被清空时，文本单元格编辑器仍继承表格背景，避免点击后出现默认白色块。
 */
class TextAutoCompletionCellEditorTest : BasePlatformTestCase() {

    fun testEditorFallsBackToTableBackgroundWhenSelectionBackgroundIsNull() {
        val tableBackground = Color(238, 242, 248)
        val table = JBTable(DefaultTableModel(arrayOf(arrayOf("keyword")), arrayOf("key"))).apply {
            background = tableBackground
            selectionBackground = null
        }
        val editor = TextAutoCompletionCellEditor(project, { TextField(project) }, TestTableOperator(table))

        val component = editor.getTableCellEditorComponent(table, "keyword", true, 0, 0)

        assertEquals(tableBackground, component.background)
    }

    private class TestTableOperator(
        private val table: JBTable,
    ) : TableOperator<KeyValue> {

        override fun getTable(): JBTable = table
        override fun getTableData(dataType: DataType): List<KeyValue> = emptyList()
        override fun getPairData(dataType: DataType): List<KeyValue> = emptyList()
        override fun getData(dataType: DataType): List<KeyValue> = emptyList()
        override fun getInstance(enable: Boolean, key: String, value: String): KeyValue = KeyValue(enable, key, value)
        override fun insertRowData(row: Int, data: Array<Any?>) = Unit
        override fun addRowData(data: Array<Any?>) = Unit
        override fun setValueAt(row: Int, data: Array<Any?>) = Unit
        override fun setValueAt(row: Int, column: Int, data: Any?) = Unit
        override fun getValueAt(row: Int, column: Int): Any? = null
        override fun removeSelectRow() = Unit
        override fun removeAllRow() = Unit
        override fun stopCellEditing() = Unit
        override fun addDataChangeListener(listener: TableDataChangeListener) = Unit
        override fun currentShowTable(): Boolean = true
    }
}
