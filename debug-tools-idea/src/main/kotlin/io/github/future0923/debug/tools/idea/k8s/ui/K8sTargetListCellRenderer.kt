package io.github.future0923.debug.tools.idea.k8s.ui

import com.intellij.ui.JBColor
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetItem
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetType
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.BorderLayout
import java.awt.Component
import java.awt.FlowLayout
import java.awt.Font
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListCellRenderer
import javax.swing.SwingConstants

class K8sTargetListCellRenderer : ListCellRenderer<K8sTargetItem> {
    private val panel = JPanel(BorderLayout(JBUI.scale(8), 0))
    private val leftPanel = JPanel(BorderLayout(JBUI.scale(6), 0))
    private val iconLabel = JLabel()
    private val nameLabel = JLabel()
    private val integratedIconLabel = JLabel(DebugToolsIcons.K8sIcons.Integrated).apply {
        toolTipText = "Integrated with DebugTools"
    }
    private val nameBadgePanel = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
        isOpaque = false
        add(nameLabel)
        add(integratedIconLabel)
    }
    private val statusLabel = JLabel()

    init {
        panel.border = JBUI.Borders.empty(4, 8)
        leftPanel.isOpaque = false
        leftPanel.add(iconLabel, BorderLayout.WEST)
        leftPanel.add(nameBadgePanel, BorderLayout.CENTER)

        statusLabel.horizontalAlignment = SwingConstants.RIGHT
        statusLabel.font = statusLabel.font.deriveFont(Font.PLAIN, JBUIScale.scale(11f))

        panel.add(leftPanel, BorderLayout.CENTER)
        panel.add(statusLabel, BorderLayout.EAST)
    }

    override fun getListCellRendererComponent(
        list: JList<out K8sTargetItem>,
        value: K8sTargetItem?,
        index: Int,
        isSelected: Boolean,
        cellHasFocus: Boolean
    ): Component {
        if (value == null) {
            nameLabel.text = ""
            statusLabel.text = ""
            iconLabel.icon = null
            integratedIconLabel.isVisible = false
            return panel
        }

        iconLabel.icon = if (value.type == K8sTargetType.DEPLOYMENT) {
            DebugToolsIcons.K8sIcons.Deployment
        } else {
            DebugToolsIcons.K8sIcons.Pod
        }

        nameLabel.text = value.name
        nameLabel.font = nameLabel.font.deriveFont(if (isSelected) Font.BOLD else Font.PLAIN)

        integratedIconLabel.isVisible = value.hasDebugTools

        statusLabel.text = value.status
        val isReady = "Running".equals(value.status, ignoreCase = true) ||
                value.status.contains("ready") && !value.status.startsWith("0/")

        if (isSelected) {
            panel.background = list.selectionBackground
            nameLabel.foreground = list.selectionForeground
            statusLabel.foreground = list.selectionForeground
        } else {
            panel.background = if (index % 2 == 0) list.background else JBColor(0xF9F9F9, 0x2B2D30)
            nameLabel.foreground = list.foreground
            statusLabel.foreground = if (isReady) JBColor(0x388E3C, 0x4CAF50) else JBColor.GRAY
        }

        return panel
    }
}
