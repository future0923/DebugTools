package io.github.future0923.debug.tools.idea.ui.table.header

import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import javax.swing.Icon
import javax.swing.SwingConstants
import javax.swing.JTable
import javax.swing.table.TableCellRenderer

/**
 * 在 Key 单元格内展示 Header 来源标签，不改变表格模型中的真实 Header Key。
 */
class HeaderSourceKeyCellRenderer(
    private val sourceProvider: (JTable, Int) -> HeaderDisplaySource?,
) : TableCellRenderer {

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int,
    ): Component {
        val source = sourceProvider(table, row)
        return JBLabel(value?.toString().orEmpty()).apply {
            font = table.font
            foreground = if (isSelected) table.selectionForeground else table.foreground
            isOpaque = true
            background = if (isSelected) table.selectionBackground else table.background
            verticalAlignment = SwingConstants.CENTER
            horizontalAlignment = SwingConstants.LEFT
            verticalTextPosition = SwingConstants.CENTER
            horizontalTextPosition = SwingConstants.RIGHT
            iconTextGap = JBUI.scale(8)
            border = JBUI.Borders.emptyLeft(10)
            if (source != null) {
                val colors = sourceColors(source)
                icon = SourceIcon(colors.foreground)
                toolTipText = DebugToolsBundle.message(source.bundleKey())
            } else {
                icon = null
                toolTipText = null
            }
        }
    }

    private fun sourceColors(source: HeaderDisplaySource): SourceColors {
        return when (source) {
            HeaderDisplaySource.METHOD -> SourceColors(
                foreground = JBColor(0x2563EB, 0x60A5FA),
            )
            HeaderDisplaySource.CONNECTION -> SourceColors(
                foreground = JBColor(0xD97706, 0xF59E0B),
            )
            HeaderDisplaySource.GLOBAL -> SourceColors(
                foreground = JBColor(0x16A34A, 0x22C55E),
            )
        }
    }

    private fun HeaderDisplaySource.bundleKey(): String {
        return when (this) {
            HeaderDisplaySource.METHOD -> "toolwindow.invoke.header.source.method"
            HeaderDisplaySource.CONNECTION -> "toolwindow.invoke.header.source.connection"
            HeaderDisplaySource.GLOBAL -> "toolwindow.invoke.header.source.global"
        }
    }

    private data class SourceColors(
        val foreground: Color,
    )

    private class SourceIcon(private val color: Color) : Icon {
        private val size = JBUI.scale(8)

        override fun paintIcon(component: Component?, graphics: Graphics, x: Int, y: Int) {
            val g = graphics.create() as Graphics2D
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.color = color
                g.fillOval(x, y + (iconHeight - size) / 2, size, size)
            } finally {
                g.dispose()
            }
        }

        override fun getIconWidth(): Int = size

        override fun getIconHeight(): Int = JBUI.scale(16)
    }
}
