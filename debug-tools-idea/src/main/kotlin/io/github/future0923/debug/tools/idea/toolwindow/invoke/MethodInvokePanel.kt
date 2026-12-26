package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.Alarm
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.IconUtil
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.packet.request.CancelRunTargetMethodStreamRequestPacket
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.client.socket.ClientConnectState
import io.github.future0923.debug.tools.idea.client.socket.utils.SocketSendUtils
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.HeaderSettingsChangedListener
import io.github.future0923.debug.tools.idea.setting.notifyHeaderSettingsChanged
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordStorageService
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpCurlBuilder
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpInput
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpInputSnapshot
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpParameterResolver
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpParameters
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpRequest
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpRequestBuilder
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpRequestSender
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpResponse
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.ControllerHttpSender
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpResponsePanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpRequestPanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.HttpTargetPanel
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.SpringBootHttpConfig
import io.github.future0923.debug.tools.idea.toolwindow.invoke.http.SpringBootHttpConfigResolver
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.combobox.ClassLoaderComboBox
import io.github.future0923.debug.tools.idea.ui.main.MethodContextRunTargetSource
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.ui.main.QuickDebugFormData
import io.github.future0923.debug.tools.idea.ui.main.QuickDebugRequestPanel
import io.github.future0923.debug.tools.idea.ui.main.QuickDebugRunService
import io.github.future0923.debug.tools.idea.ui.main.ResponsePanel
import io.github.future0923.debug.tools.idea.ui.main.StreamDisplayConfig
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplaySource
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderSyncAction
import io.github.future0923.debug.tools.idea.utils.DebugToolsActionUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dimension
import java.awt.Font
import java.awt.GridLayout
import java.awt.Insets
import java.awt.datatransfer.StringSelection
import java.util.concurrent.atomic.AtomicLong
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultComboBoxModel
import javax.swing.DefaultListCellRenderer
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.Timer
import javax.swing.border.LineBorder

/**
 * 新版 ToolWindow 的方法请求页骨架，先提供类似 HTTP Client 的多请求工作台。
 */
class MethodInvokePanel(
    override val project: Project,
    initialMethodDataContext: MethodDataContext,
    private val httpSender: ControllerHttpSender = ControllerHttpRequestSender(),
    override val transferController: MethodInvokeTransferController? = null,
) : JBPanel<MethodInvokePanel>(BorderLayout()), Disposable, MethodInvokePageToolbarController, LocalizableUi {

    private var methodDataContext: MethodDataContext = initialMethodDataContext
    private val projectState = ProjectState.getInstance(project)
    private val settingState = DebugToolsGlobalSettingState.getInstance()
    private val runService by lazy {
        QuickDebugRunService(project, settingState)
    }
    private val applicationComboBox = JComboBox<ConnectionOption>()
    private val classLoaderPanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val responseContentPanel = JBPanel<JBPanel<*>>(BorderLayout()).apply {
        isOpaque = false
    }
    private val requestEditorPanel = JBPanel<JBPanel<*>>(BorderLayout()).apply {
        isOpaque = false
    }
    private lateinit var requestResponseSplitter: JBSplitter
    private lateinit var signatureField: JBTextField
    private lateinit var targetPanel: JBPanel<JBPanel<*>>
    private var classLoaderComboBox: ClassLoaderComboBox? = null
    private lateinit var requestPanel: QuickDebugRequestPanel
    private var httpRequestPanel: HttpRequestPanel? = null
    private val httpTargetPanel = HttpTargetPanel(project, this) { refreshCurrentHttpRequest() }
    private var currentHttpInputSnapshot: ControllerHttpInputSnapshot? = null
    private var currentHttpRequest: ControllerHttpRequest? = null
    private var currentHttpPreviewParamText: String? = null
    private val httpPreviewVersion = AtomicLong(0)
    @Volatile
    private var canConvertToHttp = false
    private val canConvertToHttpVersion = AtomicLong(0)
    private var currentResponseDisposable: Disposable? = null
    private var currentStreamingResponsePanel: StreamingInvokeResponsePanel? = null
    private val runResultsToClear = linkedSetOf<RunResultCleanup>()
    private var currentRunResult: RunResultCleanup? = null
    private val runIcon: Icon by lazy { scaleRunIcon(AllIcons.Actions.Execute) }
    private lateinit var runButton: JButton
    private val requestRunningIcons: Array<Icon> by lazy { createRequestRunningIcons() }
    private val requestRunningTimer = Timer(130) { tickRequestRunningIcon() }
    private var requestRunningIconIndex = 0
    private val requestTimeoutAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
    private var requestRunning = false
    private var requestRunningToken = 0L
    private var lastSelectedConnectionId: String? = null
    private var userSelectedApplication = false
    private var responseDividerAdjustedByUser = false
    private var applyingResponseDividerProportion = false
    private var suppressApplicationSelectionEvent = false
    private val applicationAutoSelectVersion = AtomicLong(0)
    private var viewMode: ViewMode = ViewMode.METHOD_INVOKE
    private var disposed = false

    private val connectionInfosListenerDisposable = projectState.addConnectionStructureListener {
        refreshApplicationsLater()
    }

    private val connectionHeaderListenerDisposable = projectState.addConnectionInfosListener {
        refreshRequestHeadersLater()
    }

    private val connectionRuntimeListenerDisposable = projectState.addConnectionRuntimeListener { connectionId, state ->
        refreshClassLoaderWhenSelectedConnectionReady(connectionId, state)
    }

    init {
        name = METHOD_INVOKE_PANEL_NAME
        border = JBUI.Borders.empty()
        Disposer.register(this, connectionInfosListenerDisposable)
        Disposer.register(this, connectionHeaderListenerDisposable)
        Disposer.register(this, connectionRuntimeListenerDisposable)
        ApplicationManager.getApplication().messageBus.connect(this).subscribe(
            HeaderSettingsChangedListener.TOPIC,
            HeaderSettingsChangedListener { refreshRequestHeadersLater() },
        )

        add(createRequestWorkspace(), BorderLayout.CENTER)
        refreshCanConvertToHttpLater()
    }

    override val toolbarTargetComponent: JComponent
        get() = this

    override val canCopyAsCurl: Boolean
        get() = canConvertToHttp

    internal fun refreshTransferAction() {
        revalidate()
        repaint()
    }

    /**
     * 只做导航动作，不触发 PSI 解析或请求状态变更。
     */
    override fun navigateToCurrentMethod() {
        methodDataContext.psiMethod.takeIf { it.canNavigate() }?.navigate(true)
    }

    override fun refreshApplicationsFromToolbar() {
        refreshApplicationsLater(forceAutoDetect = true)
    }

    override fun refreshBundle() {
        if (::runButton.isInitialized) {
            runButton.toolTipText = DebugToolsBundle.message(
                if (requestRunning) "toolwindow.invoke.request.running" else "toolwindow.invoke.request.run"
            )
        }
        if (::targetPanel.isInitialized) {
            rebuildTargetPanel()
            refreshRunButtonState()
        }
        classLoaderComboBox?.repaint()
        applicationComboBox.repaint()
        revalidate()
        repaint()
    }

    /**
     * 复制当前参数 JSON，和请求编辑器中可见内容保持一致。
     */
    override fun copyCurrentRequest() {
        val text =
            if (::requestPanel.isInitialized) requestPanel.editor.text else methodDataContext.initialEditorText.orEmpty()
        CopyPasteManager.getInstance().setContents(StringSelection(text))
    }

    /**
     * Controller 方法调用和 HTTP 转换视图都基于点击瞬间的输入生成 cURL。
     */
    override fun copyCurrentRequestAsCurl() {
        when (viewMode) {
            ViewMode.METHOD_INVOKE -> buildCurrentMethodHttpRequest { request, _, _, _ ->
                copyCurlToClipboard(request)
            }

            ViewMode.HTTP_CONVERT -> copyCurrentHttpRequestAsCurl()
        }
    }

    /**
     * 保存当前请求参数到方法缓存，复用运行前的缓存结构。
     */
    override fun saveCurrentRequest() {
        if (!::requestPanel.isInitialized) return
        val formData = requestPanel.getFormDataOrNotify() ?: return
        val cache = MethodContextRunTargetSource(methodDataContext).buildParamCache(formData)
        settingState.putMethodParamCache(methodDataContext.cacheKey, cache)
    }

    private fun createRequestWorkspace(): JComponent {
        requestResponseSplitter = JBSplitter(true, WAITING_RESPONSE_PROPORTION).apply {
            name = REQUEST_RESPONSE_SPLITTER_NAME
            divider.border = JBUI.Borders.customLine(JBColor.border(), 0, 0, 1, 0)
            firstComponent = createRequestEditor().apply {
                minimumSize = Dimension(0, 0)
            }
            secondComponent = createResponsePanel().apply {
                minimumSize = Dimension(0, 0)
            }
            addPropertyChangeListener("proportion") {
                if (!applyingResponseDividerProportion) {
                    responseDividerAdjustedByUser = true
                }
            }
        }
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = false
            add(requestResponseSplitter, BorderLayout.CENTER)
        }
    }

    private fun createRequestEditor(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty()
            add(createTargetPanel(), BorderLayout.NORTH)
            rebuildRequestPanel()
            add(requestEditorPanel, BorderLayout.CENTER)
        }
    }

    /**
     * 目标区先从 ProjectState 读取项目内连接，并按选中的连接带出已缓存的 ClassLoader。
     */
    private fun createTargetPanel(): JPanel {
        reloadApplications()
        applicationComboBox.name = APPLICATION_COMBO_NAME
        applicationComboBox.renderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ): Component {
                val component = super.getListCellRendererComponent(
                    list,
                    (value as? ConnectionOption)?.displayText.orEmpty(),
                    index,
                    isSelected,
                    cellHasFocus,
                )
                if (component is JComponent) {
                    component.toolTipText = (value as? ConnectionOption)?.tooltipText
                }
                return component
            }
        }
        applyTargetComboStyle(applicationComboBox)
        classLoaderPanel.isOpaque = false
        applicationComboBox.addActionListener {
            if (suppressApplicationSelectionEvent) {
                return@addActionListener
            }
            userSelectedApplication = true
            lastSelectedConnectionId = selectedConnectionInfo()?.connectionId
            refreshApplicationTooltip()
            rebuildClassLoaderComboBox(selectedConnectionInfo(), forceRemoteDefault = true)
            if (viewMode == ViewMode.METHOD_INVOKE && ::requestPanel.isInitialized) {
                requestPanel.refreshHeaderDisplay()
                requestPanel.methodScriptComboBox.setPreferredSelection(
                    settingState.getDefaultMethodAroundName(lastSelectedConnectionId)
                )
            }
        }
        rebuildClassLoaderComboBox(selectedConnectionInfo())
        autoSelectApplicationLater(forceAutoDetect = false)

        signatureField = createMethodSignatureField().apply {
            name = METHOD_SIGNATURE_FIELD_NAME
            toolTipText = methodDataContext.displayMethodSignature
        }

        targetPanel = JBPanel<JBPanel<*>>().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.empty()
        }
        rebuildTargetPanel()
        return targetPanel
    }

    private fun rebuildTargetPanel() {
        if (!::targetPanel.isInitialized) {
            return
        }
        targetPanel.removeAll()
        targetPanel.add(createMethodInvokeToolbarRow())
        targetPanel.add(Box.createVerticalStrut(JBUI.scale(6)))
        if (viewMode == ViewMode.HTTP_CONVERT) {
            targetPanel.add(httpTargetPanel.createTargetControlsRow())
            targetPanel.add(Box.createVerticalStrut(JBUI.scale(6)))
            targetPanel.add(httpTargetPanel.createUrlRow(createTargetActionColumn(createRunButton())))
        } else {
            targetPanel.add(createTargetControlsRow())
            targetPanel.add(Box.createVerticalStrut(JBUI.scale(6)))
            targetPanel.add(createSignatureRunRow())
        }
        targetPanel.revalidate()
        targetPanel.repaint()
    }

    private fun createMethodInvokeToolbarRow(): JComponent {
        return createMethodInvokePageToolbar(this@MethodInvokePanel).apply {
            when (viewMode) {
                ViewMode.METHOD_INVOKE -> {
                    createConvertHttpButton()?.let { add(it, BorderLayout.EAST) }
                }

                ViewMode.HTTP_CONVERT -> {
                    add(createHttpBackButton(), BorderLayout.EAST)
                }
            }
        }
    }

    /**
     * 连接和 ClassLoader 保持同一行，避免窄 ToolWindow 下和方法输入互相挤压。
     */
    private fun createTargetControlsRow(): JPanel {
        return JBPanel<JBPanel<*>>(GridLayout(1, 2, JBUI.scale(8), 0)).apply {
            name = TARGET_CONTROLS_NAME
            isOpaque = false
            maximumSize = Dimension(Int.MAX_VALUE, JBUI.scale(28))
            preferredSize = Dimension(0, JBUI.scale(28))
            add(applicationComboBox)
            add(classLoaderPanel)
        }
    }

    /**
     * 方法签名和运行按钮单独成行，运行按钮始终贴近当前将要执行的方法。
     */
    private fun createSignatureRunRow(): JPanel {
        return JBPanel<JBPanel<*>>(BorderLayout(JBUI.scale(7), 0)).apply {
            name = SIGNATURE_ROW_NAME
            isOpaque = false
            maximumSize = Dimension(Int.MAX_VALUE, RUN_BUTTON_SIZE)
            preferredSize = Dimension(0, RUN_BUTTON_SIZE)
            add(signatureField, BorderLayout.CENTER)
            add(createTargetActionColumn(createRunButton()), BorderLayout.EAST)
        }
    }

    private fun createConvertHttpButton(): JComponent? {
        if (!canConvertToHttp) {
            return null
        }
        return createHttpSwitchToolbar(CONVERT_HTTP_BUTTON_NAME, "toolwindow.invoke.http.convert") {
            convertCurrentRequestToHttp()
        }
    }

    /**
     * Controller 判断会读取 PSI，必须在后台 read action 中完成；UI 重建只读取缓存结果。
     */
    private fun refreshCanConvertToHttpLater() {
        val token = canConvertToHttpVersion.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val canConvert = DebugToolsReadAction.compute {
                ControllerHttpRequestBuilder.canConvert(methodDataContext.psiMethod)
            }
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed || token != canConvertToHttpVersion.get()) {
                    return@invokeLater
                }
                canConvertToHttp = canConvert
                if (viewMode == ViewMode.METHOD_INVOKE && ::targetPanel.isInitialized) {
                    rebuildTargetPanel()
                }
            }
        }
    }

    private fun createHttpBackButton(): JComponent {
        return createHttpSwitchToolbar(HTTP_BACK_BUTTON_NAME, "toolwindow.invoke.http.back") {
            restoreMethodInvokeView()
        }
    }

    private fun createHttpSwitchToolbar(
        componentName: String,
        tooltipKey: String,
        action: () -> Unit,
    ): JComponent {
        val actionGroup = DefaultActionGroup().apply {
            add(object : AnAction(
                DebugToolsBundle.message(tooltipKey),
                DebugToolsBundle.message(tooltipKey),
                DebugToolsIcons.Action.Convert,
            ) {
                override fun actionPerformed(e: AnActionEvent) {
                    action()
                }

                override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
            })
        }
        val toolbar: ActionToolbar = ActionManager.getInstance().createActionToolbar(
            HTTP_SWITCH_TOOLBAR_PLACE,
            actionGroup,
            true,
        ).apply {
            targetComponent = this@MethodInvokePanel
        }
        return toolbar.component.apply {
            name = componentName
            toolTipText = DebugToolsBundle.message(tooltipKey)
            putClientProperty(HTTP_SWITCH_ACTION_PROPERTY, action)
            border = JBUI.Borders.empty()
            preferredSize = Dimension(HTTP_SWITCH_BUTTON_SIZE, HTTP_SWITCH_BUTTON_SIZE)
            minimumSize = preferredSize
            maximumSize = preferredSize
        }
    }

    /**
     * 运行当前方法请求，使用图标按钮降低目标区视觉重量。
     */
    private fun createRunButton(): JButton {
        return JButton(runIcon).apply {
            name = RUN_BUTTON_NAME
            toolTipText = DebugToolsBundle.message("toolwindow.invoke.request.run")
            isFocusable = false
            isOpaque = false
            isContentAreaFilled = false
            isBorderPainted = false
            border = JBUI.Borders.empty()
            margin = Insets(0, 0, 0, 0)
            preferredSize = Dimension(RUN_BUTTON_SIZE, RUN_BUTTON_SIZE)
            minimumSize = preferredSize
            addActionListener {
                runCurrentModeRequest()
            }
            runButton = this
        }
    }

    private fun createTargetActionColumn(action: JComponent? = null): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = false
            preferredSize = Dimension(TARGET_ACTION_COLUMN_WIDTH, RUN_BUTTON_SIZE)
            minimumSize = preferredSize
            maximumSize = preferredSize
            action?.let { add(it, BorderLayout.EAST) }
        }
    }

    /**
     * 方法签名只做静态展示和复制，不提供补全或输入切换方法。
     */
    private fun createMethodSignatureField(): JBTextField {
        return createTargetDisplayField(methodDataContext.displayMethodInputText)
    }

    private fun createTargetDisplayField(text: String): JBTextField {
        return JBTextField(text).apply {
            isEditable = false
            isOpaque = true
            background = TARGET_FIELD_BACKGROUND
            foreground = TARGET_TEXT_COLOR
            border = JBUI.Borders.compound(
                LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1)),
                JBUI.Borders.empty(0, 10)
            )
            font = Font(Font.MONOSPACED, font.style, font.size)
            preferredSize = Dimension(0, TARGET_FIELD_HEIGHT)
            minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
            maximumSize = Dimension(Int.MAX_VALUE, TARGET_FIELD_HEIGHT)
        }
    }

    /**
     * 同一个发送按钮按当前视图分发：方法视图走反射调用，HTTP 视图走真实 HTTP 请求。
     */
    private fun runCurrentModeRequest() {
        when (viewMode) {
            ViewMode.METHOD_INVOKE -> runCurrentRequest()
            ViewMode.HTTP_CONVERT -> runCurrentHttpRequest()
        }
    }

    /**
     * 从当前选中的应用连接发起方法调用，流程与快速调试 Dialog 的 OK 动作保持一致。
     */
    private fun runCurrentRequest() {
        if (requestRunning) {
            return
        }
        val connectionId = selectedConnectionInfo()?.connectionId
        if (connectionId.isNullOrBlank()) {
            DebugToolsActionUtil.showConnectionIdRequired(project)
            return
        }
        if (DebugToolsActionUtil.checkAttachSocketError(project, connectionId)) {
            return
        }

        val formData = requestPanel.getFormDataOrNotify() ?: return
        val responseService = MethodInvokeResponseService.getInstance(project)
        runService.run(
            source = MethodContextRunTargetSource(methodDataContext),
            formData = formData,
            connectionId = connectionId,
        ) { requestIdentity, recordIdentity ->
            // 参数解析和请求文件写入成功后，才替换上次结果并进入等待状态。
            prepareForNewRequest()
            responseService.register(requestIdentity, this, connectionId, recordIdentity, formData.streamDisplayConfig)
            setRequestRunning(true)
        }
    }

    private fun runCurrentHttpRequest() {
        if (requestRunning) {
            return
        }
        val httpInput = currentHttpInput(stopTableEditing = true)
        val scheme = httpTargetPanel.schemeText()
        val host = httpTargetPanel.hostText()
        val port = httpTargetPanel.portText()
        val contextPath = httpTargetPanel.contextPathText()
        val headerSources = currentHttpHeaderSources()
        prepareForNewRequest()
        setRequestRunning(true)
        ApplicationManager.getApplication().executeOnPooledThread {
            val request = DebugToolsReadAction.compute {
                ControllerHttpRequestBuilder.build(
                    methodDataContext.psiMethod,
                    httpInput,
                    scheme,
                    host,
                    port,
                    contextPath,
                    connectionHeaders = headerSources.connectionHeaders,
                    globalHeaders = headerSources.globalHeaders,
                )
            }
            if (request == null) {
                ApplicationManager.getApplication().invokeLater {
                    if (!disposed && !project.isDisposed) {
                        setRequestRunning(false)
                    }
                }
                return@executeOnPooledThread
            }
            val response = httpSender.send(request)
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed || viewMode != ViewMode.HTTP_CONVERT) {
                    return@invokeLater
                }
                currentHttpRequest = request
                httpTargetPanel.refreshUrl(request)
                setRequestRunning(false)
                showHttpResponse(request, response)
            }
        }
    }

    /**
     * 请求按钮状态跟随当前页最近一次方法调用，响应回来或超时后恢复可点击。
     */
    private fun setRequestRunning(running: Boolean) {
        if (!::runButton.isInitialized) {
            requestRunning = running
            return
        }
        requestTimeoutAlarm.cancelAllRequests()
        requestRunning = running
        if (running) {
            val token = ++requestRunningToken
            requestTimeoutAlarm.addRequest({
                if (requestRunning && requestRunningToken == token) {
                    setRequestRunning(false)
                }
            }, REQUEST_RUNNING_TIMEOUT_MS)
        } else {
            requestRunningToken++
        }
        runButton.isEnabled = !running
        if (running) {
            requestRunningIconIndex = 0
            runButton.icon = requestRunningIcons[requestRunningIconIndex]
            requestRunningTimer.start()
        } else {
            requestRunningTimer.stop()
            runButton.icon = runIcon
        }
        runButton.toolTipText = DebugToolsBundle.message(
            if (running) "toolwindow.invoke.request.running" else "toolwindow.invoke.request.run"
        )
    }

    /**
     * 语言切换会重建目标区，重建后的运行按钮需要继承当前请求状态。
     */
    private fun refreshRunButtonState() {
        if (!::runButton.isInitialized) {
            return
        }
        runButton.isEnabled = !requestRunning
        runButton.icon = if (requestRunning) {
            requestRunningIcons[requestRunningIconIndex]
        } else {
            runIcon
        }
        runButton.toolTipText = DebugToolsBundle.message(
            if (requestRunning) "toolwindow.invoke.request.running" else "toolwindow.invoke.request.run"
        )
    }

    private fun tickRequestRunningIcon() {
        if (!requestRunning || !::runButton.isInitialized) {
            requestRunningTimer.stop()
            return
        }
        requestRunningIconIndex = (requestRunningIconIndex + 1) % requestRunningIcons.size
        runButton.icon = requestRunningIcons[requestRunningIconIndex]
    }

    internal fun showRequestRunningForTest() {
        prepareForNewRequest()
        setRequestRunning(true)
    }

    internal fun currentStreamingResponsePanelForTest(): StreamingInvokeResponsePanel? {
        return currentStreamingResponsePanel
    }

    /**
     * 新一次调用开始时清掉上一轮响应展示，避免 Flux 事件列表跨请求残留。
     */
    private fun prepareForNewRequest() {
        cancelCurrentStreamingResponse()
        MethodInvokeResponseService.getInstance(project).unregisterPanel(this)
        clearCurrentRunResult()
        resetResponsePlaceholder()
        disposeCurrentResponse()
    }

    fun restoreFromRecord(record: InvokeRecordDTO) {
        val runDTO = record.parseRunDTO()
        requestPanel.restoreFormData(
            QuickDebugFormData(
                itemHeaderMap = record.headers,
                classLoader = runDTO.classLoader,
                paramText = record.parameterJson,
                xxlJobParam = runDTO.xxlJobParam.orEmpty(),
                traceMethodDTO = runDTO.traceMethodDTO ?: io.github.future0923.debug.tools.common.dto.TraceMethodDTO(),
                methodAroundName = record.methodAroundName,
                streamDisplayConfig = requestPanel.getStreamDisplayConfig(),
                initializeWebContext = runDTO.isInitializeWebContext,
            )
        )
        classLoaderComboBox?.setSelectedClassLoader(runDTO.classLoader)
    }

    private fun reloadApplications() {
        val selectedConnectionId = lastSelectedConnectionId ?: selectedConnectionInfo()?.connectionId
        val model = DefaultComboBoxModel<ConnectionOption>()
        val infos = projectState.getConnectionInfos()
        val selectedConnectionStillExists =
            selectedConnectionId != null && infos.any { it.connectionId == selectedConnectionId }
        if (infos.isEmpty()) {
            model.addElement(ConnectionOption.Empty)
            applicationComboBox.isEnabled = true
        } else {
            infos.forEach { info ->
                model.addElement(ConnectionOption.Connection(info, info.pid?.let(projectState::getRunContext)))
            }
            applicationComboBox.isEnabled = true
        }
        suppressApplicationSelectionEvent = true
        try {
            applicationComboBox.model = model
            restoreApplicationSelection(selectedConnectionId)
        } finally {
            suppressApplicationSelectionEvent = false
        }
        if (!selectedConnectionStillExists) {
            userSelectedApplication = false
        }
        lastSelectedConnectionId = selectedConnectionInfo()?.connectionId ?: lastSelectedConnectionId?.takeIf { id ->
            infos.any { it.connectionId == id }
        }
        refreshApplicationTooltip()
        when (viewMode) {
            ViewMode.METHOD_INVOKE -> if (::requestPanel.isInitialized) {
                requestPanel.refreshHeaderSources()
            }
            ViewMode.HTTP_CONVERT -> {
                httpRequestPanel?.refreshHeaderDisplay()
            }
        }
    }

    private fun restoreApplicationSelection(connectionId: String?) {
        if (connectionId.isNullOrBlank()) {
            if (applicationComboBox.itemCount > 0) {
                applicationComboBox.selectedIndex = 0
            }
            return
        }
        val index = (0 until applicationComboBox.itemCount)
            .firstOrNull { index ->
                (applicationComboBox.getItemAt(index) as? ConnectionOption.Connection)?.info?.connectionId == connectionId
            }
        if (index != null) {
            applicationComboBox.selectedIndex = index
        } else if (applicationComboBox.itemCount > 0) {
            applicationComboBox.selectedIndex = 0
        }
    }

    private fun refreshApplicationsLater(forceAutoDetect: Boolean = false) {
        val refresh = Runnable {
            if (project.isDisposed) {
                return@Runnable
            }
            reloadApplications()
            rebuildClassLoaderComboBox(selectedConnectionInfo())
            autoSelectApplicationLater(forceAutoDetect = forceAutoDetect, allowSingleCandidate = true)
        }
        val application = ApplicationManager.getApplication()
        if (application.isDispatchThread) {
            refresh.run()
        } else {
            application.invokeLater(refresh)
        }
    }

    private fun selectedConnectionInfo(): ProjectState.ConnectionInfo? {
        return (applicationComboBox.selectedItem as? ConnectionOption.Connection)?.info
    }

    private fun refreshClassLoaderWhenSelectedConnectionReady(connectionId: String, state: ClientConnectState) {
        if (state != ClientConnectState.CONNECTED) {
            return
        }
        val info = selectedConnectionInfo()?.takeIf { it.connectionId == connectionId } ?: return
        val comboBox = classLoaderComboBox ?: return
        ApplicationManager.getApplication().invokeLater {
            if (disposed || project.isDisposed || selectedConnectionInfo()?.connectionId != connectionId) {
                return@invokeLater
            }
            if (info.defaultClassLoader == null) {
                comboBox.refreshClassLoaderAndUseRemoteDefault()
            } else {
                comboBox.refreshClassLoaderAndUseSpecifiedDefault(info.defaultClassLoader)
            }
        }
    }

    private fun refreshApplicationTooltip() {
        applicationComboBox.toolTipText = (applicationComboBox.selectedItem as? ConnectionOption)?.tooltipText
    }

    /**
     * 连接列表变化时自动校准应用；用户已手动选择后不覆盖，刷新按钮可强制重新探测。
     */
    private fun autoSelectApplicationLater(forceAutoDetect: Boolean, allowSingleCandidate: Boolean = false) {
        if (!forceAutoDetect && userSelectedApplication) {
            return
        }
        val candidates = projectState.getConnectionInfos()
        if (candidates.isEmpty() || (candidates.size == 1 && !allowSingleCandidate)) {
            return
        }
        val version = applicationAutoSelectVersion.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val selected = findMatchingApplication(candidates)
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed || version != applicationAutoSelectVersion.get() || selected == null) {
                    return@invokeLater
                }
                if (!forceAutoDetect && userSelectedApplication) {
                    return@invokeLater
                }
                selectApplication(selected.connectionId, markUserSelection = false, forceRemoteDefault = true)
            }
        }
    }

    private fun findMatchingApplication(infos: List<ProjectState.ConnectionInfo>): MethodInvokeApplicationSelector.Candidate? {
        val candidates = infos.map { info ->
            MethodInvokeApplicationSelector.Candidate(
                connectionId = info.connectionId,
                active = info.client.isActive,
                classLoader = info.defaultClassLoader,
            )
        }
        return MethodInvokeApplicationSelector.select(
            methodDataContext.displayClassName,
            candidates
        ) { candidate, className, identity ->
            try {
                HttpClientUtils.classLoaderHasClass(project, candidate.connectionId, className, identity)
            } catch (e: Exception) {
                LOG.warn("check class in remote classloader failed, connectionId=${candidate.connectionId}", e)
                false
            }
        }
    }

    private fun selectApplication(connectionId: String, markUserSelection: Boolean, forceRemoteDefault: Boolean = false) {
        val index = (0 until applicationComboBox.itemCount)
            .firstOrNull { index ->
                (applicationComboBox.getItemAt(index) as? ConnectionOption.Connection)?.info?.connectionId == connectionId
            } ?: return
        suppressApplicationSelectionEvent = true
        try {
            applicationComboBox.selectedIndex = index
        } finally {
            suppressApplicationSelectionEvent = false
        }
        lastSelectedConnectionId = connectionId
        if (markUserSelection) {
            userSelectedApplication = true
        }
        refreshApplicationTooltip()
        rebuildClassLoaderComboBox(selectedConnectionInfo(), forceRemoteDefault)
    }

    /**
     * ClassLoader 下拉绑定当前连接的 connectionId，复用原有远端刷新和默认值存储逻辑。
     */
    private fun rebuildClassLoaderComboBox(info: ProjectState.ConnectionInfo?, forceRemoteDefault: Boolean = false) {
        classLoaderPanel.removeAll()
        val comboBox = if (info == null) {
            ClassLoaderComboBox(project, NO_CONNECTION_ID, isDefault = false).apply {
                name = CLASSLOADER_COMBO_NAME
                isEnabled = false
                addItem(applicationRequiredClassLoader())
            }
        } else {
            ClassLoaderComboBox(project, info.connectionId).apply {
                name = CLASSLOADER_COMBO_NAME
                if (info.defaultClassLoader == null) {
                    showUnselectedPrompt(unselectedClassLoader())
                } else {
                    addItem(info.defaultClassLoader)
                    selectedItem = info.defaultClassLoader
                }
                if (info.client.isActive) {
                    if (forceRemoteDefault || info.defaultClassLoader == null) {
                        refreshClassLoaderAndUseRemoteDefault()
                    } else {
                        refreshClassLoaderAndUseSpecifiedDefault(info.defaultClassLoader)
                    }
                }
            }
        }
        classLoaderComboBox = comboBox
        applyTargetComboStyle(comboBox)
        classLoaderPanel.add(comboBox, BorderLayout.CENTER)
        classLoaderPanel.revalidate()
        classLoaderPanel.repaint()
    }

    /**
     * 目标区下拉统一成编辑器工具窗口里的轻量输入框样式。
     */
    private fun applyTargetComboStyle(comboBox: JComboBox<*>) {
        comboBox.isLightWeightPopupEnabled = false
        comboBox.isOpaque = true
        comboBox.background = TARGET_FIELD_BACKGROUND
        comboBox.foreground = TARGET_TEXT_COLOR
        comboBox.border = JBUI.Borders.compound(
            LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1)),
            JBUI.Borders.empty(0, 8)
        )
        comboBox.preferredSize = Dimension(0, TARGET_FIELD_HEIGHT)
        comboBox.minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
        comboBox.maximumSize = Dimension(Int.MAX_VALUE, TARGET_FIELD_HEIGHT)
    }

    private fun applyTargetFieldStyle(field: JBTextField) {
        field.isOpaque = true
        field.background = TARGET_FIELD_BACKGROUND
        field.foreground = TARGET_TEXT_COLOR
        field.border = JBUI.Borders.compound(
            LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1)),
            JBUI.Borders.empty(0, 8)
        )
        field.preferredSize = Dimension(0, TARGET_FIELD_HEIGHT)
        field.minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
        field.maximumSize = Dimension(Int.MAX_VALUE, TARGET_FIELD_HEIGHT)
    }

    private fun applicationRequiredClassLoader(): AllClassLoaderRes.Item {
        return AllClassLoaderRes.Item().apply {
            identity = ""
            name = DebugToolsBundle.message("toolwindow.invoke.classloader.application.required")
        }
    }

    private fun unselectedClassLoader(): AllClassLoaderRes.Item {
        return AllClassLoaderRes.Item().apply {
            identity = ""
            name = DebugToolsBundle.message("toolwindow.invoke.classloader.unselected")
        }
    }

    /**
     * 请求区只复用快速调试的编辑 Tab，上方目标信息由 MethodInvokePanel 自己管理。
     */
    private fun createEditorTabs(): QuickDebugRequestPanel {
        requestPanel = object : QuickDebugRequestPanel(
            project = project,
            initialEditorText = methodDataContext.initialEditorText,
            initialParamList = methodDataContext.paramList,
            tabsName = EDITOR_TABS_NAME,
            showHeaderSources = true,
        ) {
            init {
                initAfterSubclassReady()
            }

            /**
             * 方法请求页使用顶部连接区当前选中的 ClassLoader。
             */
            override fun selectedClassLoader(): AllClassLoaderRes.Item? {
                return classLoaderComboBox?.selectedItem as? AllClassLoaderRes.Item
            }

            override fun selectedConnectionId(): String? {
                return this@MethodInvokePanel.selectedConnectionInfo()?.connectionId
            }

            override fun currentConnectionHeaderMap(): Map<String, String> {
                return this@MethodInvokePanel.selectedConnectionInfo()?.headerMap?.toMap().orEmpty()
            }

            override fun currentGlobalHeaderMap(): Map<String, String> {
                return settingState.globalHeader.toMap()
            }

            override fun syncHeader(
                action: HeaderSyncAction,
                source: HeaderDisplaySource,
                key: String,
                value: String,
            ): Boolean {
                return this@MethodInvokePanel.syncHeader(action, source, key, value)
            }

            override fun supportsStreamDisplayConfig(): Boolean {
                return methodDataContext.supportsStreamDisplayConfig
            }

            override fun supportsMethodAroundTab(): Boolean {
                return viewMode != ViewMode.HTTP_CONVERT
            }

            override fun supportsXxlJobTab(): Boolean {
                return viewMode != ViewMode.HTTP_CONVERT
            }

            override fun supportsTraceTab(): Boolean {
                return viewMode != ViewMode.HTTP_CONVERT
            }

            /**
             * 与完整快速调试面板保持一致，从方法缓存恢复请求编辑数据。
             */
            override fun initFormData() {
                restoreMethodFormData(methodDataContext)
            }
        }
        requestPanel.methodScriptComboBox.addUserSelectionListener {
            settingState.setDefaultMethodAroundName(
                selectedConnectionInfo()?.connectionId,
                requestPanel.methodScriptComboBox.selectedItem as? String,
            )
        }
        return requestPanel
    }

    private fun syncHeader(action: HeaderSyncAction, source: HeaderDisplaySource, key: String, value: String): Boolean {
        val normalizedKey = key.trim().takeIf { it.isNotEmpty() } ?: return false
        val normalizedValue = value.trim()
        return when (action) {
            HeaderSyncAction.APPLICATION -> syncHeaderToApplication(normalizedKey, normalizedValue)
            HeaderSyncAction.PROJECT -> syncHeaderToProject(source, normalizedKey, normalizedValue)
            HeaderSyncAction.DELETE -> deleteHeader(source, normalizedKey)
        }
    }

    private fun syncHeaderToApplication(key: String, value: String): Boolean {
        val info = selectedConnectionInfo() ?: return false
        val headers = linkedMapOf<String, String>().apply {
            putAll(info.headerMap)
            put(key, value)
        }
        projectState.setConnectionHeaders(info.connectionId, headers)
        return true
    }

    private fun syncHeaderToProject(source: HeaderDisplaySource, key: String, value: String): Boolean {
        settingState.putGlobalHeader(key, value)
        notifyHeaderSettingsChanged()
        if (source == HeaderDisplaySource.CONNECTION || source == HeaderDisplaySource.METHOD) {
            val info = selectedConnectionInfo() ?: return true
            val headers = linkedMapOf<String, String>().apply {
                putAll(info.headerMap)
                remove(key)
            }
            projectState.setConnectionHeaders(info.connectionId, headers)
        }
        return true
    }

    private fun deleteHeader(source: HeaderDisplaySource, key: String): Boolean {
        return when (source) {
            HeaderDisplaySource.GLOBAL -> {
                settingState.globalHeader.remove(key)
                notifyHeaderSettingsChanged()
                true
            }
            HeaderDisplaySource.CONNECTION -> {
                val info = selectedConnectionInfo() ?: return false
                val headers = linkedMapOf<String, String>().apply {
                    putAll(info.headerMap)
                    remove(key)
                }
                projectState.setConnectionHeaders(info.connectionId, headers)
                true
            }
            HeaderDisplaySource.METHOD -> false
        }
    }

    private fun refreshRequestHeadersLater() {
        ApplicationManager.getApplication().invokeLater {
            if (disposed) {
                return@invokeLater
            }
            when (viewMode) {
                ViewMode.METHOD_INVOKE -> if (::requestPanel.isInitialized) {
                    requestPanel.refreshHeaderDisplay()
                }
                ViewMode.HTTP_CONVERT -> {
                    httpRequestPanel?.refreshHeaderDisplay()
                }
            }
        }
    }

    /**
     * 按当前方法上下文重建请求编辑区，确保参数、补全和 inlay 都跟随方法切换。
     */
    private fun rebuildRequestPanel() {
        disposeRequestEditors()
        val component = when (viewMode) {
            ViewMode.METHOD_INVOKE -> createEditorTabs()
            ViewMode.HTTP_CONVERT -> HttpRequestPanel(
                project,
                currentHttpInputSnapshot ?: ControllerHttpInputSnapshot(
                    parameters = ControllerHttpParameters(),
                    input = ControllerHttpInput(),
                ),
                onInputChanged = ::refreshCurrentHttpRequest,
                currentConnectionHeaderMap = { selectedConnectionInfo()?.headerMap?.toMap().orEmpty() },
                currentGlobalHeaderMap = { settingState.globalHeader.toMap() },
                syncHeaderHandler = ::syncHeader,
            ).also {
                httpRequestPanel = it
            }
        }
        requestEditorPanel.add(component, BorderLayout.CENTER)
        requestEditorPanel.revalidate()
        requestEditorPanel.repaint()
    }

    /**
     * 统一释放当前请求编辑区，避免 HTTP 转换页的编辑器监听器挂在根 Disposer 下残留。
     */
    private fun disposeRequestEditors() {
        if (::requestPanel.isInitialized && requestPanel.parent != null) {
            requestEditorPanel.remove(requestPanel)
            Disposer.dispose(requestPanel)
        }
        httpRequestPanel?.let {
            requestEditorPanel.remove(it)
            Disposer.dispose(it)
            httpRequestPanel = null
        }
        requestEditorPanel.removeAll()
    }

    private fun createResponsePanel(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.emptyTop(8)
            responseContentPanel.name = RESPONSE_CONTENT_NAME
            responseContentPanel.add(createResponsePlaceholder(), BorderLayout.CENTER)
            add(responseContentPanel, BorderLayout.CENTER)
        }
    }

    /**
     * 请求尚未返回时展示轻量占位，响应到达后整体替换为 ResponsePanel 的结果区。
     */
    private fun createResponsePlaceholder(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            name = RESPONSE_PLACEHOLDER_NAME
            isOpaque = true
            border = JBUI.Borders.empty(7, 10)
            add(JLabel(DebugToolsBundle.message("toolwindow.invoke.response.waiting")).apply {
                foreground = JBColor.GRAY
                alignmentX = LEFT_ALIGNMENT
            }, BorderLayout.NORTH)
        }
    }

    private fun convertCurrentRequestToHttp() {
        buildCurrentMethodHttpRequest { request, paramText, httpSnapshot, httpConfig ->
            showHttpConvertView(request, paramText, httpSnapshot, httpConfig)
        }
    }

    /**
     * 复用方法转 HTTP 的完整配置解析链路，供切换视图和直接复制 cURL 使用。
     */
    private fun buildCurrentMethodHttpRequest(
        onBuilt: (ControllerHttpRequest, String, ControllerHttpInputSnapshot, SpringBootHttpConfig) -> Unit,
    ) {
        val formData = requestPanel.getFormDataOrNotify() ?: return
        val paramText = formData.paramText.takeIf { it.isNotBlank() } ?: methodDataContext.initialEditorText
        val methodHeaders = formData.itemHeaderMap.toMap()
        val headerSources = currentHttpHeaderSources()
        val connectionId = selectedConnectionInfo()?.connectionId
        val defaultPort = httpTargetPanel.portText()
        val defaultContextPath = httpTargetPanel.contextPathText()
        val scheme = httpTargetPanel.schemeText()
        val host = httpTargetPanel.hostText()
        ApplicationManager.getApplication().executeOnPooledThread {
            val httpSnapshot = DebugToolsReadAction.compute {
                val parameters = ControllerHttpParameterResolver.resolve(methodDataContext.psiMethod)
                val parameterInput = ControllerHttpParameterResolver.inputFromDebugToolsParamJson(parameters, paramText)
                ControllerHttpInputSnapshot(
                    parameters = parameters,
                    input = parameterInput.copy(
                        headers = mergeMethodHttpHeaders(methodHeaders, parameterInput.headers),
                    ),
                )
            }
            val localHttpConfig = SpringBootHttpConfigResolver.resolve(methodDataContext.psiMethod)
            val httpConfig = SpringBootHttpConfigResolver.merge(
                localHttpConfig,
                resolveRuntimeSpringHttpConfig(connectionId),
            )
            val port = httpConfig.port?.toString() ?: defaultPort
            val contextPath = httpConfig.contextPath ?: defaultContextPath
            val request = DebugToolsReadAction.compute {
                ControllerHttpRequestBuilder.build(
                    methodDataContext.psiMethod,
                    httpSnapshot.input,
                    scheme,
                    host,
                    port,
                    contextPath,
                    connectionHeaders = headerSources.connectionHeaders,
                    globalHeaders = headerSources.globalHeaders,
                )
            } ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed) {
                    return@invokeLater
                }
                onBuilt(request, paramText, httpSnapshot.copy(method = request.method), httpConfig)
            }
        }
    }

    /**
     * HTTP 页可能仍有单元格处于编辑状态，点击复制时重新构建请求，避免复制旧预览。
     */
    private fun copyCurrentHttpRequestAsCurl() {
        val httpInput = currentHttpInput(stopTableEditing = true)
        val scheme = httpTargetPanel.schemeText()
        val host = httpTargetPanel.hostText()
        val port = httpTargetPanel.portText()
        val contextPath = httpTargetPanel.contextPathText()
        val headerSources = currentHttpHeaderSources()
        ApplicationManager.getApplication().executeOnPooledThread {
            val request = DebugToolsReadAction.compute {
                ControllerHttpRequestBuilder.build(
                    methodDataContext.psiMethod,
                    httpInput,
                    scheme,
                    host,
                    port,
                    contextPath,
                    connectionHeaders = headerSources.connectionHeaders,
                    globalHeaders = headerSources.globalHeaders,
                )
            } ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater {
                if (!disposed && !project.isDisposed) {
                    copyCurlToClipboard(request)
                }
            }
        }
    }

    private fun copyCurlToClipboard(request: ControllerHttpRequest) {
        val curl = ControllerHttpCurlBuilder.build(request)
        CopyPasteManager.getInstance().setContents(StringSelection(curl))
        DebugToolsNotifierUtil.notifyInfo(
            project,
            DebugToolsBundle.message("toolwindow.invoke.action.copy.curl.success"),
        )
    }

    private fun resolveRuntimeSpringHttpConfig(connectionId: String?): SpringBootHttpConfig {
        if (connectionId.isNullOrBlank()) {
            return SpringBootHttpConfig.EMPTY
        }
        val values = runCatching {
            HttpClientUtils.springConfig(project, connectionId, SPRING_HTTP_CONFIG_KEYS)
        }.getOrNull() ?: return SpringBootHttpConfig.EMPTY
        return SpringBootHttpConfig(
            port = values[SERVER_PORT_CONFIG_KEY]?.toString()?.toIntOrNull()?.takeIf { it in 1..65535 },
            contextPath = values[SERVER_CONTEXT_PATH_CONFIG_KEY]?.toString(),
        )
    }

    private fun showHttpConvertView(
        request: ControllerHttpRequest,
        paramText: String,
        httpSnapshot: ControllerHttpInputSnapshot,
        httpConfig: SpringBootHttpConfig,
    ) {
        currentHttpRequest = request
        currentHttpPreviewParamText = paramText
        currentHttpInputSnapshot = httpSnapshot
        viewMode = ViewMode.HTTP_CONVERT
        rebuildTargetPanel()
        rebuildRequestPanel()
        applyHttpConfig(httpConfig)
        httpTargetPanel.refreshUrl(request)
        resetResponsePlaceholder()
    }

    private fun applyHttpConfig(config: SpringBootHttpConfig) {
        httpTargetPanel.applyConfig(config.port, config.contextPath)
    }

    private fun refreshCurrentHttpRequest() {
        if (viewMode != ViewMode.HTTP_CONVERT || currentHttpRequest == null) {
            return
        }
        val token = httpPreviewVersion.incrementAndGet()
        val httpInput = currentHttpInput(stopTableEditing = false)
        val scheme = httpTargetPanel.schemeText()
        val host = httpTargetPanel.hostText()
        val port = httpTargetPanel.portText()
        val contextPath = httpTargetPanel.contextPathText()
        val headerSources = currentHttpHeaderSources()
        ApplicationManager.getApplication().executeOnPooledThread {
            val request = DebugToolsReadAction.compute {
                ControllerHttpRequestBuilder.build(
                    methodDataContext.psiMethod,
                    httpInput,
                    scheme,
                    host,
                    port,
                    contextPath,
                    connectionHeaders = headerSources.connectionHeaders,
                    globalHeaders = headerSources.globalHeaders,
                )
            } ?: return@executeOnPooledThread
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed || viewMode != ViewMode.HTTP_CONVERT ||
                    token != httpPreviewVersion.get()
                ) {
                    return@invokeLater
                }
                currentHttpRequest = request
                httpTargetPanel.refreshUrl(request)
            }
        }
    }

    private fun currentHttpInput(stopTableEditing: Boolean = true): ControllerHttpInput {
        return httpRequestPanel?.input(stopTableEditing) ?: ControllerHttpInput()
    }

    /**
     * Header 标签页是方法级显式输入，和参数中的 @RequestHeader 冲突时优先使用标签页当前值。
     */
    private fun mergeMethodHttpHeaders(
        methodHeaders: Map<String, String>,
        parameterHeaders: Map<String, String>,
    ): Map<String, String> {
        val merged = linkedMapOf<String, String>()
        methodHeaders.forEach { (key, value) ->
            if (key.isNotBlank()) {
                merged[key] = value
            }
        }
        parameterHeaders.forEach { (key, value) ->
            if (key.isNotBlank() && merged.keys.none { it.equals(key, ignoreCase = true) }) {
                merged[key] = value
            }
        }
        return merged
    }

    /**
     * HTTP 预览和发送共用同一份 Header 来源快照，避免后台构建时读 Swing 状态或可变全局 Map。
     */
    private fun currentHttpHeaderSources(): HttpHeaderSources {
        return HttpHeaderSources(
            connectionHeaders = selectedConnectionInfo()?.headerMap?.toMap().orEmpty(),
            globalHeaders = settingState.globalHeader.toMap(),
        )
    }

    private fun showHttpResponse(request: ControllerHttpRequest, response: ControllerHttpResponse) {
        clearCurrentRunResult()
        disposeCurrentResponse()
        applyResultResponseProportionIfNeeded()
        responseContentPanel.removeAll()
        responseContentPanel.add(createHttpResponsePanel(request, response), BorderLayout.CENTER)
        responseContentPanel.revalidate()
        responseContentPanel.repaint()
    }

    private fun restoreMethodInvokeView() {
        viewMode = ViewMode.METHOD_INVOKE
        httpPreviewVersion.incrementAndGet()
        currentHttpRequest = null
        currentHttpPreviewParamText = null
        currentHttpInputSnapshot = null
        rebuildTargetPanel()
        rebuildRequestPanel()
        resetResponsePlaceholder()
    }

    private fun createHttpResponsePanel(request: ControllerHttpRequest, response: ControllerHttpResponse): JComponent {
        return HttpResponsePanel(project, request, response)
    }

    /**
     * 新请求开始时先移除旧结果组件，避免已释放的 Console/Editor 在等待响应期间继续参与重绘。
     */
    private fun resetResponsePlaceholder() {
        responseContentPanel.removeAll()
        responseContentPanel.add(createResponsePlaceholder(), BorderLayout.CENTER)
        responseContentPanel.revalidate()
        responseContentPanel.repaint()
    }

    /**
     * 将 socket 响应嵌入当前调用页，只复用 ResponsePanel 的结果区。
     */
    fun showResponse(packet: RunTargetMethodResponsePacket, connectionId: String) {
        showResponse(packet, connectionId, packet.identity)
    }

    fun showResponse(packet: RunTargetMethodResponsePacket, connectionId: String, recordIdentity: String?) {
        if (disposed || project.isDisposed) {
            return
        }
        setRequestRunning(false)
        AppExecutorUtil.getAppExecutorService().execute {
            InvokeRecordStorageService.getInstance(project).updateResponse(packet.identity, packet)
        }
        clearCurrentRunResult()
        disposeCurrentResponse()
        val resultPanel = ResponsePanel.createResultPanel(project, packet, connectionId) { type, text ->
            recordViewedResult(recordIdentity, type, text)
        }
        currentResponseDisposable = resultPanel as? Disposable
        recordCurrentRunResult(packet, connectionId)
        applyResultResponseProportionIfNeeded()
        responseContentPanel.removeAll()
        responseContentPanel.add(resultPanel, BorderLayout.CENTER)
        responseContentPanel.revalidate()
        responseContentPanel.repaint()
    }

    fun showStreamingResponseEvent(event: StreamingInvokeResponseEvent) {
        val streamDisplayConfig = if (::requestPanel.isInitialized) {
            requestPanel.getStreamDisplayConfig()
        } else {
            StreamDisplayConfig()
        }
        showStreamingResponseEvent(event, "streaming", null, streamDisplayConfig)
    }

    /**
     * 将 Flux/ServerSentEvent 的分段响应追加到当前调用页，首次事件到达时创建流式结果面板。
     */
    fun showStreamingResponseEvent(
        event: StreamingInvokeResponseEvent,
        identity: String,
        connectionId: String?,
        streamDisplayConfig: StreamDisplayConfig = StreamDisplayConfig(),
    ) {
        if (disposed || project.isDisposed) {
            return
        }
        val streamingPanel = currentStreamingResponsePanel
            ?: createStreamingResponsePanel(identity, connectionId, streamDisplayConfig)
        streamingPanel.appendEvent(event)
        if (event.kind != StreamingInvokeResponseEvent.Kind.NEXT) {
            setRequestRunning(false)
        }
    }

    override fun dispose() {
        disposed = true
        setRequestRunning(false)
        cancelCurrentStreamingResponse()
        clearAllRunResults()
        disposeCurrentResponse()
        disposeRequestEditors()
        project.getServiceIfCreated(MethodInvokeResponseService::class.java)?.unregisterPanel(this)
    }

    private fun createStreamingResponsePanel(
        identity: String,
        connectionId: String?,
        streamDisplayConfig: StreamDisplayConfig,
    ): StreamingInvokeResponsePanel {
        clearCurrentRunResult()
        disposeCurrentResponse()
        val panel = StreamingInvokeResponsePanel(project, identity, streamDisplayConfig) {
            if (!connectionId.isNullOrBlank()) {
                SocketSendUtils.sendAsync(project, connectionId, CancelRunTargetMethodStreamRequestPacket(identity))
            }
            setRequestRunning(false)
        }
        currentStreamingResponsePanel = panel
        currentResponseDisposable = panel
        applyResultResponseProportionIfNeeded()
        responseContentPanel.removeAll()
        responseContentPanel.add(panel, BorderLayout.CENTER)
        responseContentPanel.revalidate()
        responseContentPanel.repaint()
        return panel
    }

    /**
     * 首次响应自动把结果区提上来；用户拖过分割线后，后续请求尊重当前比例。
     */
    private fun applyResultResponseProportionIfNeeded() {
        if (responseDividerAdjustedByUser) {
            return
        }
        applyingResponseDividerProportion = true
        try {
            requestResponseSplitter.proportion = RESULT_RESPONSE_PROPORTION
        } finally {
            applyingResponseDividerProportion = false
        }
    }

    /**
     * 记录本次成功响应的远端结果偏移，后续替换结果或关闭页签时清理。
     */
    private fun recordCurrentRunResult(packet: RunTargetMethodResponsePacket, connectionId: String) {
        if (!packet.isSuccess) {
            return
        }
        val runResult = RunResultCleanup(connectionId, packet.offsetPath, packet.traceOffsetPath)
        runResultsToClear.add(runResult)
        currentRunResult = runResult
    }

    private fun recordViewedResult(recordIdentity: String?, type: PrintResultType, text: String) {
        if (recordIdentity.isNullOrBlank()) {
            return
        }
        AppExecutorUtil.getAppExecutorService().execute {
            val storage = InvokeRecordStorageService.getInstance(project)
            when (type) {
                PrintResultType.TOSTRING -> storage.updateViewedToString(recordIdentity, text)
                PrintResultType.JSON -> storage.updateViewedJson(recordIdentity, text)
                else -> Unit
            }
        }
    }

    /**
     * 清理当前展示结果对应的远端缓存，失败由 SocketSendUtils 静默忽略。
     */
    private fun clearCurrentRunResult() {
        currentRunResult?.let(::clearRunResult)
        currentRunResult = null
    }

    /**
     * 页签销毁时兜底清理所有还没清过的成功响应结果。
     */
    private fun clearAllRunResults() {
        runResultsToClear.toList().forEach(::clearRunResult)
        currentRunResult = null
    }

    private fun clearRunResult(runResult: RunResultCleanup) {
        if (runResultsToClear.remove(runResult)) {
            SocketSendUtils.clearRunResult(
                project,
                runResult.connectionId,
                runResult.offsetPath,
                runResult.traceOffsetPath,
            )
        }
    }

    /**
     * 替换响应区或关闭页签时释放上一份结果组件中的编辑器资源。
     */
    private fun disposeCurrentResponse() {
        currentResponseDisposable?.let { disposable ->
            Disposer.dispose(disposable)
        }
        currentResponseDisposable = null
        currentStreamingResponsePanel = null
    }

    /**
     * 主动终止仍在推送的流式响应，防止新调用或关闭页签后 agent 继续占用业务服务资源。
     */
    private fun cancelCurrentStreamingResponse() {
        currentStreamingResponsePanel?.cancelStreaming()
    }

    private sealed class ConnectionOption {
        abstract val displayText: String
        abstract val tooltipText: String?

        data object Empty : ConnectionOption() {
            override val displayText: String
                get() = DebugToolsBundle.message("toolwindow.invoke.application.empty")
            override val tooltipText: String?
                get() = null
        }

        data class Connection(
            val info: ProjectState.ConnectionInfo,
            val runContext: ProjectState.RunContext?,
        ) : ConnectionOption() {
            override val displayText: String
                get() {
                    return "${compactTitle()} · ${sourceText()}"
                }

            override val tooltipText: String
                get() = applicationTooltipText()

            /**
             * 有备注优先展示备注；没有备注时展示应用类名末段，避免下拉框被长包名撑满。
             */
            private fun compactTitle(): String {
                val remark = info.remark?.takeIf { it.isNotBlank() }
                return remark ?: info.applicationName.substringAfterLast('.')
            }

            private fun sourceText(): String {
                return DebugToolsBundle.message(
                    if (info.source == ProjectState.ConnectionSource.LOCAL) {
                        "toolwindow.connection.source.local"
                    } else {
                        "toolwindow.connection.source.remote"
                    }
                )
            }

            /**
             * 应用下拉框 tooltip 和连接管理页标题保持一致，展示完整运行上下文。
             */
            private fun applicationTooltipText(): String {
                val rows = mutableListOf(info.applicationName)
                val moduleName = runContext?.configurationModuleName ?: runContext?.mainClassModuleName
                moduleName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    rows.add("${DebugToolsBundle.message("attach.server.module")} $it")
                }
                runContext?.projectName?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    rows.add("${DebugToolsBundle.message("attach.server.project")} $it")
                }
                return rows.joinToString(separator = "<br>", prefix = "<html>", postfix = "</html>") { escapeHtml(it) }
            }

            private fun escapeHtml(value: String): String {
                return value
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
            }
        }
    }

    private data class RunResultCleanup(
        val connectionId: String,
        val offsetPath: String?,
        val traceOffsetPath: String?,
    )

    private data class HttpHeaderSources(
        val connectionHeaders: Map<String, String>,
        val globalHeaders: Map<String, String>,
    )

    private enum class ViewMode {
        METHOD_INVOKE,
        HTTP_CONVERT,
    }

    companion object {
        private val LOG = Logger.getInstance(MethodInvokePanel::class.java)

        /**
         * 复用 IntelliJ PSI 方法基础图标，但不带可见性叠加图标，避免 Tab 标题出现两枚图标。
         */
        fun methodIcon(methodDataContext: MethodDataContext): Icon? {
            return DebugToolsReadAction.compute {
                methodDataContext.psiMethod.getIcon(0)
            }
        }

        const val NO_CONNECTION_ID = "__debug_tools_method_invoke_no_connection__"
        const val METHOD_INVOKE_PANEL_NAME = "method-invoke-panel"
        const val PAGE_TOOLBAR_NAME = "method-page-toolbar"
        const val PAGE_ACTION_CLASSES_PROPERTY = "method-page-action-classes"
        const val PAGE_ACTION_OBJECTS_PROPERTY = "method-page-action-objects"
        const val PAGE_TOOLBAR_PLACE = "toolbar@DebugToolsMethodInvoke"
        const val HTTP_SWITCH_TOOLBAR_PLACE = "toolbar@DebugToolsMethodInvokeHttpSwitch"
        const val HTTP_SWITCH_ACTION_PROPERTY = "method-http-switch-action"
        const val REQUEST_RESPONSE_SPLITTER_NAME = "method-request-response-splitter"
        const val TARGET_CONTROLS_NAME = "method-target-controls"
        const val SIGNATURE_ROW_NAME = "method-signature-row"
        const val APPLICATION_COMBO_NAME = "method-application-combo"
        const val CLASSLOADER_COMBO_NAME = "method-classloader-combo"
        const val METHOD_SIGNATURE_FIELD_NAME = "method-signature-field"
        const val RUN_BUTTON_NAME = "method-run-button"
        const val CONVERT_HTTP_BUTTON_NAME = "method-convert-http-button"
        const val HTTP_TARGET_CONTROLS_NAME = HttpTargetPanel.HTTP_TARGET_CONTROLS_NAME
        const val HTTP_PORT_FIELD_NAME = HttpTargetPanel.HTTP_PORT_FIELD_NAME
        const val HTTP_CONTEXT_PATH_FIELD_NAME = HttpTargetPanel.HTTP_CONTEXT_PATH_FIELD_NAME
        const val HTTP_URL_ROW_NAME = HttpTargetPanel.HTTP_URL_ROW_NAME
        const val HTTP_URL_FIELD_NAME = HttpTargetPanel.HTTP_URL_FIELD_NAME
        const val HTTP_BACK_BUTTON_NAME = "method-http-back-button"
        const val HTTP_REQUEST_PREVIEW_NAME = "method-http-request-preview"
        const val HTTP_RESPONSE_TEXT_NAME = HttpResponsePanel.HTTP_RESPONSE_TEXT_NAME
        const val HTTP_RESPONSE_SUMMARY_NAME = HttpResponsePanel.HTTP_RESPONSE_SUMMARY_NAME
        const val HTTP_RESPONSE_TABS_NAME = HttpResponsePanel.HTTP_RESPONSE_TABS_NAME
        const val HTTP_RESPONSE_STATUS_NAME = HttpResponsePanel.HTTP_RESPONSE_STATUS_NAME
        const val HTTP_RESPONSE_DURATION_NAME = HttpResponsePanel.HTTP_RESPONSE_DURATION_NAME
        const val HTTP_RESPONSE_TIME_NAME = HttpResponsePanel.HTTP_RESPONSE_TIME_NAME
        const val HTTP_RESPONSE_SIZE_NAME = HttpResponsePanel.HTTP_RESPONSE_SIZE_NAME
        const val HTTP_RESPONSE_BODY_TEXT_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_TEXT_NAME
        const val HTTP_RESPONSE_BODY_VIEWER_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_VIEWER_NAME
        const val HTTP_RESPONSE_BODY_PRETTY_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_PRETTY_NAME
        const val HTTP_RESPONSE_BODY_RAW_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_RAW_NAME
        const val HTTP_RESPONSE_BODY_FORMAT_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_FORMAT_NAME
        const val HTTP_RESPONSE_BODY_JSON_EDITOR_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_JSON_EDITOR_NAME
        const val HTTP_RESPONSE_BODY_TEXT_EDITOR_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_TEXT_EDITOR_NAME
        const val HTTP_RESPONSE_BODY_XML_EDITOR_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_XML_EDITOR_NAME
        const val HTTP_RESPONSE_BODY_HTML_PREVIEW_NAME = HttpResponsePanel.HTTP_RESPONSE_BODY_HTML_PREVIEW_NAME
        const val HTTP_RESPONSE_HEADER_TEXT_NAME = HttpResponsePanel.HTTP_RESPONSE_HEADER_TEXT_NAME
        const val HTTP_ACTUAL_REQUEST_TEXT_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_TEXT_NAME
        const val HTTP_RESPONSE_HEADER_TABLE_NAME = HttpResponsePanel.HTTP_RESPONSE_HEADER_TABLE_NAME
        const val HTTP_ACTUAL_REQUEST_PANEL_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_PANEL_NAME
        const val HTTP_ACTUAL_REQUEST_URL_METHOD_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_URL_METHOD_NAME
        const val HTTP_ACTUAL_REQUEST_URL_TEXT_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_URL_TEXT_NAME
        const val HTTP_ACTUAL_REQUEST_HEADER_TABLE_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_HEADER_TABLE_NAME
        const val HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME
        const val HTTP_ACTUAL_REQUEST_BODY_TABLE_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_BODY_TABLE_NAME
        const val HTTP_ACTUAL_REQUEST_BODY_CONTENT_TYPE_NAME = HttpResponsePanel.HTTP_ACTUAL_REQUEST_BODY_CONTENT_TYPE_NAME
        const val EDITOR_TABS_NAME = "method-request-editor-tabs"
        const val RESPONSE_CONTENT_NAME = "method-response-content"
        const val RESPONSE_PLACEHOLDER_NAME = "method-response-placeholder"
        const val WAITING_RESPONSE_PROPORTION = 1.0f
        const val RESULT_RESPONSE_PROPORTION = 0.38f
        const val RUN_BUTTON_SIZE = 36
        const val TARGET_ACTION_COLUMN_WIDTH = RUN_BUTTON_SIZE
        const val TARGET_FIELD_HEIGHT = 28
        const val HTTP_SCHEME_COMBO_NAME = HttpTargetPanel.HTTP_SCHEME_COMBO_NAME
        const val HTTP_HOST_FIELD_NAME = HttpTargetPanel.HTTP_HOST_FIELD_NAME
        const val HTTP_PORT_FIELD_MIN_VISIBLE_WIDTH = HttpTargetPanel.HTTP_PORT_FIELD_MIN_VISIBLE_WIDTH
        const val HTTP_PORT_FIELD_WIDTH = HttpTargetPanel.HTTP_PORT_FIELD_WIDTH
        const val HTTP_SWITCH_BUTTON_SIZE = 28
        private const val RUN_ICON_SCALE = 1.4f
        private const val SERVER_PORT_CONFIG_KEY = "server.port"
        private const val SERVER_CONTEXT_PATH_CONFIG_KEY = "server.servlet.context-path"
        private val SPRING_HTTP_CONFIG_KEYS = arrayOf(SERVER_PORT_CONFIG_KEY, SERVER_CONTEXT_PATH_CONFIG_KEY)
        val TARGET_BACKGROUND_COLOR: JBColor = JBColor(0xF4F5F7, 0x1F2023)
        val TARGET_FIELD_BACKGROUND: JBColor = JBColor(0xFFFFFF, 0x2A2D33)
        val TARGET_BORDER_COLOR: JBColor = JBColor(0xE2E6ED, 0x383D45)
        val TARGET_TEXT_COLOR: JBColor = HttpResponsePanel.TARGET_TEXT_COLOR
        val HTTP_RESPONSE_SUCCESS_COLOR: JBColor = HttpResponsePanel.HTTP_RESPONSE_SUCCESS_COLOR
        val HTTP_RESPONSE_WARNING_COLOR: JBColor = HttpResponsePanel.HTTP_RESPONSE_WARNING_COLOR
        val HTTP_INFO_ROW_BACKGROUND: JBColor = HttpResponsePanel.HTTP_INFO_ROW_BACKGROUND
        val HTTP_TABLE_SEPARATOR_COLOR: JBColor = JBColor(0xE6E8EC, 0x3B3F46)
        val HTTP_TABLE_LIGHT_SEPARATOR_COLOR: JBColor = HttpResponsePanel.HTTP_TABLE_LIGHT_SEPARATOR_COLOR
        const val REQUEST_RUNNING_TIMEOUT_MS = 60_000
        private fun createRequestRunningIcons(): Array<Icon> {
            return arrayOf(
                AllIcons.Process.Step_1,
                AllIcons.Process.Step_2,
                AllIcons.Process.Step_3,
                AllIcons.Process.Step_4,
                AllIcons.Process.Step_5,
                AllIcons.Process.Step_6,
                AllIcons.Process.Step_7,
                AllIcons.Process.Step_8,
            ).map(::scaleRunIcon).toTypedArray()
        }

        private fun scaleRunIcon(icon: Icon): Icon {
            return IconUtil.scale(icon, null, RUN_ICON_SCALE)
        }
    }
}
