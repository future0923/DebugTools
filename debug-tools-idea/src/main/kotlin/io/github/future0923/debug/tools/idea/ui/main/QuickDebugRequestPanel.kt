package io.github.future0923.debug.tools.idea.ui.main

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.PsiParameterList
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.hutool.json.JSONConfig
import io.github.future0923.debug.tools.base.hutool.json.JSONException
import io.github.future0923.debug.tools.base.hutool.json.JSONObject
import io.github.future0923.debug.tools.base.hutool.json.JSONTokener
import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.listener.data.MulticasterEventPublisher
import io.github.future0923.debug.tools.idea.listener.data.impl.ConvertDataListener
import io.github.future0923.debug.tools.idea.listener.data.impl.PrettyDataListener
import io.github.future0923.debug.tools.idea.listener.data.impl.SimpleDataListener
import io.github.future0923.debug.tools.idea.model.ParamCache
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.ui.combobox.MethodScriptComboBox
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor
import io.github.future0923.debug.tools.idea.ui.tab.TabTitleComponent
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplayRows
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplaySource
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderSyncAction
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTableMode
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTablePanel
import io.github.future0923.debug.tools.idea.ui.table.listener.TableDataChangeAdapter
import io.github.future0923.debug.tools.idea.ui.tool.MainToolBar
import io.github.future0923.debug.tools.idea.utils.DebugToolsNotifierUtil
import java.awt.BorderLayout
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.UIManager

/**
 * 快速调试请求编辑区，只包含 Param/Header/Script/XxlJob/Trace 这组可复用 Tab。
 *
 * 完整快速调试面板和新版方法请求页都复用它，避免把连接、类名、方法名等外层目标信息绑死在一起。
 */
abstract class QuickDebugRequestPanel(
    protected val project: Project,
    initialEditorText: String?,
    initialParamList: PsiParameterList? = null,
    private val tabsName: String? = null,
    private val showHeaderSources: Boolean = false,
) : JBPanel<QuickDebugRequestPanel>(BorderLayout()), QuickDebugForm, Disposable {

    companion object {
        const val TAB_BODY = 0
        const val TAB_HEADER = 1
        const val TAB_METHOD_AROUND = 2
        const val TAB_XXL = 3
        const val TAB_TRACE = 4
        const val TAB_STREAM = 5

        const val STREAM_CONFIG_PANEL_NAME = "quick-debug-stream-config-panel"
        const val STREAM_DEFAULT_VIEW_COMBO_NAME = "quick-debug-stream-default-view"
        const val STREAM_AGGREGATE_PATH_FIELD_NAME = "quick-debug-stream-aggregate-path"
    }

    protected lateinit var tabbedPane: JBTabbedPane

    protected lateinit var paramTab: TabTitleComponent
    protected lateinit var xxlTab: TabTitleComponent
    protected lateinit var methodAroundTab: TabTitleComponent
    protected lateinit var traceTab: TabTitleComponent
    protected lateinit var headerTab: TabTitleComponent
    protected var streamTab: TabTitleComponent? = null

    val methodScriptComboBox = MethodScriptComboBox(project, 370)

    val traceMethodPanel = TraceMethodPanel(false) { marked ->
        if (::traceTab.isInitialized) {
            traceTab.setMarked(marked)
        }
    }

    val xxlJobParamField = JBTextArea().apply {
        lineWrap = true
        wrapStyleWord = true
        rows = 5
        border = JBUI.Borders.compound(
            UIManager.getBorder("TextField.border"),
            JBUI.Borders.empty(6, 8)
        )
    }

    val headerTablePanel = HeaderTablePanel(
        project,
        mode = if (showHeaderSources) HeaderTableMode.METHOD_LAYERED else HeaderTableMode.PROJECT_SETTINGS,
        syncHeaderHandler = ::syncHeader,
    ).apply { showWebContextOption() }
    private val streamDefaultViewComboBox = ComboBox(StreamDefaultView.entries.toTypedArray()).apply {
        name = STREAM_DEFAULT_VIEW_COMBO_NAME
        renderer = textListCellRenderer { view ->
            view?.let { DebugToolsBundle.message(it.bundleKey) }.orEmpty()
        }
    }
    private val streamAggregatePathField = StreamAggregatePathField(project)

    protected val toolBar: MainToolBar
    val editor: MainJsonEditor
    private var inlayHintsVisible: Boolean

    init {
        border = JBUI.Borders.empty()

        val publisher = MulticasterEventPublisher()
        val globalSettingState = DebugToolsGlobalSettingState.getInstance()
        inlayHintsVisible = globalSettingState.parameterCommentInlayVisible
        toolBar = MainToolBar(publisher, project)
        editor = MainJsonEditor(
            initialEditorText,
            initialParamList,
            project,
            inlayHintsVisible,
        )
        toolBar.addInlayHintsToggle(
            consumer = { visible ->
                inlayHintsVisible = visible
                editor.setInlayHintsVisible(visible)
            },
            defaultSelected = inlayHintsVisible,
        )

        publisher.addListener(SimpleDataListener(editor))
        publisher.addListener(PrettyDataListener(editor))
        publisher.addListener(ConvertDataListener(project, editor))

        buildRequestUi()
        initListeners()
    }

    /**
     * 子类构造完成后再回填缓存数据，避免基类 init 阶段调用子类未初始化成员。
     */
    protected open fun initAfterSubclassReady() {
        initFormData()
        refreshTabMarks()
    }

    /** 参数必须是一个完整的 JSON 对象，不能静默丢弃右括号后的内容。 */
    private fun readParameterJson(): String {
        val config = JSONConfig.create()
        val tokens = JSONTokener(editor.text, config)
        val params = try {
            JSONObject(tokens, config)
        } catch (_: NumberFormatException) {
            // JSONTokener 解码非法 Unicode 转义时直接抛出 NumberFormatException。
            throw tokens.syntaxError("Invalid Unicode escape")
        }
        if (tokens.nextClean() != '\u0000') {
            throw tokens.syntaxError("Unexpected text after JSON object")
        }
        return DebugToolsJsonUtils.toJsonStr(params)
    }

    /** 运行、保存和转换请求共用同一份校验后的表单快照。 */
    internal fun getFormDataOrNotify(): QuickDebugFormData? {
        val paramText = try {
            readParameterJson()
        } catch (e: JSONException) {
            tabbedPane.selectedIndex = TAB_BODY
            editor.requestFocusInWindow()
            DebugToolsNotifierUtil.notifyError(
                project,
                DebugToolsBundle.message("toolwindow.invoke.request.invalid.json", StringUtil.escapeXmlEntities(e.message.orEmpty())),
            )
            return null
        }
        return collectFormData(paramText)
    }

    override fun getFormData(): QuickDebugFormData = collectFormData(readParameterJson())

    private fun collectFormData(paramText: String): QuickDebugFormData {
        val traceData = traceMethodPanel.getData()
        return QuickDebugFormData(
            itemHeaderMap = headerTablePanel.getHeaderMap(DataType.SELECTED),
            classLoader = selectedClassLoader(),
            paramText = paramText,
            xxlJobParam = xxlJobParamField.text,
            traceMethodDTO = TraceMethodDTO().apply {
                traceMethod = traceData.traceMethod
                traceMaxDepth = traceData.traceMaxDepth
                traceMyBatis = traceData.traceMyBatis
                traceSQL = traceData.traceSQL
                traceSkipStartGetSetCheckBox = traceData.traceSkipStartGetSetCheckBox
                traceBusinessPackageRegexp = traceData.traceBusinessPackageRegexp
                traceIgnorePackageRegexp = traceData.traceIgnorePackageRegexp
            },
            methodAroundName = methodScriptComboBox.selectedItem as? String ?: "",
            streamDisplayConfig = getStreamDisplayConfig(),
            initializeWebContext = headerTablePanel.initializeWebContext,
        )
    }

    /**
     * 外层面板按自己的连接区提供 ClassLoader；纯请求编辑区默认没有 ClassLoader。
     */
    protected open fun selectedClassLoader(): AllClassLoaderRes.Item? = null

    /**
     * 外层连接上下文，用于恢复当前应用连接自己的默认 Method Around。
     */
    protected open fun selectedConnectionId(): String? = null

    /**
     * 只有响应式返回值的方法才需要展示流式结果偏好配置。
     */
    protected open fun supportsStreamDisplayConfig(): Boolean = false

    /**
     * 子类按运行模式裁剪请求区 Tab，避免展示当前模式不会消费的配置。
     */
    protected open fun supportsMethodAroundTab(): Boolean = true

    protected open fun supportsXxlJobTab(): Boolean = true

    protected open fun supportsTraceTab(): Boolean = true

    protected fun buildRequestUi() {
        add(createMainTabs(), BorderLayout.CENTER)
    }

    protected open fun initListeners() {
        xxlJobParamField.document.addDocumentListener(object : javax.swing.event.DocumentListener {
            override fun insertUpdate(e: javax.swing.event.DocumentEvent) {
                xxlTab.setMarked(!xxlJobParamField.text.isNullOrBlank())
            }

            override fun removeUpdate(e: javax.swing.event.DocumentEvent) {
                xxlTab.setMarked(!xxlJobParamField.text.isNullOrBlank())
            }

            override fun changedUpdate(e: javax.swing.event.DocumentEvent) {
                xxlTab.setMarked(!xxlJobParamField.text.isNullOrBlank())
            }
        })

        methodScriptComboBox.addActionListener {
            methodAroundTab.setMarked(methodScriptComboBox.hasEffectiveSelection())
        }

        headerTablePanel.addDataChangeListener(object : TableDataChangeAdapter() {
            override fun onInsert(row: Int, column: Int) = refreshHeaderCount(refreshSources = false)
            override fun onDelete(row: Int, column: Int) = refreshHeaderCount(refreshSources = false)
            override fun onUpdate(row: Int, column: Int) = refreshHeaderCount(refreshSources = false)
        })
    }

    protected fun createMainTabs(): JComponent {
        tabbedPane = JBTabbedPane().apply {
            name = tabsName
            isOpaque = true
            addTab("", createBodyTab())
            addTab("", headerTablePanel)
            if (supportsMethodAroundTab()) {
                addTab("", createMethodAroundTab())
            }
            if (supportsXxlJobTab()) {
                addTab("", createXxlJobParamTab())
            }
            if (supportsTraceTab()) {
                addTab("", createTraceTab())
            }
            if (supportsStreamDisplayConfig()) {
                addTab("", createStreamTab())
            }
        }

        // 使用自定义标题组件以展示必填/已配置状态和 Header 数量。
        paramTab = TabTitleComponent(DebugToolsBundle.message("main.panel.param"))
        xxlTab = TabTitleComponent(DebugToolsBundle.message("main.panel.xxl.job.param"))
        methodAroundTab = TabTitleComponent(DebugToolsBundle.message("main.panel.script"))
        traceTab = TabTitleComponent(DebugToolsBundle.message("main.panel.trace.method"))
        headerTab = TabTitleComponent(DebugToolsBundle.message("main.panel.header"))
        if (supportsStreamDisplayConfig()) {
            streamTab = TabTitleComponent(DebugToolsBundle.message("main.panel.stream"))
        }

        tabbedPane.setTabComponentAt(TAB_BODY, paramTab)
        tabbedPane.setTabComponentAt(TAB_HEADER, headerTab)
        var tabIndex = TAB_HEADER + 1
        if (supportsMethodAroundTab()) {
            tabbedPane.setTabComponentAt(tabIndex++, methodAroundTab)
        }
        if (supportsXxlJobTab()) {
            tabbedPane.setTabComponentAt(tabIndex++, xxlTab)
        }
        if (supportsTraceTab()) {
            tabbedPane.setTabComponentAt(tabIndex++, traceTab)
        }
        streamTab?.let { tabbedPane.setTabComponentAt(tabIndex, it) }

        return tabbedPane
    }

    protected fun createBodyTab(): JComponent {
        val editorWrapper = JPanel(BorderLayout()).apply {
            isOpaque = true
            add(editor, BorderLayout.CENTER)
        }
        return createTabContent(toolBar, editorWrapper)
    }

    protected fun createMethodAroundTab(): JComponent {
        val top = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.empty()
            add(methodScriptComboBox, BorderLayout.CENTER)
            add(methodScriptComboBox.toolbarComponent, BorderLayout.EAST)
        }
        return createTabContent(top)
    }

    protected fun createXxlJobParamTab(): JComponent {
        val scroll = ScrollPaneFactory.createScrollPane(xxlJobParamField, true).apply {
            border = JBUI.Borders.empty()
        }
        return createTabContent(center = scroll)
    }

    protected fun createTraceTab(): JComponent {
        return createTabContent(traceMethodPanel.component)
    }

    protected fun createStreamTab(): JComponent {
        val configPanel = panel {
            group(DebugToolsBundle.message("main.panel.stream")) {
                row(DebugToolsBundle.message("main.panel.stream.default.view")) {
                    cell(streamDefaultViewComboBox)
                        .align(AlignX.LEFT)
                }
                row(DebugToolsBundle.message("main.panel.stream.aggregate.path")) {
                    cell(streamAggregatePathField)
                        .resizableColumn()
                        .align(AlignX.FILL)
                        .comment(DebugToolsBundle.message("main.panel.stream.aggregate.path.comment"))
                }
            }
            name = STREAM_CONFIG_PANEL_NAME
            isOpaque = false
        }
        return createTabContent(center = configPanel)
    }

    protected fun createTabContent(
        top: JComponent? = null,
        center: JComponent? = null,
    ): JComponent {
        return JPanel(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.empty()
            if (top != null) add(top, BorderLayout.NORTH)
            add(center ?: JPanel().apply { isOpaque = true }, BorderLayout.CENTER)
        }
    }

    protected fun refreshTabMarks() {
        if (!::tabbedPane.isInitialized) return
        paramTab.setMarked(editor.text.trim().isNotBlank())
        xxlTab.setMarked(!xxlJobParamField.text.isNullOrBlank())
        methodAroundTab.setMarked(methodScriptComboBox.hasEffectiveSelection())
        traceTab.setMarked(traceMethodPanel.getData().traceMethod)
        streamTab?.setMarked(getStreamDisplayConfig() != StreamDisplayConfig())
        refreshHeaderCount()
    }

    protected fun refreshHeaderCount(refreshSources: Boolean = true) {
        if (::headerTab.isInitialized) {
            headerTab.setCount(currentEffectiveHeaderRows().size)
        }
        if (refreshSources) {
            refreshHeaderSources()
        }
    }

    fun refreshHeaderSources() {
        if (!showHeaderSources) {
            return
        }
        headerTablePanel.setInheritedHeaderRows(
            currentEffectiveHeaderRows().filter { row -> row.source != HeaderDisplaySource.METHOD }
        )
    }

    fun refreshHeaderDisplay() {
        refreshHeaderCount(refreshSources = true)
    }

    protected open fun currentConnectionHeaderMap(): Map<String, String> = emptyMap()

    protected open fun currentGlobalHeaderMap(): Map<String, String> = emptyMap()

    protected open fun syncHeader(
        action: HeaderSyncAction,
        source: HeaderDisplaySource,
        key: String,
        value: String,
    ): Boolean = false

    private fun currentEffectiveHeaderRows() = HeaderDisplayRows.effectiveRows(
        methodHeaders = headerTablePanel.getHeaderMap(DataType.SELECTED, stopEditing = false),
        connectionHeaders = currentConnectionHeaderMap(),
        globalHeaders = currentGlobalHeaderMap(),
    )

    fun restoreFormData(formData: QuickDebugFormData) {
        headerTablePanel.initializeWebContext = formData.initializeWebContext
        editor.setText(formData.paramText)
        xxlJobParamField.text = formData.xxlJobParam
        traceMethodPanel.setData(formData.traceMethodDTO)
        methodScriptComboBox.setPreferredSelection(formData.methodAroundName)
        restoreStreamDisplayConfig(formData.streamDisplayConfig)
        headerTablePanel.removeAllRow()
        formData.itemHeaderMap.forEach { (key, value) ->
            headerTablePanel.addRowData(key, value)
        }
        refreshTabMarks()
    }

    /**
     * 从方法缓存恢复请求编辑区数据，供 MainPanel 和 MethodInvokePanel 的请求区共用。
     */
    protected fun restoreMethodFormData(methodDataContext: MethodDataContext) {
        val cache: ParamCache = methodDataContext.cache
        headerTablePanel.initializeWebContext = cache.initializeWebContext
        val settingState = DebugToolsGlobalSettingState.getInstance()

        if (StrUtil.isNotBlank(cache.xxlJobParam)) {
            xxlJobParamField.text = cache.xxlJobParam
        }

        val preferredMethodAround = when {
            StrUtil.isNotBlank(cache.methodAround) -> cache.methodAround
            else -> settingState.getDefaultMethodAroundName(selectedConnectionId())
        }
        methodScriptComboBox.setPreferredSelection(preferredMethodAround)

        traceMethodPanel.setData(cache.traceMethodDTO)

        cache.itemHeaderMap?.forEach { (key, value) ->
            headerTablePanel.addRowData(key, value)
        }
    }

    internal fun getStreamDisplayConfig(): StreamDisplayConfig {
        return StreamDisplayConfig(
            defaultView = streamDefaultViewComboBox.item ?: StreamDefaultView.EVENTS,
            aggregatePath = streamAggregatePathField.selectedPath(),
        )
    }

    private fun restoreStreamDisplayConfig(config: StreamDisplayConfig) {
        streamDefaultViewComboBox.item = config.defaultView
        streamAggregatePathField.setPath(config.aggregatePath)
    }

    override fun dispose() = Unit

    protected abstract fun initFormData()
}
