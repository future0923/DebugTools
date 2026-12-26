package io.github.future0923.debug.tools.idea.ui.combobox

import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.BasicStroke
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * 设置页中用于展示标签集合的自绘流式面板。
 */
class TagFlowPanel(
    tags: Collection<String>,
    private val maxWidth: Int = 360,
    private val emptyText: String = DebugToolsBundle.message("setting.tag.flow.empty")
) : JPanel() {

    private var tags: List<String> = tags.distinct()
    private var clickHandler: ((MouseEvent) -> Unit)? = null
    private var hovered = false

    init {
        layout = FlowLayout(FlowLayout.LEFT, 3, 1)
        isOpaque = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)

        preferredSize = Dimension(maxWidth, JBUI.scale(28))
        minimumSize = Dimension(maxWidth, JBUI.scale(28))
        maximumSize = Dimension(Int.MAX_VALUE, JBUI.scale(28))

        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }

            override fun mouseClicked(e: MouseEvent) {
                clickHandler?.invoke(e)
            }
        })

        renderTags()
    }

    fun setOnClick(handler: (MouseEvent) -> Unit) {
        clickHandler = handler
    }

    fun setTags(newTags: Collection<String>) {
        tags = newTags.distinct()
        renderTags()
        revalidate()
        repaint()
    }

    fun getTags(): List<String> = tags.toList()

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        val ins = insets
        val arc = JBUI.scale(6).toDouble()
        val x = ins.left + 0.5
        val y = ins.top + 0.5
        val w = width.toDouble() - ins.left - ins.right - 1.0
        val h = height.toDouble() - ins.top - ins.bottom - 1.0

        val rect = RoundRectangle2D.Double(x, y, w, h, arc, arc)

        // 背景尽量贴近 IDEA 普通输入框
        g2.color = JBColor.namedColor(
            "TextField.background",
            JBColor(0xFFFFFF, 0x3C3F41)
        )
        g2.fill(rect)

        // hover 只做非常轻微变化，不要太抢眼
        g2.stroke = BasicStroke(1f)
        g2.color = if (hovered) {
            JBColor.namedColor(
                "Component.hoverBorderColor",
                JBColor(0xCFCFCF, 0x5A5D60)
            )
        } else {
            JBColor.namedColor(
                "Component.borderColor",
                JBColor(0xD0D0D0, 0x5A5D60)
            )
        }
        g2.draw(rect)

        g2.dispose()
        super.paintComponent(g)
    }

    override fun doLayout() {
        super.doLayout()
        val count = componentCount
        if (count == 0) return

        val ins = insets
        var maxHeight = 0
        for (i in 0 until count) {
            maxHeight = maxOf(maxHeight, getComponent(i).height)
        }

        val available = height - ins.top - ins.bottom
        val y = ins.top + maxOf(0, (available - maxHeight) / 2)
        for (i in 0 until count) {
            val comp = getComponent(i)
            comp.setLocation(comp.x, y)
        }
    }

    private fun renderTags() {
        removeAll()

        if (tags.isEmpty()) {
            add(JLabel(emptyText).apply {
                foreground = JBColor.GRAY
                border = JBUI.Borders.empty(0, 4)
            })
            toolTipText = null
            return
        }

        val values = tags.distinct()
        toolTipText = values.joinToString("、")

        var currentWidth = 6
        var visibleCount = 0
        val moreWidth = 38

        for (tag in values) {
            val tagComponent = createTagComponent(tag)
            val tagWidth = tagComponent.preferredSize.width + 3

            if (currentWidth + tagWidth + moreWidth > maxWidth - 10) {
                break
            }

            add(tagComponent)
            currentWidth += tagWidth
            visibleCount++
        }

        if (visibleCount < values.size) {
            val hidden = values.drop(visibleCount)
            add(createTagComponent("+${values.size - visibleCount}...").apply {
                toolTipText = hidden.joinToString("、")
            })
        }
    }

    private fun createTagComponent(text: String): JComponent {
        return JLabel(text).apply {
            val tagBg = JBColor.namedColor(
                "ActionButton.hoverBackground",
                JBColor(0xF2F2F2, 0x4A4D50)
            )

            val tagBorder = JBColor.namedColor(
                "Component.borderColor",
                JBColor(0xCCCCCC, 0x5A5D60)
            )

            border = JBUI.Borders.compound(
                JBUI.Borders.customLine(tagBorder, 1),
                JBUI.Borders.empty(0, 6)
            )
            font = font.deriveFont(11f)
            background = tagBg
            isOpaque = true
        }
    }
}
