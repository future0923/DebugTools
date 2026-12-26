package io.github.future0923.debug.tools.idea.toolwindow.connection

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.action.GroovyConsoleAction
import io.github.future0923.debug.tools.idea.action.HotDeploymentAction
import io.github.future0923.debug.tools.idea.auth.action.IdeaAccountToolbarAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.notifyHeaderSettingsChanged
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.combobox.ClassLoaderComboBox
import io.github.future0923.debug.tools.idea.ui.combobox.MethodScriptComboBox
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplaySource
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderSyncAction
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTableMode
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.*
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.*

/**
 * 新版连接管理页的可体验 UI，先聚焦布局、信息层级和基础编辑入口。
 */
class ConnectionManagementPanel(
    private val project: Project,
    private val openSqlHistory: (String) -> Unit = {},
) : JBPanel<ConnectionManagementPanel>(BorderLayout()), Disposable, LocalizableUi {

    private val projectState = ProjectState.getInstance(project)
    private var listPanel: WidthTrackingPanel? = null
    private var searchField: SearchTextField? = null
    private var topActionToolbarComponent: JComponent? = null
    private var accountToolbarComponent: JComponent? = null
    private val expandedConnectionIds = mutableSetOf<String>()
    private var activeRemarkActions: List<AnAction> = emptyList()
    private var activeCardActions: List<AnAction> = emptyList()

    @Volatile
    private var disposed = false

    private val connectionInfosListenerDisposable = projectState.addConnectionInfosListener {
        refreshConnectionList()
    }

    init {
        border = JBUI.Borders.empty(3, 0,0,0)
        Disposer.register(this, connectionInfosListenerDisposable)
        add(
            JBPanel<JBPanel<*>>(BorderLayout()).apply {
                minimumSize = Dimension(MIN_CONTENT_WIDTH, 0)
                preferredSize = Dimension(MIN_CONTENT_WIDTH, 0)
                add(createToolbar(), BorderLayout.NORTH)
                add(createList(), BorderLayout.CENTER)
            },
            BorderLayout.CENTER
        )
    }

    private fun createToolbar(): JPanel {
        return JBPanel<JBPanel<*>>().apply {
            name = TOOLBAR_PANEL_NAME
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.empty()

            add(
                JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    name = TOOLBAR_ROW_NAME
                    isOpaque = false
                    alignmentX = LEFT_ALIGNMENT
                    border = JBUI.Borders.empty()
                    val topActionToolbar = createTopActionToolbar()
                    val accountToolbar = createAccountToolbar()
                    topActionToolbarComponent = topActionToolbar
                    accountToolbarComponent = accountToolbar
                    add(topActionToolbar, BorderLayout.WEST)
                    add(accountToolbar, BorderLayout.EAST)
                }
            )
            add(Box.createVerticalStrut(4))
            add(
                JBPanel<JBPanel<*>>(BorderLayout(8, 0)).apply {
                    name = SEARCH_ROW_NAME
                    alignmentX = LEFT_ALIGNMENT
                    val searchField = SearchTextField().apply {
                        textEditor.emptyText.text = DebugToolsBundle.message("toolwindow.connection.search.placeholder")
                        preferredSize = Dimension(SEARCH_FIELD_MAX_WIDTH, preferredSize.height)
                    }
                    this@ConnectionManagementPanel.searchField = searchField
                    maximumSize = Dimension(Int.MAX_VALUE, searchField.preferredSize.height)
                    add(searchField, BorderLayout.CENTER)
                }
            )
        }
    }

    private fun createList(): JBScrollPane {
        val listPanel = WidthTrackingPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            rebuildConnectionCards(this)
        }
        this.listPanel = listPanel

        return JBScrollPane(listPanel).apply {
            border = JBUI.Borders.empty()
            preferredSize = Dimension(MIN_CONTENT_WIDTH, 0)
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
        }
    }

    /**
     * 读取项目运行态连接列表，初始未附着时保持空状态。
     */
    private fun connectionCards(): List<ConnectionCardData> {
        return projectState.getConnectionInfos()
            .asSequence()
            .map { it.toConnectionCardData() }
            .toList()
    }

    /**
     * 收到附着状态写入后在 EDT 重建连接列表。
     */
    private fun refreshConnectionList() {
        val application = ApplicationManager.getApplication()
        val refresh = Runnable {
            if (disposed || project.isDisposed) {
                return@Runnable
            }
            listPanel?.let { panel ->
                rebuildConnectionCards(panel)
                refreshLayoutFrom(panel)
            }
        }
        if (application.isDispatchThread) {
            refresh.run()
        } else {
            application.invokeLater(refresh)
        }
    }

    /**
     * 根据当前状态重建卡片列表，空列表时只展示空状态提示。
     */
    private fun rebuildConnectionCards(listPanel: WidthTrackingPanel) {
        listPanel.removeAll()
        val cards = connectionCards()
        expandedConnectionIds.retainAll(cards.map { it.connectionId }.toSet())
        if (cards.isEmpty()) {
            listPanel.add(createEmptyState())
            return
        }
        cards.forEachIndexed { index, card ->
            if (index > 0) {
                listPanel.add(Box.createVerticalStrut(8))
            }
            listPanel.add(
                createConnectionCard(
                    connectionId = card.connectionId,
                    title = card.title,
                    applicationName = card.applicationName,
                    fullApplicationName = card.fullApplicationName,
                    moduleName = card.moduleName,
                    projectName = card.projectName,
                    remark = card.remark,
                    status = card.status,
                    source = card.source,
                    isK8s = card.isK8s,
                    k8sMetadata = card.k8sMetadata,
                    pidOrHostLabel = card.pidOrHostLabel,
                    pidOrHostValue = card.pidOrHostValue,
                    tcp = card.tcp,
                    http = card.http,
                )
            )
        }
    }

    private fun ProjectState.ConnectionInfo.toConnectionCardData(): ConnectionCardData {
        val unknown = DebugToolsBundle.message("common.unknown")
        val shortApplicationName = AttachServerPanel.processShortName(applicationName).ifBlank { applicationName }
        val runContext = pid?.let(projectState::getRunContext)
        val isK8s = k8sMetadata != null
        return ConnectionCardData(
            connectionId = connectionId,
            title = if (remark.isNullOrBlank()) shortApplicationName else "$remark ($shortApplicationName)",
            applicationName = shortApplicationName,
            fullApplicationName = applicationName,
            moduleName = runContext?.configurationModuleName ?: runContext?.mainClassModuleName,
            projectName = runContext?.projectName,
            remark = remark,
            status = client.state.desc,
            source = DebugToolsBundle.message(
                if (source == ProjectState.ConnectionSource.LOCAL) {
                    "toolwindow.connection.source.local"
                } else {
                    "toolwindow.connection.source.remote"
                }
            ),
            isK8s = isK8s,
            k8sMetadata = k8sMetadata,
            pidOrHostLabel = if (source == ProjectState.ConnectionSource.LOCAL) "PID" else "Host",
            pidOrHostValue = if (source == ProjectState.ConnectionSource.LOCAL) pid ?: unknown else host,
            tcp = port.toString(),
            http = httpPort?.toString() ?: unknown,
        )
    }

    private fun createEmptyState(): JPanel {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty(24, 8)
            add(
                JLabel(DebugToolsBundle.message("toolwindow.connection.empty")).apply {
                    name = EMPTY_LABEL_NAME
                    foreground = JBColor.GRAY
                    horizontalAlignment = SwingConstants.CENTER
                },
                BorderLayout.CENTER
            )
        }
    }

    private fun createConnectionCard(
        connectionId: String,
        title: String,
        applicationName: String,
        fullApplicationName: String,
        moduleName: String?,
        projectName: String?,
        remark: String?,
        status: String,
        source: String,
        isK8s: Boolean,
        k8sMetadata: ProjectState.K8sConnectionMetadata?,
        pidOrHostLabel: String,
        pidOrHostValue: String,
        tcp: String,
        http: String,
    ): JPanel {
        return WidthFillCardPanel(BorderLayout()).apply {
            name = CONNECTION_CARD_NAME
            alignmentX = LEFT_ALIGNMENT
            border = BorderFactory.createCompoundBorder(
                JBUI.Borders.customLine(JBColor.border()),
                JBUI.Borders.empty(10)
            )
            background = JBColor.PanelBackground

            val bodyPanel = createCardBody(connectionId, pidOrHostLabel, pidOrHostValue, tcp, http, isK8s, k8sMetadata)
            bodyPanel.isVisible = connectionId in expandedConnectionIds
            add(
                createCardHeader(
                    connectionId = connectionId,
                    title = title,
                    applicationName = applicationName,
                    fullApplicationName = fullApplicationName,
                    moduleName = moduleName,
                    projectName = projectName,
                    remark = remark,
                    status = status,
                    source = source,
                    isK8s = isK8s,
                ),
                BorderLayout.NORTH
            )
            add(bodyPanel, BorderLayout.CENTER)
            installToggleOnClick(this, connectionId, bodyPanel)
            minimumSize = Dimension(MIN_CARD_WIDTH, 0)
        }
    }

    private fun createCardBody(
        connectionId: String,
        pidOrHostLabel: String,
        pidOrHostValue: String,
        tcp: String,
        http: String,
        isK8s: Boolean = false,
        k8sMetadata: ProjectState.K8sConnectionMetadata? = null,
    ): JPanel {
        return JBPanel<JBPanel<*>>().apply {
            name = CARD_BODY_NAME
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            border = JBUI.Borders.emptyTop(8)
            add(fillRow(createRuntimeFields(pidOrHostLabel, pidOrHostValue, tcp, http)))
            if (isK8s && k8sMetadata != null) {
                add(Box.createVerticalStrut(8))
                add(fillRow(createK8sRuntimeFields(k8sMetadata, tcp)))
            }
            add(Box.createVerticalStrut(8))
            add(fillRow(createEditableFields(connectionId)))
            add(fillRow(createHeaderFields(connectionId)))
        }
    }

    private fun createCardHeader(
        connectionId: String,
        title: String,
        applicationName: String,
        fullApplicationName: String,
        moduleName: String?,
        projectName: String?,
        remark: String?,
        status: String,
        source: String,
        isK8s: Boolean = false,
    ): JPanel {
        val titleParts = ConnectionTitle(
            remark = remark.orEmpty(),
            applicationName = applicationName,
            fullApplicationName = fullApplicationName,
            moduleName = moduleName,
            projectName = projectName,
        )
        val titlePanel = createTitleEditor(titleParts)
        return JBPanel<JBPanel<*>>().apply {
            name = CARD_HEADER_NAME
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(
                fillRow(JBPanel<JBPanel<*>>(BorderLayout()).apply {
                    isOpaque = false
                    add(
                        titlePanel,
                        BorderLayout.WEST
                    )
                    add(
                        createCardActionToolbar(connectionId, title, applicationName, remark, titlePanel, titleParts),
                        BorderLayout.EAST
                    )
                })
            )
            add(
                fillRow(JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT, 5, 0)).apply {
                    isOpaque = false
                    add(JLabel("●").apply {
                        foreground = if (status == DebugToolsBundle.message("status.connected")) {
                            JBColor(0x2E7D32, 0x6AAB73)
                        } else {
                            JBColor(0xC75450, 0xF2A7A7)
                        }
                    })
                    add(JLabel(status))
                    if (isK8s) {
                        add(k8sTagLabel())
                    } else {
                        add(tagLabel(source))
                    }
                })
            )
        }
    }

    private fun createRuntimeFields(pidOrHostLabel: String, pidOrHostValue: String, tcp: String, http: String): JPanel {
        return JPanel(GridBagLayout()).apply {
            // 运行端口信息用三个等宽信息块展示，避免纯文本平铺造成视觉错位。
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            border = BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineTop(JBColor.border()),
                JBUI.Borders.emptyTop(8)
            )
            addMetricField(this, 0, pidOrHostLabel, pidOrHostValue)
            addMetricField(this, 1, "TCP", tcp)
            addMetricField(this, 2, "HTTP", http)
        }
    }

    private fun createK8sRuntimeFields(k8sMeta: ProjectState.K8sConnectionMetadata, tcp: String): JPanel {
        val isTunnelActive = io.github.future0923.debug.tools.idea.k8s.service.K8sPortForwardManager.getInstance(project)
            .isTunnelActive(podName = k8sMeta.podName, localTcpPort = tcp.toIntOrNull(), targetName = k8sMeta.targetName, namespace = k8sMeta.namespace, context = k8sMeta.context)
        val tunnelStatus = if (isTunnelActive) "● 运行中" else "○ 已停止"
        return JPanel(GridBagLayout()).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            border = BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineTop(JBColor.border()),
                JBUI.Borders.emptyTop(8)
            )
            addMetricField(this, 0, "Cluster", k8sMeta.context ?: "default", 0)
            addMetricField(this, 1, "Namespace", k8sMeta.namespace, 0)
            addMetricField(this, 2, "Pod", k8sMeta.podName, 0)

            addMetricField(this, 0, "Target", k8sMeta.targetName, 1)
            addMetricField(this, 1, "Forward", "127.0.0.1:$tcp -> ${k8sMeta.remoteTcpPort}", 1)
            addMetricField(this, 2, "Tunnel", tunnelStatus, 1)
        }
    }

    private fun createEditableFields(connectionId: String): JPanel {
        return fieldsPanel().apply {
            addComponentField(
                this,
                0,
                DebugToolsBundle.message("toolwindow.connection.detail.classloader"),
                createClassLoaderComboBox(connectionId)
            )
            addComponentField(
                this,
                1,
                DebugToolsBundle.message("toolwindow.connection.detail.sql"),
                createPrintSqlPanel(connectionId)
            )
            addComponentField(
                this,
                2,
                DebugToolsBundle.message("toolwindow.connection.detail.method.script"),
                createMethodScriptRow(connectionId)
            )
        }
    }

    private fun createHeaderFields(connectionId: String): JPanel {
        return JPanel(GridBagLayout()).apply {
            border = BorderFactory.createCompoundBorder(
                JBUI.Borders.customLineTop(JBColor.border()),
                JBUI.Borders.emptyTop(7)
            )
            isOpaque = false
            add(
                createFieldLabel(DebugToolsBundle.message("toolwindow.connection.detail.header")),
                GridBagConstraints().apply {
                    gridx = 0
                    gridy = 0
                    weightx = 0.0
                    fill = GridBagConstraints.HORIZONTAL
                    anchor = GridBagConstraints.NORTHWEST
                    insets = Insets(6, 0, 0, 6)
                }
            )
            add(
                createHeaderKeyValueRows(connectionId),
                GridBagConstraints().apply {
                    gridx = 1
                    gridy = 0
                    weightx = 1.0
                    weighty = 1.0
                    fill = GridBagConstraints.BOTH
                    anchor = GridBagConstraints.WEST
                }
            )
        }
    }

    /**
     * 让 BoxLayout 中的行组件横向铺满并从左侧开始，避免 Swing 默认居中导致左侧空列。
     */
    private fun <T : JPanel> fillRow(panel: T): T {
        panel.alignmentX = LEFT_ALIGNMENT
        panel.maximumSize = Dimension(Int.MAX_VALUE, panel.preferredSize.height)
        return panel
    }

    private fun fieldsPanel(): JPanel {
        return JPanel(GridBagLayout()).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
        }
    }

    private fun addComponentField(panel: JPanel, row: Int, label: String, component: JComponent) {
        panel.add(
            createComponentField(label, component),
            GridBagConstraints().apply {
                gridx = 0
                gridy = row
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                insets = Insets(0, 0, 6, 0)
            }
        )
    }

    private fun createComponentField(label: String, component: JComponent): JPanel {
        return JPanel(GridBagLayout()).apply {
            isOpaque = false
            add(
                createFieldLabel(label),
                GridBagConstraints().apply {
                    gridx = 0
                    weightx = 0.0
                    fill = GridBagConstraints.HORIZONTAL
                    insets = Insets(0, 0, 0, 6)
                }
            )
            add(
                component,
                GridBagConstraints().apply {
                    gridx = 1
                    weightx = 1.0
                    fill = GridBagConstraints.HORIZONTAL
                }
            )
        }
    }

    /**
     * 详情表单标签按当前字体预留宽度，避免英文长标签压到右侧控件。
     */
    private fun createFieldLabel(text: String): JLabel {
        return JLabel(text).apply {
            foreground = JBColor.GRAY
            val textWidth = getFontMetrics(font).stringWidth(text) + JBUI.scale(2)
            preferredSize = Dimension(maxOf(EDITABLE_LABEL_WIDTH, textWidth), preferredSize.height)
        }
    }

    /**
     * 复用旧主窗口的 ClassLoader 下拉框，已连接时按远端/默认项刷新。
     */
    private fun createClassLoaderComboBox(connectionId: String): ClassLoaderComboBox {
        return ClassLoaderComboBox(project, connectionId).apply {
            name = CLASS_LOADER_COMBO_NAME
            minimumSize = Dimension(0, preferredSize.height)
            val info = projectState.getConnectionInfo(connectionId)
            if (info?.client?.isActive == true) {
                refreshClassLoaderAndUseSpecifiedDefault(info.defaultClassLoader)
            } else {
                setSelectedClassLoader(info?.defaultClassLoader)
            }
        }
    }

    /**
     * 复用旧主窗口的 SQL 打印模式控件，选择后仍走原有远端更新逻辑。
     */
    private fun createPrintSqlPanel(connectionId: String): PrintSqlPanel {
        return PrintSqlPanel(project, connectionId).apply {
            name = PRINT_SQL_PANEL_NAME
            minimumSize = Dimension(0, preferredSize.height)
            if (projectState.getConnectionInfo(connectionId)?.client?.isActive == true) {
                refresh()
            }
        }
    }

    /**
     * 复用旧主窗口的 Method script 下拉框和右侧新增/详情/删除/刷新按钮。
     */
    private fun createMethodScriptRow(connectionId: String): JComponent {
        val settingState = DebugToolsGlobalSettingState.getInstance()
        val comboBox = MethodScriptComboBox(project, 100).apply {
            name = METHOD_SCRIPT_COMBO_NAME
            minimumSize = Dimension(0, preferredSize.height)
            setPreferredSelection(settingState.getDefaultMethodAroundName(connectionId))
        }
        // 多应用共存时，每个连接记住自己的默认 Method Around。
        comboBox.addUserSelectionListener {
            settingState.setDefaultMethodAroundName(connectionId, comboBox.selectedItem as? String)
        }
        comboBox.toolbarComponent.name = METHOD_SCRIPT_TOOLBAR_NAME
        return JPanel(BorderLayout(6, 0)).apply {
            name = METHOD_SCRIPT_ROW_NAME
            isOpaque = false
            add(comboBox, BorderLayout.CENTER)
            add(comboBox.toolbarComponent, BorderLayout.EAST)
        }
    }

    /**
     * 连接详情中只读展示当前连接自己的 Header，避免表格操作区挤压详情高度。
     */
    private fun createHeaderKeyValueRows(connectionId: String): JPanel {
        return JPanel(GridBagLayout()).apply {
            name = HEADER_KEY_VALUE_PANEL_NAME
            isOpaque = false
            val headers = projectState.getConnectionInfo(connectionId)?.headerMap?.entries?.toList().orEmpty()
            headers.forEachIndexed { index, entry ->
                add(
                    createHeaderKeyValueRow(entry.key, entry.value),
                    GridBagConstraints().apply {
                        gridx = 0
                        gridy = index
                        weightx = 1.0
                        fill = GridBagConstraints.HORIZONTAL
                        insets = Insets(0, 0, if (index == headers.lastIndex) 0 else 6, 0)
                    }
                )
            }
        }
    }

    /**
     * 创建只读 Header 键值行，值过长时由 Swing 标签自行裁切显示。
     */
    private fun createHeaderKeyValueRow(key: String, value: String): JPanel {
        return JBPanel<JBPanel<*>>(GridBagLayout()).apply {
            name = HEADER_KEY_VALUE_ROW_NAME
            isOpaque = true
            background = JBColor(0xFBFCFE, 0x2A2C31)
            border = JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor(0xD8DEE7, 0x3B3F46)),
                JBUI.Borders.empty(0, 9)
            )
            preferredSize = Dimension(0, 28)
            add(
                JLabel(key).apply {
                    name = HEADER_KEY_LABEL_NAME
                    font = font.deriveFont(Font.BOLD)
                },
                GridBagConstraints().apply {
                    gridx = 0
                    gridy = 0
                    weightx = 0.0
                    fill = GridBagConstraints.HORIZONTAL
                    anchor = GridBagConstraints.WEST
                    insets = Insets(0, 0, 0, 12)
                }
            )
            add(
                JLabel(value).apply {
                    name = HEADER_VALUE_LABEL_NAME
                    font = font.deriveFont(Font.PLAIN)
                },
                GridBagConstraints().apply {
                    gridx = 1
                    gridy = 0
                    weightx = 1.0
                    fill = GridBagConstraints.HORIZONTAL
                    anchor = GridBagConstraints.WEST
                }
            )
        }
    }

    /**
     * 将运行字段放入等宽列，保持 PID/TCP/HTTP 在同一行稳定对齐。
     */
    private fun addMetricField(panel: JPanel, column: Int, label: String, value: String, row: Int = 0) {
        panel.add(
            createMetricField(label, value),
            GridBagConstraints().apply {
                gridx = column
                gridy = row
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                anchor = GridBagConstraints.WEST
                insets = Insets(if (row == 0) 0 else 6, 0, 0, if (column == 2) 0 else 8)
            }
        )
    }

    /**
     * 创建单个运行信息块，用轻边框弱化表格感并突出字段值。
     */
    private fun createMetricField(label: String, value: String): JPanel {
        return JBPanel<JBPanel<*>>(GridBagLayout()).apply {
            name = RUNTIME_METRIC_NAME
            isOpaque = true
            background = JBColor(0xFBFCFE, 0x2A2C31)
            border = JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor(0xD8DEE7, 0x3B3F46)),
                JBUI.Borders.empty(0, 9)
            )
            preferredSize = Dimension(0, 28)
            add(
                JLabel(label).apply {
                    foreground = JBColor.GRAY
                },
                GridBagConstraints().apply {
                    gridx = 0
                    gridy = 0
                    weightx = 0.0
                    anchor = GridBagConstraints.WEST
                    insets = Insets(0, 0, 0, 10)
                }
            )
            add(
                JLabel(value).apply {
                    font = font.deriveFont(Font.PLAIN)
                    toolTipText = value
                    if (value.startsWith("●")) {
                        foreground = JBColor(0x2E7D32, 0x6AAB73)
                    } else if (value.startsWith("○")) {
                        foreground = JBColor.GRAY
                    }
                },
                GridBagConstraints().apply {
                    gridx = 1
                    gridy = 0
                    weightx = 1.0
                    fill = GridBagConstraints.HORIZONTAL
                    anchor = GridBagConstraints.WEST
                }
            )
        }
    }

    /**
     * 连接管理页顶部入口集中承载连接、全局 Header、检索、控制台和设置动作。
     */
    private fun createTopActionToolbar(): JComponent {
        val actions = listOf(
            AttachAction(project),
            ConnectAction(project),
            K8sConnectAction(project),
            GlobalHeaderAction(project) {
                refreshConnectionList()
            },
            ClearCacheAction(project),
            HelpAction(),
            JoinGroupAction(),
            AppreciationAction(),
        )
        val actionGroup = DefaultActionGroup().apply {
            add(actions[0])
            add(actions[1])
            add(actions[2])
            addSeparator()
            add(actions[3])
            addSeparator()
            add(actions[4])
            add(actions[5])
            add(actions[6])
            add(actions[7])
        }
        val toolbar: ActionToolbar = ActionManager.getInstance().createActionToolbar(
            TOP_ACTION_TOOLBAR_PLACE,
            actionGroup,
            true
        ).apply {
            targetComponent = this@ConnectionManagementPanel
        }
        toolbar.setMinimumButtonSize(JBUI.size(24, 24))
        val toolbarComponent = toolbar.component.apply {
            name = TOP_ACTION_TOOLBAR_NAME
            putClientProperty(
                TOP_ACTION_CLASSES_PROPERTY,
                actions.map { it.javaClass.name }
            )
            putClientProperty(TOP_ACTION_OBJECTS_PROPERTY, actions)
            alignmentX = LEFT_ALIGNMENT
        }
        toolbarComponent.border = JBUI.Borders.empty(3, 0,0,0)
        return toolbarComponent
    }

    private fun createAccountToolbar(): JComponent {
        val toolbar = ActionManager.getInstance().createActionToolbar(
            IdeaAccountToolbarAction.PLACE,
            DefaultActionGroup(IdeaAccountToolbarAction(project)),
            true
        ).apply {
            targetComponent = this@ConnectionManagementPanel
        }
        return toolbar.component.apply {
            name = ACCOUNT_TOOLBAR_NAME
            alignmentX = RIGHT_ALIGNMENT
        }
    }

    /**
     * 卡片右侧动作使用 IntelliJ ActionToolbar 渲染，和顶部工具栏保持一致的图标与交互样式。
     */
    private fun createCardActionToolbar(
        connectionId: String,
        title: String,
        applicationName: String,
        remark: String?,
        titlePanel: JPanel,
        titleParts: ConnectionTitle,
    ): JComponent {
        val actionClasses = mutableListOf(
            RemarkEditAction::class.java.name,
            ProjectHeaderAction::class.java.name,
        )
        val remarkEditAction = RemarkEditAction(connectionId, titlePanel, titleParts)
        val projectHeaderAction = ProjectHeaderAction(connectionId, title)
        val moreActions = MoreConnectionActions(
            SqlHistoryAction(applicationName),
            GroovyConsoleAction(connectionId, applicationName, remark),
            HotDeploymentAction(connectionId, applicationName),
            DeleteConnectionAction(project, connectionId, title),
        )
        val cardActions = mutableListOf<AnAction>(remarkEditAction, projectHeaderAction)
        val actionGroup = DefaultActionGroup().apply {
            add(remarkEditAction)
            add(projectHeaderAction)
            if (isConnected(connectionId)) {
                val disconnectAction = DisconnectSessionAction(project, connectionId)
                add(disconnectAction)
                cardActions.add(disconnectAction)
                actionClasses.add(DisconnectSessionAction::class.java.name)
                val stopAttachAction = StopAttachAction(project, connectionId)
                add(stopAttachAction)
                cardActions.add(stopAttachAction)
                actionClasses.add(StopAttachAction::class.java.name)
            } else {
                val reconnectAction = ReconnectSessionAction(project, connectionId)
                add(reconnectAction)
                cardActions.add(reconnectAction)
                actionClasses.add(ReconnectSessionAction::class.java.name)
            }
            add(moreActions)
            cardActions.add(moreActions)
            actionClasses.add(MoreConnectionActions::class.java.name)
        }
        activeCardActions = cardActions.toList()
        val toolbar: ActionToolbar = ActionManager.getInstance().createActionToolbar(
            CARD_ACTION_TOOLBAR_PLACE,
            actionGroup,
            true
        ).apply {
            targetComponent = this@ConnectionManagementPanel
            // setMiniMode(false)
            minimumButtonSize = JBUI.size(CARD_ACTION_BUTTON_SIZE, CARD_ACTION_BUTTON_SIZE)
        }
        return toolbar.component.apply {
            name = CARD_ACTION_TOOLBAR_NAME
            putClientProperty(CARD_ACTION_CLASSES_PROPERTY, actionClasses.toList())
            isOpaque = false
        }
    }

    /**
     * 次级连接动作收进更多菜单，避免卡片头部操作区持续变密。
     */
    private class MoreConnectionActions(
        vararg actions: AnAction,
    ) : DefaultActionGroup(
        DebugToolsBundle.message("action.more"),
        true,
    ) {
        val childActionsForTest: List<AnAction> = actions.toList()

        init {
            templatePresentation.description = DebugToolsBundle.message("action.more")
            templatePresentation.icon = AllIcons.Actions.More
            actions.forEach(::add)
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
    }

    private inner class SqlHistoryAction(
        private val applicationName: String,
    ) : AnAction(
        DebugToolsBundle.message("toolwindow.connection.sql.history"),
        DebugToolsBundle.message("toolwindow.connection.sql.history"),
        DebugToolsIcons.ToolWindow.Database,
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            openSqlHistory(applicationName)
        }

        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
    }

    /**
     * 当前连接 Header 设置入口，保存到连接运行态。
     */
    private inner class ProjectHeaderAction(
        private val connectionId: String,
        private val title: String,
    ) : AnAction(
        DebugToolsBundle.message("toolwindow.connection.header.project"),
        DebugToolsBundle.message("toolwindow.connection.header.project"),
        DebugToolsIcons.HttpMethod.Http,
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            showProjectHeaderDialog(connectionId, title)
        }
    }

    /**
     * 切换标题备注为内联编辑状态，保存逻辑仍复用原有编辑流程。
     */
    private inner class RemarkEditAction(
        private val connectionId: String,
        private val titlePanel: JPanel,
        private val titleParts: ConnectionTitle,
    ) : AnAction(
        DebugToolsBundle.message("toolwindow.connection.edit.remark"),
        DebugToolsBundle.message("toolwindow.connection.edit.remark"),
        AllIcons.Actions.Edit,
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            startRemarkEditing(connectionId, titlePanel, titleParts)
        }
    }

    /**
     * 只有真正已连接的卡片才展示停止和断开连接动作。
     */
    private fun isConnected(connectionId: String): Boolean {
        val client = projectState.getConnectionInfo(connectionId)?.client ?: return false
        return client.isActive
    }

    private fun showProjectHeaderDialog(connectionId: String, title: String) {
        val info = projectState.getConnectionInfo(connectionId) ?: return
        HeaderSettingsDialog(
            project = project,
            titleText = title,
            initialHeaders = linkedMapOf<String, String>().apply { putAll(info.headerMap) },
            saveNotificationKey = "toolwindow.connection.header.project.save",
            mode = HeaderTableMode.APPLICATION_SETTINGS,
            syncHeaderHandler = { action, source, key, value ->
                syncApplicationHeaderToProject(connectionId, action, source, key, value)
            },
        ) { headers ->
            projectState.setConnectionHeaders(connectionId, headers)
        }.show()
    }

    private fun syncApplicationHeaderToProject(
        connectionId: String,
        action: HeaderSyncAction,
        source: HeaderDisplaySource,
        key: String,
        value: String,
    ): Boolean {
        val normalizedKey = key.trim().takeIf { it.isNotEmpty() } ?: return false
        if (action != HeaderSyncAction.PROJECT || source != HeaderDisplaySource.CONNECTION) {
            return false
        }
        val settingState = DebugToolsGlobalSettingState.getInstance()
        settingState.putGlobalHeader(normalizedKey, value.trim())
        notifyHeaderSettingsChanged()
        val info = projectState.getConnectionInfo(connectionId) ?: return true
        val headers = linkedMapOf<String, String>().apply {
            putAll(info.headerMap)
            remove(normalizedKey)
        }
        projectState.setConnectionHeaders(connectionId, headers)
        return true
    }

    private fun toggleDetails(connectionId: String, bodyPanel: JPanel) {
        val expanded = !bodyPanel.isVisible
        bodyPanel.isVisible = expanded
        if (expanded) {
            expandedConnectionIds.add(connectionId)
        } else {
            expandedConnectionIds.remove(connectionId)
        }
        refreshConnectionList()
        refreshLayoutFrom(bodyPanel.parent)
    }

    /**
     * 创建标题区域：悬停通过 tooltip 展示完整名称，编辑按钮用于修改连接备注。
     */
    private fun createTitleEditor(titleParts: ConnectionTitle): JPanel {
        return JBPanel<JBPanel<*>>(BorderLayout(6, 0)).apply {
            name = TITLE_PANEL_NAME
            isOpaque = false
            val titleLabel = createTitleLabel(titleParts)
            add(titleLabel, BorderLayout.CENTER)
        }
    }

    private fun startRemarkEditing(
        connectionId: String,
        titlePanel: JPanel,
        titleParts: ConnectionTitle,
    ) {
        val editorPanel = JBPanel<JBPanel<*>>(BorderLayout(6, 0)).apply {
            name = REMARK_EDITOR_PANEL_NAME
            isOpaque = false
        }
        val editor = JBTextField(titleParts.remark).apply {
            name = REMARK_EDITOR_NAME
            toolTipText = DebugToolsBundle.message("toolwindow.connection.edit.remark")
            preferredSize = Dimension(240, 26)
        }
        fun finishEditing(save: Boolean) {
            if (editorPanel.parent !== titlePanel) {
                return
            }
            if (save) {
                titleParts.remark = editor.text.trim()
                projectState.getConnectionInfo(connectionId)?.remark = titleParts.remark
            }
            titlePanel.remove(editorPanel)
            titlePanel.add(createTitleLabel(titleParts), BorderLayout.CENTER)
            refreshLayoutFrom(titlePanel)
        }

        val saveAction = SaveRemarkAction { finishEditing(save = true) }
        val cancelAction = CancelRemarkAction { finishEditing(save = false) }
        activeRemarkActions = listOf(saveAction, cancelAction)

        titlePanel.components
            .filterIsInstance<JLabel>()
            .firstOrNull { it.name == TITLE_LABEL_NAME }
            ?.let(titlePanel::remove)
        editorPanel.add(editor, BorderLayout.CENTER)
        editorPanel.add(createRemarkActionToolbar(saveAction, cancelAction), BorderLayout.EAST)
        titlePanel.add(editorPanel, BorderLayout.CENTER)
        editor.addActionListener { finishEditing(save = true) }
        editor.registerKeyboardAction(
            { finishEditing(save = false) },
            KeyStroke.getKeyStroke("ESCAPE"),
            WHEN_FOCUSED
        )
        refreshLayoutFrom(titlePanel)
        editor.requestFocusInWindow()
        editor.selectAll()
    }

    private fun createRemarkActionToolbar(vararg actions: AnAction): JComponent {
        val actionGroup = DefaultActionGroup().apply {
            actions.forEach(::add)
        }
        val toolbar = ActionManager.getInstance().createActionToolbar(
            REMARK_ACTION_TOOLBAR_PLACE,
            actionGroup,
            true
        ).apply {
            targetComponent = this@ConnectionManagementPanel
        }
        return toolbar.component.apply {
            name = REMARK_ACTION_TOOLBAR_NAME
            putClientProperty(REMARK_ACTION_CLASSES_PROPERTY, actions.map { it::class.java.name })
            isOpaque = false
        }
    }

    private class SaveRemarkAction(
        private val save: () -> Unit,
    ) : AnAction(
        DebugToolsBundle.message("action.save"),
        DebugToolsBundle.message("action.save"),
        AllIcons.Actions.MenuSaveall,
    ) {
        override fun actionPerformed(e: AnActionEvent) = save()
    }

    private class CancelRemarkAction(
        private val cancel: () -> Unit,
    ) : AnAction(
        DebugToolsBundle.message("action.cancel"),
        DebugToolsBundle.message("action.cancel"),
        AllIcons.Actions.Cancel,
    ) {
        override fun actionPerformed(e: AnActionEvent) = cancel()
    }

    private fun createTitleLabel(titleParts: ConnectionTitle): JLabel {
        return JLabel(titleParts.displayText()).apply {
            name = TITLE_LABEL_NAME
            font = font.deriveFont(Font.BOLD)
            toolTipText = titleParts.tooltipText()
        }
    }

    private fun refreshLayoutFrom(component: Component?) {
        var current = component
        while (current != null) {
            current.invalidate()
            current.revalidate()
            current.repaint()
            current = current.parent
        }
    }

    override fun refreshBundle() {
        refreshToolbarComponent(topActionToolbarComponent, BorderLayout.WEST) {
            createTopActionToolbar().also { topActionToolbarComponent = it }
        }
        refreshToolbarComponent(accountToolbarComponent, BorderLayout.EAST) {
            createAccountToolbar().also { accountToolbarComponent = it }
        }
        searchField?.textEditor?.emptyText?.text =
            DebugToolsBundle.message("toolwindow.connection.search.placeholder")
        refreshConnectionList()
        refreshLayoutFrom(this)
    }

    /**
     * ActionToolbar 会缓存创建时的 Presentation，语言切换后需要重建才能刷新 tooltip。
     */
    private fun refreshToolbarComponent(
        oldComponent: JComponent?,
        constraints: String,
        createComponent: () -> JComponent,
    ) {
        val parent = oldComponent?.parent as? JPanel ?: return
        parent.remove(oldComponent)
        parent.add(createComponent(), constraints)
    }

    /**
     * 摘要区任意非按钮位置都可展开连接详情，减少用户必须点小箭头的精确操作。
     */
    private fun installToggleOnClick(component: Component, connectionId: String, bodyPanel: JPanel) {
        if (isInteractiveComponent(component)) {
            return
        }
        component.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                toggleDetails(connectionId, bodyPanel)
            }
        })
        if (component is Container) {
            component.components.forEach { child ->
                installToggleOnClick(child, connectionId, bodyPanel)
            }
        }
    }

    private fun isInteractiveComponent(component: Component): Boolean {
        return component is JButton ||
                component is JTextField ||
                component is JComboBox<*> ||
                component.name in INTERACTIVE_COMPONENT_NAMES
    }

    private fun tagLabel(text: String): JLabel {
        return JLabel(text, SwingConstants.CENTER).apply {
            border = JBUI.Borders.empty(1, 6)
            isOpaque = true
            background = JBColor(0xEEF1F5, 0x3A3D42)
            foreground = JBColor(0x4D515A, 0xC9CDD4)
        }
    }

    private fun k8sTagLabel(text: String = "K8s"): JLabel {
        return JLabel(text, DebugToolsIcons.K8s, SwingConstants.CENTER).apply {
            border = JBUI.Borders.empty(1, 6)
            isOpaque = true
            background = JBColor(0xEBF3FE, 0x223555)
            foreground = JBColor(0x2462CB, 0x7CA4EC)
        }
    }

    override fun dispose() {
        disposed = true
    }

    private companion object {
        const val MIN_CONTENT_WIDTH = 560
        const val MIN_CARD_WIDTH = 540
        const val CONNECTION_CARD_NAME = "connection-card"
        const val CARD_HEADER_NAME = "connection-card-header"
        const val CARD_BODY_NAME = "connection-card-body"
        const val CARD_ACTION_TOOLBAR_NAME = "connection-card-action-toolbar"
        const val CARD_ACTION_CLASSES_PROPERTY = "connection-card-action-classes"
        const val CARD_ACTION_TOOLBAR_PLACE = "toolbar@DebugToolsConnectionCard"
        const val CARD_ACTION_BUTTON_SIZE = 24
        const val TITLE_PANEL_NAME = "connection-title-panel"
        const val RUNTIME_METRIC_NAME = "connection-runtime-metric"
        const val TITLE_LABEL_NAME = "connection-title-label"
        const val REMARK_EDITOR_PANEL_NAME = "connection-remark-editor-panel"
        const val REMARK_ACTION_TOOLBAR_NAME = "connection-remark-action-toolbar"
        const val REMARK_ACTION_CLASSES_PROPERTY = "connection-remark-action-classes"
        const val REMARK_ACTION_TOOLBAR_PLACE = "toolbar@DebugToolsRemarkEdit"
        const val EMPTY_LABEL_NAME = "connection-empty-label"
        const val CLASS_LOADER_COMBO_NAME = "connection-class-loader-combo"
        const val PRINT_SQL_PANEL_NAME = "connection-print-sql-panel"
        const val METHOD_SCRIPT_ROW_NAME = "connection-method-script-row"
        const val METHOD_SCRIPT_COMBO_NAME = "connection-method-script-combo"
        const val METHOD_SCRIPT_TOOLBAR_NAME = "connection-method-script-toolbar"
        const val HEADER_KEY_VALUE_PANEL_NAME = "connection-header-key-value-panel"
        const val HEADER_KEY_VALUE_ROW_NAME = "connection-header-key-value-row"
        const val HEADER_KEY_LABEL_NAME = "connection-header-key-label"
        const val HEADER_VALUE_LABEL_NAME = "connection-header-value-label"
        const val REMARK_EDITOR_NAME = "connection-remark-editor"
        const val TOOLBAR_PANEL_NAME = "connection-toolbar-panel"
        const val TOOLBAR_ROW_NAME = "connection-toolbar-row"
        const val TOP_ACTION_TOOLBAR_NAME = "connection-top-action-toolbar"
        const val ACCOUNT_TOOLBAR_NAME = "connection-account-toolbar"
        const val TOP_ACTION_CLASSES_PROPERTY = "connection-top-action-classes"
        const val TOP_ACTION_OBJECTS_PROPERTY = "connection-top-action-objects"
        const val TOP_ACTION_TOOLBAR_PLACE = "toolbar@DebugToolsConnection"
        const val TOP_ACTION_TOOLBAR_LEFT_OFFSET = 8
        const val SEARCH_ROW_NAME = "connection-search-row"
        const val SEARCH_FIELD_MAX_WIDTH = 520
        const val EDITABLE_LABEL_WIDTH = 104

        val INTERACTIVE_COMPONENT_NAMES = setOf(
            CARD_ACTION_TOOLBAR_NAME,
            METHOD_SCRIPT_ROW_NAME,
            METHOD_SCRIPT_TOOLBAR_NAME,
            HEADER_KEY_VALUE_ROW_NAME,
        )

        fun escapeHtml(text: String): String {
            return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
        }
    }

    private data class ConnectionTitle(
        var remark: String,
        val applicationName: String,
        val fullApplicationName: String,
        val moduleName: String? = null,
        val projectName: String? = null,
    ) {
        fun displayText(): String {
            return if (remark.isBlank()) {
                applicationName
            } else {
                "$remark ($applicationName)"
            }
        }

        /**
         * 标题 tooltip 展示运行上下文；缺失模块或项目时不占空行。
         */
        fun tooltipText(): String {
            val rows = mutableListOf(fullApplicationName)
            moduleName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                rows.add("${DebugToolsBundle.message("attach.server.module")} $it")
            }
            projectName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                rows.add("${DebugToolsBundle.message("attach.server.project")} $it")
            }
            return rows.joinToString(separator = "<br>", prefix = "<html>", postfix = "</html>") { escapeHtml(it) }
        }
    }

    private data class ConnectionCardData(
        val connectionId: String,
        val title: String,
        val applicationName: String,
        val fullApplicationName: String,
        val moduleName: String?,
        val projectName: String?,
        val remark: String?,
        val status: String,
        val source: String,
        val isK8s: Boolean = false,
        val k8sMetadata: ProjectState.K8sConnectionMetadata? = null,
        val pidOrHostLabel: String,
        val pidOrHostValue: String,
        val tcp: String,
        val http: String,
    )

    /**
     * 滚动列表跟随 ToolWindow 视口宽度变化，避免卡片停留在固定宽度。
     */
    private class WidthTrackingPanel : JBPanel<WidthTrackingPanel>(), Scrollable {

        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize

        override fun getScrollableUnitIncrement(visibleRect: Rectangle, orientation: Int, direction: Int): Int = 16

        override fun getScrollableBlockIncrement(visibleRect: Rectangle, orientation: Int, direction: Int): Int = 64

        override fun getScrollableTracksViewportWidth(): Boolean = true

        override fun getScrollableTracksViewportHeight(): Boolean = false
    }

    /**
     * 卡片在列表里只横向填满视口，纵向始终保持自身内容高度，避免 BoxLayout 拉出大片空白。
     */
    private class WidthFillCardPanel(layout: LayoutManager) : JBPanel<WidthFillCardPanel>(layout) {

        override fun getMaximumSize(): Dimension = Dimension(Int.MAX_VALUE, preferredSize.height)
    }

}
