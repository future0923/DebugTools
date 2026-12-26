package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.ui.JBColor
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.scale.JBUIScale
import com.intellij.ui.speedSearch.ListWithFilter
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.ServerDisplayValue
import io.github.future0923.debug.tools.idea.model.VirtualMachineDescriptorDTO
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.ScrollPaneConstants
import javax.swing.ToolTipManager

/**
 * 展示可附着 JVM 列表，并维护刷新、选择和附着按钮状态。
 */
class AttachServerPanel(
    private val onRefresh: () -> Unit,
    private val onAttach: (VirtualMachineDescriptorDTO) -> Unit,
    private val onCancel: () -> Unit = {},
) : JPanel(BorderLayout()) {

    private val model = DefaultListModel<VirtualMachineDescriptorDTO>()
    private val titleLabel = JBLabel(DebugToolsBundle.message("attach.server.content.title"))
    private val summaryLabel = JBLabel()

    internal val jvmList = object : JBList<VirtualMachineDescriptorDTO>(model) {
        override fun getToolTipText(event: MouseEvent): String? {
            val index = locationToIndex(event.point)
            if (index < 0) return null
            val bounds = getCellBounds(index, index) ?: return null
            if (!bounds.contains(event.point)) return null
            return model.getElementAt(index).displayName.ifBlank { null }
        }
    }
    internal val cancelButton = JButton(DebugToolsBundle.message("action.cancel"))
    internal val refreshButton = JButton(DebugToolsBundle.message("action.refresh"))
    internal val attachButton = JButton(DebugToolsBundle.message("action.attach"))
    internal val fullNameValue = JBTextArea(1, 1).apply {
        isEditable = false
        isFocusable = false
        isOpaque = false
        lineWrap = true
        wrapStyleWord = false
        border = JBUI.Borders.empty()
        foreground = JBColor.GRAY
        font = Font(Font.MONOSPACED, font.style, font.size)
    }
    internal val moduleValue = detailValueLabel()
    internal val projectValue = detailValueLabel()
    internal val configurationValue = detailValueLabel()
    private val fullNameRow = mutableListOf<JComponent>()
    private val configurationRow = mutableListOf<JComponent>()
    private val moduleRow = mutableListOf<JComponent>()
    private val projectRow = mutableListOf<JComponent>()
    internal val listScrollPane = JBScrollPane(jvmList).apply {
        border = JBUI.Borders.customLine(JBColor.border(), 1)
        horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
    }
    internal val detailPanel = createDetailPanel()

    init {
        border = JBUI.Borders.empty(8, 12, 8, 12)
        preferredSize = Dimension(560, 430)

        add(createHeaderPanel(), BorderLayout.NORTH)
        add(createContentPanel(), BorderLayout.CENTER)
        add(createButtonPanel(), BorderLayout.SOUTH)

        showLoading()
    }

    /**
     * 将面板切换到扫描态，避免刷新过程中保留旧选择。
     */
    fun showLoading() {
        model.clear()
        jvmList.emptyText.text = DebugToolsBundle.message("attach.server.scanning")
        summaryLabel.text = DebugToolsBundle.message("attach.server.scanning")
        attachButton.isEnabled = false
        updateDetails()
    }

    /**
     * 用最新扫描结果刷新列表，并默认选中第一个 JVM 以减少一次点击。
     */
    fun showServers(servers: List<VirtualMachineDescriptorDTO>) {
        model.clear()
        servers.forEach(model::addElement)
        jvmList.emptyText.text = DebugToolsBundle.message("attach.server.menu.no.server.found")
        summaryLabel.text = if (servers.isEmpty()) {
            DebugToolsBundle.message("attach.server.empty.hint")
        } else {
            DebugToolsBundle.message("attach.server.process.count", servers.size)
        }
        jvmList.selectedIndex = if (servers.isEmpty()) -1 else 0
        updateAttachButton()
        updateDetails()
    }

    /**
     * 返回当前选中的 JVM 描述，用于弹窗层执行真正 attach。
     */
    fun selectedServer(): VirtualMachineDescriptorDTO? = jvmList.selectedValue

    private fun createListPanel(): JComponent {
        jvmList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        jvmList.fixedCellHeight = JBUIScale.scale(58)
        jvmList.visibleRowCount = 8
        jvmList.cellRenderer = AttachServerRenderer()
        jvmList.addListSelectionListener {
            updateAttachButton()
            updateDetails()
        }
        jvmList.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1 || e.clickCount < 2) {
                    return
                }
                val index = jvmList.locationToIndex(e.point)
                val bounds = if (index >= 0) jvmList.getCellBounds(index, index) else null
                if (bounds?.contains(e.point) == true) {
                    jvmList.selectedIndex = index
                    selectedServer()?.let(onAttach)
                }
            }
        })
        ToolTipManager.sharedInstance().registerComponent(jvmList)

        return ListWithFilter.wrap(jvmList, listScrollPane) { server ->
            ServerDisplayValue.display(
                server.pid,
                listOf(
                    server.displayName,
                    server.configurationName.orEmpty(),
                    server.moduleName.orEmpty(),
                    server.projectName.orEmpty(),
                ).joinToString(" "),
            )
        }
    }

    private fun createContentPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            add(createListPanel(), BorderLayout.CENTER)
            add(detailPanel, BorderLayout.SOUTH)
        }
    }

    private fun createHeaderPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyBottom(8)
            add(titleLabel.apply {
                font = font.deriveFont(font.style or Font.BOLD)
            }, BorderLayout.NORTH)
            add(summaryLabel.apply {
                border = JBUI.Borders.emptyTop(4)
                foreground = JBColor.GRAY
            }, BorderLayout.SOUTH)
        }
    }

    private fun createButtonPanel(): JPanel {
        return JPanel(FlowLayout(FlowLayout.RIGHT, JBUIScale.scale(8), 0)).apply {
            border = JBUI.Borders.emptyTop(8)

            cancelButton.addActionListener { onCancel() }
            refreshButton.addActionListener {
                showLoading()
                onRefresh()
            }

            attachButton.isEnabled = false
            attachButton.addActionListener {
                selectedServer()?.let(onAttach)
            }

            add(cancelButton)
            add(refreshButton)
            add(attachButton)
        }
    }

    private fun updateAttachButton() {
        attachButton.isEnabled = selectedServer() != null
    }

    private fun detailValueLabel(): JBLabel {
        return object : JBLabel() {
            override fun getPreferredSize(): Dimension {
                val preferred = super.getPreferredSize()
                return Dimension(1, preferred.height)
            }
        }.apply {
            foreground = JBColor.GRAY
            font = Font(Font.MONOSPACED, font.style, font.size)
        }
    }

    private fun createDetailPanel(): JPanel {
        return JPanel(GridBagLayout()).apply {
            border = JBUI.Borders.compound(
                JBUI.Borders.emptyTop(8),
                JBUI.Borders.customLine(JBColor.border(), 1),
                JBUI.Borders.empty(8, 10),
            )
            fullNameRow += addDetailRow(this, 0, DebugToolsBundle.message("attach.server.full.name"), fullNameValue)
            configurationRow += addDetailRow(
                this,
                1,
                DebugToolsBundle.message("attach.server.configuration"),
                configurationValue,
            )
            moduleRow += addDetailRow(this, 2, DebugToolsBundle.message("attach.server.module"), moduleValue)
            projectRow += addDetailRow(this, 3, DebugToolsBundle.message("attach.server.project"), projectValue)
        }
    }

    private fun addDetailRow(panel: JPanel, row: Int, label: String, valueComponent: JComponent): List<JComponent> {
        val labelComponent = JBLabel(label).apply {
            foreground = JBColor.GRAY
            horizontalAlignment = JBLabel.LEFT
        }
        panel.add(labelComponent, GridBagConstraints().apply {
            gridx = 0
            gridy = row
            anchor = GridBagConstraints.WEST
            insets = Insets(0, 0, JBUIScale.scale(4), JBUIScale.scale(8))
        })
        panel.add(valueComponent, GridBagConstraints().apply {
            gridx = 1
            gridy = row
            weightx = 1.0
            fill = GridBagConstraints.HORIZONTAL
            anchor = GridBagConstraints.WEST
            insets = Insets(0, 0, JBUIScale.scale(4), 0)
        })
        return listOf(labelComponent, valueComponent)
    }

    private fun updateDetails() {
        val server = selectedServer()
        fullNameValue.text = server?.displayName.orEmpty()
        fullNameValue.rows = if (shouldWrapFullName(fullNameValue.text)) 2 else 1
        configurationValue.text = server?.configurationName.orEmpty()
        moduleValue.text = server?.moduleName.orEmpty()
        projectValue.text = server?.projectName.orEmpty()
        fullNameValue.toolTipText = fullNameValue.text.ifBlank { null }
        listOf(configurationValue, moduleValue, projectValue).forEach { label ->
            label.toolTipText = label.text.ifBlank { null }
        }
        updateDetailRow(fullNameRow, fullNameValue.text.isNotBlank())
        updateDetailRow(configurationRow, configurationValue.text.isNotBlank())
        updateDetailRow(moduleRow, moduleValue.text.isNotBlank())
        updateDetailRow(projectRow, projectValue.text.isNotBlank())
        detailPanel.isVisible = server != null &&
                (
                        fullNameValue.text.isNotBlank() ||
                                configurationValue.text.isNotBlank() ||
                                moduleValue.text.isNotBlank() ||
                                projectValue.text.isNotBlank()
                        )
    }

    private fun shouldWrapFullName(text: String): Boolean {
        if (text.isBlank()) return false
        val availableWidth = (detailPanel.width - JBUIScale.scale(92)).takeIf { it > 0 }
            ?: JBUIScale.scale(360)
        return fullNameValue.getFontMetrics(fullNameValue.font).stringWidth(text) > availableWidth
    }

    private fun updateDetailRow(rowComponents: List<JComponent>, visible: Boolean) {
        rowComponents.forEach { component ->
            component.isVisible = visible
        }
    }

    private class AttachServerRenderer : JBPanel<AttachServerRenderer>(BorderLayout()),
        ListCellRenderer<VirtualMachineDescriptorDTO> {

        private val titleRow = JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT, 0, 0))
        private val pidLabel = JBLabel()
        private val titleLabel = JBLabel()
        private val configurationTag = JBLabel()
        private val metaLabel = JBLabel()

        init {
            border = JBUI.Borders.empty(6, 8)
            isOpaque = true
            titleRow.name = "attach-server-title-row"
            titleRow.isOpaque = false
            titleRow.border = JBUI.Borders.emptyRight(0)
            titleRow.add(pidLabel.apply {
                isOpaque = false
                border = JBUI.Borders.emptyRight(JBUIScale.scale(8))
            })
            titleRow.add(titleLabel.apply {
                isOpaque = false
            })
            titleRow.add(configurationTag.apply {
                name = "attach-server-configuration-tag"
                isOpaque = true
                border = JBUI.Borders.compound(
                    JBUI.Borders.customLine(JBColor(Color(0xD9DDE3), Color(0x55585E)), 1),
                    JBUI.Borders.empty(1, 6),
                )
                background = JBColor(Color(0xEEF0F3), Color(0x3C3F41))
                foreground = JBColor.GRAY
            })
            add(titleRow, BorderLayout.CENTER)
            add(metaLabel.apply {
                isOpaque = false
                foreground = JBColor.GRAY
                border = JBUI.Borders.emptyTop(4)
            }, BorderLayout.SOUTH)
        }

        override fun getListCellRendererComponent(
            list: JList<out VirtualMachineDescriptorDTO>,
            value: VirtualMachineDescriptorDTO?,
            index: Int,
            selected: Boolean,
            hasFocus: Boolean,
        ): java.awt.Component {
            if (value == null) {
                pidLabel.text = ""
                titleLabel.text = ""
                configurationTag.text = ""
                configurationTag.isVisible = false
                metaLabel.text = ""
                return this
            }

            background = if (selected) list.selectionBackground else list.background
            foreground = if (selected) list.selectionForeground else list.foreground
            pidLabel.foreground = foreground
            titleLabel.foreground = foreground
            metaLabel.foreground = if (selected) list.selectionForeground else JBColor.GRAY
            pidLabel.font = list.font.deriveFont(list.font.style or Font.BOLD)
            titleLabel.font = list.font.deriveFont(list.font.style or Font.BOLD)
            metaLabel.font = list.font.deriveFont(list.font.size2D - 1f)
            configurationTag.font = list.font.deriveFont(list.font.size2D - 1f)

            val badge = processConfigurationBadge(value)
            pidLabel.text = value.pid
            titleLabel.text = processPresentableName(value)
            configurationTag.text = badge.orEmpty()
            configurationTag.isVisible = badge != null
            metaLabel.text = processMetaItems(value).joinToString("  ·  ")
            metaLabel.isVisible = metaLabel.text.isNotBlank()
            listOf(pidLabel, titleLabel).forEach { label ->
                label.verticalAlignment = if (metaLabel.isVisible) JBLabel.TOP else JBLabel.CENTER
            }
            val titlePosition = if (metaLabel.isVisible) BorderLayout.NORTH else BorderLayout.CENTER
            if ((layout as BorderLayout).getLayoutComponent(titlePosition) !== titleRow) {
                remove(titleRow)
                add(titleRow, titlePosition)
            }
            toolTipText = value.displayName.ifBlank { null }
            return this
        }

    }

    companion object {
        /**
         * 列表优先展示主类短名，完整名称交给 tooltip，避免长包名撑开弹窗。
         */
        internal fun processShortName(displayName: String): String {
            val trimmed = displayName.trim()
            if (trimmed.isEmpty()) return trimmed
            val mainClass = trimmed.substringBefore(' ')
            // jar 启动进程的 displayName 常是完整文件路径，列表展示文件名比展示扩展名更可读。
            if (mainClass.endsWith(".jar", ignoreCase = true) || mainClass.endsWith(".zip", ignoreCase = true)) {
                return mainClass.substringAfterLast('/').substringAfterLast('\\')
            }
            return mainClass.substringAfterLast('.')
        }

        internal fun processPresentableName(descriptor: VirtualMachineDescriptorDTO): String {
            return processShortName(descriptor.displayName)
        }

        internal fun processConfigurationBadge(descriptor: VirtualMachineDescriptorDTO): String? {
            val configurationName = descriptor.configurationName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val shortName = processShortName(descriptor.displayName)
            if (configurationName == descriptor.displayName || configurationName == shortName) return null
            return "${DebugToolsBundle.message("attach.server.configuration")} $configurationName"
        }

        internal fun processMetaItems(descriptor: VirtualMachineDescriptorDTO): List<String> {
            return listOfNotNull(
                descriptor.moduleName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    "${DebugToolsBundle.message("attach.server.module")} $it"
                },
                descriptor.projectName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    "${DebugToolsBundle.message("attach.server.project")} $it"
                },
            )
        }
    }
}
