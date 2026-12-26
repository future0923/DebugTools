package io.github.future0923.debug.tools.idea.ui.table.panel

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.table.JBTable
import io.github.future0923.debug.tools.idea.ui.button.AbstractButton
import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.definition.KeyValueTableDefinition
import io.github.future0923.debug.tools.idea.ui.table.listener.TableDataChangeListener
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import javax.swing.Icon

/**
 * 表格操作列按钮容器需要稳定布局，避免 renderer/editor 切换或 hover 时按钮横向跳动。
 */
class ActionTablePanelTest : BasePlatformTestCase() {

    fun testActionButtonsUseFixedSlotsWithoutFlowLayoutGaps() {
        val panel = ActionTablePanel(TestActionButton(), TestActionButton(), TestActionButton())
        panel.setSize(panel.preferredSize)
        panel.doLayout()

        assertEquals(3 * 24, panel.preferredSize.width)
        assertEquals(24, panel.preferredSize.height)
        panel.components.forEachIndexed { index, component ->
            assertEquals(index * 24, component.x)
            assertEquals(0, component.y)
            assertEquals(24, component.width)
            assertEquals(24, component.height)
            assertEquals(component.preferredSize, component.minimumSize)
            assertEquals(component.preferredSize, component.maximumSize)
        }
    }

    fun testActionButtonsStayCenteredWhenCellSizeChanges() {
        val panel = ActionTablePanel(TestActionButton(), TestActionButton(), TestActionButton())
        panel.setSize(160, 35)
        panel.doLayout()

        val expectedStartX = (160 - 3 * 24) / 2
        val expectedY = (35 - 24) / 2
        panel.components.forEachIndexed { index, component ->
            assertEquals(expectedStartX + index * 24, component.x)
            assertEquals(expectedY, component.y)
            assertEquals(24, component.width)
            assertEquals(24, component.height)
        }
    }

    fun testKeyValueActionColumnLeavesRoomForCenteredActionButton() {
        val actionColumn = KeyValueTableDefinition(project).columnDefinitions(TestTableOperator()).last()

        assertEquals(30, actionColumn.minWidth())
        assertEquals(80, actionColumn.maxWidth())
    }

    private class TestActionButton : AbstractButton() {
        init {
            icon = EmptyIcon
        }
    }

    private class TestTableOperator : TableOperator<KeyValue> {
        override fun getTable(): JBTable = JBTable()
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

    private object EmptyIcon : Icon {
        override fun paintIcon(c: java.awt.Component?, g: java.awt.Graphics?, x: Int, y: Int) = Unit
        override fun getIconWidth(): Int = 16
        override fun getIconHeight(): Int = 16
    }
}
