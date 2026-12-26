package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.icons.AllIcons
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.HtmlChunk
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.ui.JBDimension
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.json.JSONUtil
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ScrollPaneConstants
import javax.swing.SwingConstants
import javax.swing.border.Border
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/**
 * 远程 DebugTools server 连接弹窗，默认展示历史列表，新增或编辑时再展开详情面板。
 */
class ConnectServerMenu(
    private val project: Project,
    private val onCancel: () -> Unit = {},
    private val attachRemote: (String?, Int, Int?, String?) -> Unit = { host, tcpPort, httpPort, remark ->
        DebugToolsAttachUtils.attachRemote(project, host, tcpPort, httpPort, remark)
    },
) : JBPanel<ConnectServerMenu>(BorderLayout()) {

    internal val hostField = JBTextField()
    internal val nameField = JBTextField()
    internal val tcpPortField = RemotePortField(DEFAULT_TCP_PORT)
    internal val httpPortField = RemotePortField(DEFAULT_HTTP_PORT)
    internal val newButton = createIconButton(DebugToolsBundle.message("action.add"), AllIcons.General.Add)
    internal val applyButton = JButton(DebugToolsBundle.message("action.apply"))
    internal val searchField = JBTextField()

    private val settingState = DebugToolsGlobalSettingState.getInstance()
    private val rootPanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val listPanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val detailPanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val historyPanel = JBBox.createVerticalBox()
    private val targetRows = mutableMapOf<String, JPanel>()
    private val detailTitle = JBLabel()
    private val detailDescription = JBLabel()
    private val nameHintLabel = JBLabel(DebugToolsBundle.message("connect.server.menu.name.save.hint"))
    private val backButton = createIconButton(DebugToolsBundle.message("action.back"), AllIcons.Actions.Back)
    private val removeButton = JButton(DebugToolsBundle.message("action.remove"))
    private var selectedName: String? = null
    private var editingName: String? = null
    private var detailVisible = false

    init {
        layout = BorderLayout()
        initEmptyText()
        buildListPanel()
        buildDetailPanel()
        rootPanel.add(listPanel, BorderLayout.CENTER)
        add(rootPanel, BorderLayout.CENTER)
        selectedName = settingState.remoteHosts.keys.firstOrNull()
        renderHistory()
        updatePopupSize()
    }

    private fun initEmptyText() {
        searchField.emptyText.text = DebugToolsBundle.message("connect.server.menu.search")
        hostField.emptyText.text = DebugToolsBundle.message("connect.server.menu.host.placeholder")
        tcpPortField.emptyText.text = DebugToolsBundle.message("connect.server.menu.tcp.port.placeholder")
        httpPortField.emptyText.text = DebugToolsBundle.message("connect.server.menu.http.port.placeholder")
        nameField.emptyText.text = DebugToolsBundle.message("connect.server.menu.name.placeholder")
    }

    /**
     * 测试入口，用于确认详情面板是否按渐进式交互展开。
     */
    internal fun isDetailVisibleForTest(): Boolean = detailVisible

    internal fun targetRowForTest(name: String): JPanel? = targetRows[name]

    private fun buildListPanel() {
        listPanel.add(createListHeader(), BorderLayout.NORTH)
        listPanel.add(createHistoryScrollPane(), BorderLayout.CENTER)
    }

    private fun createListHeader(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.empty(10)
            add(
                JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    add(
                        JBPanel<JBPanel<*>>(BorderLayout()).apply {
                            add(JBLabel(DebugToolsBundle.message("connect.server.menu.remote.targets")).apply {
                                font = font.deriveFont(font.style or Font.BOLD)
                            }, BorderLayout.NORTH)
                            add(JBLabel(DebugToolsBundle.message("connect.server.menu.choose.saved.server")).apply {
                                foreground = JBColor.GRAY
                            }, BorderLayout.SOUTH)
                        },
                        BorderLayout.CENTER
                    )
                    newButton.addActionListener { showDetail(null) }
                    add(newButton, BorderLayout.EAST)
                },
                BorderLayout.NORTH
            )
            searchField.document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent) = renderHistory()
                override fun removeUpdate(e: DocumentEvent) = renderHistory()
                override fun changedUpdate(e: DocumentEvent) = renderHistory()
            })
            add(searchField, BorderLayout.SOUTH)
        }
    }

    private fun createHistoryScrollPane(): JBScrollPane {
        historyPanel.border = JBUI.Borders.empty(8)
        return JBScrollPane(historyPanel).apply {
            border = JBUI.Borders.empty()
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
        }
    }

    private fun buildDetailPanel() {
        detailPanel.add(createDetailHeader(), BorderLayout.NORTH)
        detailPanel.add(createDetailBody(), BorderLayout.CENTER)
        detailPanel.add(createDetailFooter(), BorderLayout.SOUTH)
    }

    private fun createDetailHeader(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineBottom(JBColor.border()),
                JBUI.Borders.empty(10)
            )
            backButton.addActionListener { hideDetail() }
            add(backButton, BorderLayout.WEST)
            add(
                JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    border = JBUI.Borders.emptyLeft(8)
                    add(detailTitle.apply {
                        font = font.deriveFont(font.style or Font.BOLD)
                    }, BorderLayout.NORTH)
                    add(detailDescription.apply {
                        foreground = JBColor.GRAY
                    }, BorderLayout.SOUTH)
                },
                BorderLayout.CENTER
            )
            add(createIconButton(DebugToolsBundle.message("action.close"), AllIcons.Actions.Close).apply {
                addActionListener { onCancel() }
            }, BorderLayout.EAST)
        }
    }

    private fun createDetailBody(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.empty(14, 12, 0, 12)
            add(createFormPanel(), BorderLayout.NORTH)
        }
    }

    /**
     * 详情区只保留必要输入；Name 非空时自动保存，Name 为空时只更新当前临时连接。
     */
    private fun createFormPanel(): JPanel {
        return JPanel(GridBagLayout()).apply {
            addFormRow(this, 0, createRequiredLabel("connect.server.menu.host"), hostField)
            addFormRow(this, 1, createRequiredLabel("connect.server.menu.ports"), createPortsPanel())
            addFormRow(this, 2, JBLabel(DebugToolsBundle.message("connect.server.menu.name")), nameField)
            addNameHintRow(this, 3)
        }
    }

    private fun createPortsPanel(): JPanel {
        setPortFieldSize(tcpPortField)
        setPortFieldSize(httpPortField)
        return JPanel(GridBagLayout()).apply {
            add(tcpPortField, GridBagConstraints().apply {
                gridx = 0
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                insets = Insets(0, 0, 0, JBUIScale.scale(8))
            })
            add(httpPortField, GridBagConstraints().apply {
                gridx = 1
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
            })
        }
    }

    private fun createDetailFooter(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineTop(JBColor.border()),
                JBUI.Borders.empty(10, 12)
            )
            removeButton.addActionListener { removeEditingTarget() }
            add(removeButton, BorderLayout.WEST)
            add(
                JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.RIGHT, JBUIScale.scale(8), 0)).apply {
                    add(JButton(DebugToolsBundle.message("action.back")).apply {
                        addActionListener { hideDetail() }
                    })
                    add(applyButton.apply {
                        addActionListener { applyDetail() }
                    })
                },
                BorderLayout.EAST
            )
        }
    }

    private fun renderHistory() {
        historyPanel.removeAll()
        targetRows.clear()
        val targets = filteredTargets()
        if (targets.isEmpty()) {
            historyPanel.add(JBLabel(DebugToolsBundle.message("connect.server.menu.history.empty")).apply {
                foreground = JBColor.GRAY
                horizontalAlignment = SwingConstants.CENTER
                alignmentX = CENTER_ALIGNMENT
                border = JBUI.Borders.empty(24, 0)
            })
        } else {
            targets.forEach { target ->
                historyPanel.add(createTargetRow(target))
                historyPanel.add(JBBox.createVerticalStrut(6))
            }
        }
        historyPanel.revalidate()
        historyPanel.repaint()
        updatePopupSize()
    }

    private fun filteredTargets(): List<RemoteTarget> {
        val keyword = searchField.text.trim().lowercase()
        return settingState.remoteHosts.entries
            .mapNotNull(::toTarget)
            .filter { target ->
                keyword.isEmpty() ||
                        target.name.lowercase().contains(keyword) ||
                        target.host.lowercase().contains(keyword)
            }
    }

    private fun createTargetRow(target: RemoteTarget): JPanel {
        val active = target.name == selectedName
        return JPanel(BorderLayout(JBUIScale.scale(8), 0)).apply {
            border = createRowBorder(active)
            maximumSize = Dimension(Int.MAX_VALUE, JBUIScale.scale(58))
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    selectedName = target.name
                    if (e.clickCount >= 2) {
                        connectTarget(target)
                    } else {
                        renderHistory()
                    }
                }
            })
            add(
                JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    isOpaque = false
                    add(JBLabel(target.name), BorderLayout.NORTH)
                    add(JBLabel(formatHostInfo(target)).apply {
                        foreground = JBColor.GRAY
                    }, BorderLayout.SOUTH)
                },
                BorderLayout.CENTER
            )
            add(createRowActions(target), BorderLayout.EAST)
            targetRows[target.name] = this
        }
    }

    private fun createRowActions(target: RemoteTarget): JComponent {
        return JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.RIGHT, JBUIScale.scale(2), 0)).apply {
            isOpaque = false
            add(createIconButton(DebugToolsBundle.message("action.connect"), AllIcons.Actions.RunAll).apply {
                addActionListener {
                    selectedName = target.name
                    connectTarget(target)
                }
            })
            add(createIconButton(DebugToolsBundle.message("action.detail"), AllIcons.Actions.Edit).apply {
                addActionListener {
                    selectedName = target.name
                    showDetail(target)
                }
            })
            add(createIconButton(DebugToolsBundle.message("action.remove"), AllIcons.General.Remove).apply {
                addActionListener {
                    removeTarget(target.name)
                }
            })
        }
    }

    private fun showDetail(target: RemoteTarget?) {
        editingName = target?.name
        detailTitle.text = if (target == null) {
            DebugToolsBundle.message("connect.server.menu.new.target")
        } else {
            DebugToolsBundle.message("connect.server.menu.edit.target")
        }
        detailDescription.text = if (target == null) {
            DebugToolsBundle.message("connect.server.menu.new.target.description")
        } else {
            DebugToolsBundle.message("connect.server.menu.edit.target.description")
        }
        hostField.text = target?.host.orEmpty()
        if (target == null) {
            tcpPortField.text = ""
            httpPortField.text = ""
        } else {
            tcpPortField.number = target.tcpPort
            httpPortField.number = target.httpPort
        }
        nameField.text = target?.name.orEmpty()
        removeButton.isVisible = target != null
        detailVisible = true
        rootPanel.removeAll()
        rootPanel.add(detailPanel, BorderLayout.CENTER)
        updatePopupSize()
        rootPanel.revalidate()
        rootPanel.repaint()
    }

    private fun hideDetail() {
        detailVisible = false
        editingName = null
        rootPanel.removeAll()
        rootPanel.add(listPanel, BorderLayout.CENTER)
        updatePopupSize()
        rootPanel.revalidate()
        rootPanel.repaint()
    }

    private fun applyDetail() {
        val name = nameField.text.trim()
        val host = hostField.text.trim().ifEmpty { DEFAULT_HOST }
        val tcpPort = tcpPortField.number
        val httpPort = httpPortField.number

        editingName?.takeIf { it != name }?.let(settingState.remoteHosts::remove)
        if (name.isNotEmpty()) {
            settingState.remoteHosts[name] = JSONUtil.toJsonStr(
                mapOf(
                    "name" to name,
                    "host" to host,
                    "tcpPort" to tcpPort,
                    "httpPort" to httpPort,
                )
            )
            selectedName = name
            editingName = name
        } else {
            selectedName = null
            editingName = null
        }
        renderHistory()
        connectRemote(host, tcpPort, httpPort, name.ifEmpty { null })
    }

    private fun removeEditingTarget() {
        editingName?.let(::removeTarget)
        hideDetail()
    }

    private fun removeTarget(name: String) {
        settingState.remoteHosts.remove(name)
        if (selectedName == name) {
            selectedName = settingState.remoteHosts.keys.firstOrNull()
        }
        if (editingName == name) {
            editingName = null
        }
        renderHistory()
    }

    private fun connectTarget(target: RemoteTarget) {
        connectRemote(target.host, target.tcpPort, target.httpPort, target.name)
    }

    private fun connectRemote(host: String?, tcpPort: Int?, httpPort: Int?, remark: String?) {
        val targetTcpPort = tcpPort ?: return
        attachRemote(host, targetTcpPort, httpPort, remark)
        onCancel()
    }

    private fun updatePopupSize() {
        val size = if (detailVisible) {
            JBDimension(DEFAULT_POPUP_WIDTH, MAX_POPUP_HEIGHT)
        } else {
            val rowCount = filteredTargets().size.coerceAtLeast(1)
            val compactHeight = (HEADER_HEIGHT + rowCount * ROW_HEIGHT + HISTORY_PADDING)
                .coerceIn(MIN_COMPACT_HEIGHT, MAX_POPUP_HEIGHT)
            JBDimension(DEFAULT_POPUP_WIDTH, compactHeight)
        }
        preferredSize = size
        rootPanel.preferredSize = size
        listPanel.preferredSize = if (detailVisible) {
            JBDimension(DEFAULT_POPUP_WIDTH, MAX_POPUP_HEIGHT)
        } else {
            JBDimension(DEFAULT_POPUP_WIDTH, size.height)
        }
        detailPanel.preferredSize = JBDimension(DEFAULT_POPUP_WIDTH, MAX_POPUP_HEIGHT)
        refreshVisiblePopup()
    }

    private fun refreshVisiblePopup() {
        if (!isShowing) return
        invalidate()
        rootPanel.revalidate()
        rootPanel.repaint()
    }

    private fun addFormRow(panel: JPanel, row: Int, label: JBLabel, component: Component) {
        label.horizontalAlignment = SwingConstants.RIGHT
        panel.add(label, GridBagConstraints().apply {
            gridx = 0
            gridy = row
            anchor = GridBagConstraints.EAST
            insets = Insets(0, 0, JBUIScale.scale(10), JBUIScale.scale(10))
        })
        panel.add(component, GridBagConstraints().apply {
            gridx = 1
            gridy = row
            weightx = 1.0
            fill = GridBagConstraints.HORIZONTAL
            insets = Insets(0, 0, JBUIScale.scale(10), 0)
        })
    }

    private fun addNameHintRow(panel: JPanel, row: Int) {
        nameHintLabel.foreground = JBColor.GRAY
        panel.add(nameHintLabel, GridBagConstraints().apply {
            gridx = 1
            gridy = row
            weightx = 1.0
            fill = GridBagConstraints.HORIZONTAL
            insets = Insets(-JBUIScale.scale(6), 0, JBUIScale.scale(10), 0)
        })
    }

    private fun createRequiredLabel(messageKey: String): JBLabel {
        val jbColor = JBColor.namedColor("TextField.errorOutline", JBColor.RED)
        val redHex = String.format("#%02x%02x%02x", jbColor.red, jbColor.green, jbColor.blue)
        return JBLabel(
            HtmlChunk.html()
                .children(
                    HtmlChunk.text("*").wrapWith("font").attr("color", redHex),
                    HtmlChunk.text(DebugToolsBundle.message(messageKey))
                )
                .toString()
        )
    }

    private fun setPortFieldSize(portField: RemotePortField) {
        portField.preferredSize = JBDimension(0, portField.preferredSize.height)
    }

    private fun createIconButton(text: String, icon: Icon): JButton {
        return JButton(icon).apply {
            toolTipText = text
            preferredSize = JBDimension(30, 30)
            border = JBUI.Borders.empty(4)
            isFocusable = false
        }
    }

    private fun createRowBorder(active: Boolean): Border {
        val line = if (active) {
            BorderFactory.createLineBorder(JBColor.namedColor("Component.focusColor", JBColor.BLUE), 1, true)
        } else {
            BorderFactory.createEmptyBorder(1, 1, 1, 1)
        }
        return BorderFactory.createCompoundBorder(line, JBUI.Borders.empty(8))
    }

    private fun toTarget(entry: Map.Entry<String, String>): RemoteTarget? {
        val hostInfo = JSONUtil.parseObj(entry.value)
        val host = hostInfo.getStr("host") ?: return null
        val tcpPort = hostInfo.getInt("tcpPort") ?: return null
        val httpPort = hostInfo.getInt("httpPort") ?: return null
        return RemoteTarget(entry.key, host, tcpPort, httpPort)
    }

    private fun formatHostInfo(target: RemoteTarget): String {
        return "${target.host} | ${target.tcpPort} / ${target.httpPort}"
    }

    private data class RemoteTarget(
        val name: String,
        val host: String,
        val tcpPort: Int,
        val httpPort: Int,
    )

    internal class RemotePortField(
        private val defaultPort: Int,
    ) : JBTextField() {

        var number: Int
            get() = text.toIntOrNull() ?: defaultPort
            set(value) {
                text = value.toString()
            }
    }

    companion object {
        private const val DEFAULT_HOST = "127.0.0.1"
        private const val DEFAULT_TCP_PORT = 12345
        private const val DEFAULT_HTTP_PORT = 22222
        private const val DEFAULT_POPUP_WIDTH = 420
        private const val MIN_COMPACT_HEIGHT = 260
        private const val MAX_POPUP_HEIGHT = 420
        private const val HEADER_HEIGHT = 104
        private const val ROW_HEIGHT = 58
        private const val HISTORY_PADDING = 20
    }
}
