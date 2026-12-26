package io.github.future0923.debug.tools.idea.ui.table.header

import io.github.future0923.debug.tools.idea.ui.table.TableOperator
import com.intellij.ui.components.JBCheckBox
import io.github.future0923.debug.tools.idea.ui.table.model.KeyValue
import java.awt.Component
import java.awt.FlowLayout
import java.awt.event.ItemEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseListener
import javax.swing.JPanel
import javax.swing.JTable
import javax.swing.SwingConstants
import javax.swing.table.JTableHeader
import javax.swing.table.TableCellRenderer
import javax.swing.table.TableColumnModel

/**
 * 表头复选框渲染器。用于 全选/反选 整列或整表数据
 *
 * @author future0923
 */
class HeaderCheckBoxRenderer(
    private val tableOperator: TableOperator<KeyValue>
) : JBCheckBox(), TableCellRenderer, MouseListener {

    /**
     * 当前渲染的列（view index）
     */
    private var viewColumn: Int = -1

    /**
     * 是否处于按下状态，用于区分一次完整点击
     */
    private var mousePressed = false

    /**
     * 包裹 CheckBox 的容器，用于表头居中显示
     */
    private val container = JPanel(FlowLayout(FlowLayout.CENTER, 0, 0))

    init {
        horizontalAlignment = CENTER
        isSelected = true
        isBorderPainted = false
        isFocusPainted = false

        addItemListener { itemEvent ->
            if (itemEvent.source is JBCheckBox) {
                val selected = itemEvent.stateChange == ItemEvent.SELECTED
                for (row in 0 until tableOperator.getTable().rowCount) {
                    tableOperator.setValueAt(row, 0, selected)
                }
            }
        }

        container.isOpaque = false
        container.add(this)
    }

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        viewColumn = column
        return container
    }

    override fun mousePressed(e: MouseEvent) {
        mousePressed = true
    }

    override fun mouseClicked(e: MouseEvent) {
        if (!mousePressed) return
        mousePressed = false

        val header = e.source as JTableHeader
        val table = header.table
        val columnModel: TableColumnModel = table.columnModel
        val clickedViewColumn = columnModel.getColumnIndexAtX(e.x)
        if (clickedViewColumn == viewColumn && e.clickCount == 1) {
            doClick()
            header.repaint()
        }
    }

    override fun mouseReleased(e: MouseEvent) = Unit
    override fun mouseEntered(e: MouseEvent) = Unit
    override fun mouseExited(e: MouseEvent) = Unit
}
