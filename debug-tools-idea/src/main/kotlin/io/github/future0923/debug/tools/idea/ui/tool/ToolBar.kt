package io.github.future0923.debug.tools.idea.ui.tool

import com.intellij.util.ui.JBDimension
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.ActionEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.AbstractButton
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JToggleButton
import javax.swing.JToolBar

/**
 * DebugTools 面板工具栏基类，统一按钮和开关按钮样式。
 */
open class ToolBar : JToolBar(), LocalizableUi {

    private val localizableTips = mutableListOf<Pair<AbstractButton, () -> String>>()

    init {
        isOpaque = false
        isFloatable = false
    }

    fun genButton(
        tipProvider: () -> String,
        icon: Icon,
        hoverIcon: Icon,
        consumer: (ActionEvent) -> Unit,
    ): JButton {
        return genButton(tipProvider(), icon, hoverIcon, consumer).also { button ->
            localizableTips.add(button to tipProvider)
        }
    }

    fun genButton(
        tip: String,
        icon: Icon,
        hoverIcon: Icon,
        consumer: (ActionEvent) -> Unit,
    ): JButton {
        val button = JButton()
        button.toolTipText = tip
        button.isContentAreaFilled = false
        button.isOpaque = false
        button.isBorderPainted = false
        button.isFocusPainted = false
        button.addActionListener(consumer)
        button.icon = icon
        button.preferredSize = JBDimension(50, 30)
        // hover 时只切换图标，不写入背景色，避免主题切换后残留旧主题颜色。
        button.addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                button.icon = hoverIcon
            }

            override fun mouseExited(e: MouseEvent) {
                button.icon = icon
            }
        })
        add(button)
        return button
    }

    fun genToggleButton(
        tipProvider: () -> String,
        icon: Icon,
        consumer: (Boolean) -> Unit,
        selected: Boolean,
    ): JToggleButton {
        return genToggleButton(tipProvider(), icon, consumer, selected).also { button ->
            localizableTips.add(button to tipProvider)
        }
    }

    /**
     * 创建带选中状态的工具栏开关按钮。
     */
    fun genToggleButton(
        tip: String,
        icon: Icon,
        consumer: (Boolean) -> Unit,
        selected: Boolean,
    ): JToggleButton {
        val button = ToolbarToggleButton()
        button.toolTipText = tip
        button.isContentAreaFilled = false
        button.isOpaque = false
        button.isBorderPainted = false
        button.isFocusPainted = false
        button.icon = icon
        button.isSelected = selected
        button.preferredSize = JBDimension(50, 30)
        button.addActionListener {
            consumer(button.isSelected)
        }
        button.addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                button.repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                button.repaint()
            }
        })
        add(button)
        return button
    }

    override fun refreshBundle() {
        localizableTips.forEach { (button, tipProvider) ->
            button.toolTipText = tipProvider()
        }
        revalidate()
        repaint()
    }

    /**
     * 工具栏选中态只画底部短线，不缓存按钮背景色。
     */
    private class ToolbarToggleButton : JToggleButton() {
        override fun paintComponent(graphics: Graphics) {
            super.paintComponent(graphics)
            if (!isSelected) {
                return
            }
            val g2 = graphics.create() as Graphics2D
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2.color = JBColor.namedColor("DebugTools.Toolbar.selectedUnderline", JBColor(0x3574F0, 0x548AF7))
                val width = JBUI.scale(22)
                val height = JBUI.scale(2)
                val x = (this.width - width) / 2
                val y = this.height - JBUI.scale(3)
                g2.fillRoundRect(x, y, width, height, height, height)
            } finally {
                g2.dispose()
            }
        }
    }
}
