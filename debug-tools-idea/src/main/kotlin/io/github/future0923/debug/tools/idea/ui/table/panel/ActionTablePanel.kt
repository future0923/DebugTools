package io.github.future0923.debug.tools.idea.ui.table.panel

import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import java.awt.Dimension
import java.awt.LayoutManager
import javax.swing.JComponent

/**
 * @author future0923
 */
class ActionTablePanel(vararg components: JComponent) : JBPanel<ActionTablePanel>(
    CenteredActionLayout()
) {
    init {
        isOpaque = false
        components.forEach { component ->
            val slotSize = JBUI.size(ACTION_SLOT_SIZE, ACTION_SLOT_SIZE)
            component.minimumSize = slotSize
            component.preferredSize = slotSize
            component.maximumSize = slotSize
            add(component)
        }
        preferredSize = Dimension(JBUI.scale(ACTION_SLOT_SIZE * components.size), JBUI.scale(ACTION_SLOT_SIZE))
    }

    companion object {
        const val ACTION_SLOT_SIZE = 24
    }

    /**
     * 将行内操作按钮作为一个固定宽度按钮组居中放置，避免在高行或宽操作列内贴左上角。
     */
    private class CenteredActionLayout : LayoutManager {
        override fun addLayoutComponent(name: String?, comp: java.awt.Component?) = Unit

        override fun removeLayoutComponent(comp: java.awt.Component?) = Unit

        override fun preferredLayoutSize(parent: java.awt.Container): Dimension {
            return Dimension(
                JBUI.scale(ACTION_SLOT_SIZE * parent.componentCount),
                JBUI.scale(ACTION_SLOT_SIZE)
            )
        }

        override fun minimumLayoutSize(parent: java.awt.Container): Dimension = preferredLayoutSize(parent)

        override fun layoutContainer(parent: java.awt.Container) {
            val slotSize = JBUI.scale(ACTION_SLOT_SIZE)
            val totalWidth = slotSize * parent.componentCount
            val startX = ((parent.width - totalWidth) / 2).coerceAtLeast(0)
            val y = ((parent.height - slotSize) / 2).coerceAtLeast(0)
            for (index in 0 until parent.componentCount) {
                parent.getComponent(index).setBounds(startX + index * slotSize, y, slotSize, slotSize)
            }
        }
    }
}
