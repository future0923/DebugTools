package io.github.future0923.debug.tools.idea.ui.tab

import com.intellij.ui.JBColor
import java.awt.FlowLayout
import javax.swing.JLabel
import javax.swing.JPanel

class TabTitleComponent(
    title: String,
) : JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)) {

    private val label = JLabel(title)

    private val badge = JLabel().apply {
        foreground = JBColor(0x22C55E, 0x4ADE80)
        isVisible = false
    }

    init {
        isOpaque = false
        add(label)
        add(badge)
    }

    /**
     * 点标记（大一点，像 IDEA）
     */
    fun setMarked(marked: Boolean) {
        if (marked) {
            badge.text = "●"   // 注意：用实心圆
            badge.isVisible = true
        } else {
            badge.isVisible = false
        }
        repaint()
    }

    /**
     * 数量标记 (2)
     */
    fun setCount(count: Int) {
        if (count > 0) {
            badge.text = "($count)"
            badge.isVisible = true
        } else {
            badge.isVisible = false
        }
        repaint()
    }

    fun setText(text: String) {
        label.text = text
    }

    fun titleText(): String = label.text

    fun badgeText(): String = if (badge.isVisible) badge.text else ""
}
