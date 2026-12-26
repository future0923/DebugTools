package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBRadioButton
import com.intellij.ui.components.JBTabbedPane
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.ui.tab.TabTitleComponent
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplayRows
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderDisplaySource
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderSyncAction
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTableMode
import io.github.future0923.debug.tools.idea.ui.table.header.HeaderTablePanel
import io.github.future0923.debug.tools.idea.ui.table.listener.TableDataChangeAdapter
import io.github.future0923.debug.tools.idea.utils.DebugToolsPlatformCompat
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Dimension
import java.awt.FlowLayout
import javax.swing.BoxLayout
import javax.swing.ButtonGroup
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/**
 * HTTP 模式专用请求区，按 Params/Header/Body 组织请求输入。
 */
class HttpRequestPanel(
    project: Project,
    initialInputSnapshot: ControllerHttpInputSnapshot,
    private val onInputChanged: () -> Unit = {},
    private val currentConnectionHeaderMap: () -> Map<String, String> = { emptyMap() },
    private val currentGlobalHeaderMap: () -> Map<String, String> = { emptyMap() },
    private val syncHeaderHandler: (HeaderSyncAction, HeaderDisplaySource, String, String) -> Boolean = { _, _, _, _ -> false },
) : JPanel(BorderLayout()), Disposable {

    private val pathTable = HttpParameterTablePanel(project).apply { name = PATH_TABLE_NAME }
    private val queryTable = HttpParameterTablePanel(project).apply { name = QUERY_TABLE_NAME }
    private val headerTable = HeaderTablePanel(
        project,
        mode = HeaderTableMode.METHOD_LAYERED,
        syncHeaderHandler = syncHeaderHandler,
    ).apply { name = HEADER_TABLE_NAME }
    private val textBodyEditors = HttpTextBodyEditorPanel(project)
    private val formDataTable = HttpFormDataTablePanel(project).apply { name = BODY_FORM_DATA_TABLE_NAME }
    private val urlencodedTable = HttpParameterTablePanel(project).apply { name = BODY_URLENCODED_TABLE_NAME }
    private val binaryFileField = TextFieldWithBrowseButton().apply {
        name = BODY_BINARY_FILE_FIELD_NAME
        val descriptor = DebugToolsPlatformCompat.singleFileChooserDescriptor()
            .withTitle(DebugToolsBundle.message("toolwindow.invoke.http.body.binary.chooser.title"))
        addBrowseFolderListener(TextBrowseFolderListener(descriptor, project))
        preferredSize = Dimension(0, JBUI.scale(32))
        maximumSize = Dimension(Int.MAX_VALUE, JBUI.scale(32))
    }
    private val initialMethod = initialInputSnapshot.method
    private val bodyCards = JPanel(CardLayout()).apply {
        name = BODY_CARDS_NAME
        isOpaque = true
    }
    private val bodyModeButtons = linkedMapOf<ControllerHttpBodyMode, JBRadioButton>()
    private lateinit var requestTabs: JBTabbedPane
    private lateinit var paramsTab: TabTitleComponent
    private lateinit var headerTab: TabTitleComponent
    private lateinit var bodyTab: TabTitleComponent
    private val binaryFileDocumentListener = object : DocumentListener {
        override fun insertUpdate(e: DocumentEvent) = notifyInputChanged()
        override fun removeUpdate(e: DocumentEvent) = notifyInputChanged()
        override fun changedUpdate(e: DocumentEvent) = notifyInputChanged()
    }
    private var selectedBodyModeValue = ControllerHttpBodyMode.NONE

    init {
        isOpaque = true
        val parameters = initialInputSnapshot.parameters
        val input = initialInputSnapshot.input
        parameters.path.forEach { pathTable.addRowData(it.httpName, input.path[it.httpName].orEmpty()) }
        parameters.query.forEach { queryTable.addRowData(it.httpName, input.query[it.httpName].orEmpty()) }
        parameters.header.forEach { headerTable.addRowData(it.httpName, input.headers[it.httpName].orEmpty()) }
        refreshHeaderDisplay(notifyChanged = false)
        applyInitialBody(parameters.body, parameters.formData, parameters.urlencoded, input.body)

        add(createRequestTabs(), BorderLayout.CENTER)

        registerInputChangeListeners()
        refreshTabMarks()
    }

    fun input(): ControllerHttpInput {
        return input(stopTableEditing = true)
    }

    fun input(stopTableEditing: Boolean): ControllerHttpInput {
        return ControllerHttpInput(
            path = pathTable.getSelectedMap(stopTableEditing),
            query = queryTable.getSelectedMap(stopTableEditing),
            headers = headerTable.getHeaderMap(DataType.SELECTED, stopTableEditing),
            body = currentBody(stopTableEditing),
        )
    }

    override fun dispose() {
        binaryFileField.textField.document.removeDocumentListener(binaryFileDocumentListener)
        removeAll()
    }

    fun refreshHeaderDisplay(notifyChanged: Boolean = true) {
        headerTable.setInheritedHeaderRows(
            currentEffectiveHeaderRows().filter { row -> row.source != HeaderDisplaySource.METHOD }
        )
        if (::headerTab.isInitialized) {
            refreshTabMarks()
        }
        if (notifyChanged) {
            onInputChanged()
        }
    }

    private fun registerInputChangeListeners() {
        val tableListener = object : TableDataChangeAdapter() {
            override fun onInsert(row: Int, column: Int) = notifyInputChanged()
            override fun onDelete(row: Int, column: Int) = notifyInputChanged()
            override fun onUpdate(row: Int, column: Int) = notifyInputChanged()
        }
        pathTable.addDataChangeListener(tableListener)
        queryTable.addDataChangeListener(tableListener)
        headerTable.addDataChangeListener(tableListener)
        formDataTable.addDataChangeListener(tableListener)
        urlencodedTable.addDataChangeListener(tableListener)
        textBodyEditors.addDocumentChangeListener(this, ::notifyInputChanged)
        binaryFileField.textField.document.addDocumentListener(binaryFileDocumentListener)
    }

    private fun notifyInputChanged() {
        refreshTabMarks()
        onInputChanged()
    }

    private fun currentEffectiveHeaderRows() = HeaderDisplayRows.effectiveRows(
        methodHeaders = headerTable.getHeaderMap(DataType.SELECTED, stopEditing = false),
        connectionHeaders = currentConnectionHeaderMap(),
        globalHeaders = currentGlobalHeaderMap(),
    )

    private fun applyInitialBody(
        bodyParameter: HttpInputParameter?,
        formDataParameters: List<HttpInputParameter>,
        urlencodedParameters: List<HttpInputParameter>,
        body: ControllerHttpBody,
    ) {
        when (body.mode) {
            ControllerHttpBodyMode.FORM_DATA -> {
                val items = initialFormDataItems(formDataParameters, body)
                items.forEach { item ->
                    formDataTable.addRowData(
                        item.selected == null || item.selected == true,
                        item.key.orEmpty(),
                        item.valueType,
                        item.value.orEmpty()
                    )
                }
            }

            ControllerHttpBodyMode.URLENCODED -> {
                val items = initialParameterMapItems(urlencodedParameters, body.form)
                items.forEach { (key, value) -> urlencodedTable.addRowData(key, value) }
            }

            ControllerHttpBodyMode.JSON,
            ControllerHttpBodyMode.TEXT,
            ControllerHttpBodyMode.XML -> textBodyEditors.setBodyText(body.mode, body.text)

            ControllerHttpBodyMode.BINARY -> {
                textBodyEditors.clear()
                binaryFileField.text = body.binaryFilePath
            }

            ControllerHttpBodyMode.NONE -> textBodyEditors.clear()
        }
        if (body.mode == ControllerHttpBodyMode.NONE && bodyParameter != null) {
            textBodyEditors.setBodyText(ControllerHttpBody.inferredTextual(textBodyEditors.text()).mode, textBodyEditors.text())
        }
        if (body.mode == ControllerHttpBodyMode.NONE && bodyParameter == null && formDataTable.getTable().rowCount == 0) {
            // form-data 参数没有文本请求体，对应的 @RequestParam 默认落到专用表格。
            formDataParameters.forEach { parameter ->
                formDataTable.addRowData(
                    parameter.httpName,
                    parameter.formDataValueType,
                    body.formDataItems.firstOrNull { it.key == parameter.httpName }?.value.orEmpty(),
                )
            }
        }
        if (body.mode == ControllerHttpBodyMode.NONE && bodyParameter == null && urlencodedTable.getTable().rowCount == 0) {
            initialParameterMapItems(urlencodedParameters, body.form).forEach { (key, value) ->
                urlencodedTable.addRowData(key, value)
            }
        }
    }

    private fun initialFormDataItems(
        formDataParameters: List<HttpInputParameter>,
        body: ControllerHttpBody,
    ): List<HttpFormDataItem> {
        val bodyItems = body.formDataItems.ifEmpty {
            body.form.map { (key, value) -> HttpFormDataItem(true, key, HttpFormDataValueType.TEXT, value) }
        }
        if (formDataParameters.isEmpty()) {
            return bodyItems
        }
        val bodyItemsByKey = bodyItems.associateBy { it.key.orEmpty() }
        val parameterItems = formDataParameters.map { parameter ->
            val bodyItem = bodyItemsByKey[parameter.httpName]
            HttpFormDataItem(
                selected = bodyItem?.selected ?: true,
                key = parameter.httpName,
                valueType = parameter.formDataValueType,
                value = bodyItem?.value.orEmpty(),
            )
        }
        val parameterKeys = formDataParameters.mapTo(mutableSetOf()) { it.httpName }
        return parameterItems + bodyItems.filter { item -> item.key.orEmpty() !in parameterKeys }
    }

    private fun initialParameterMapItems(
        parameters: List<HttpInputParameter>,
        values: Map<String, String>,
    ): Map<String, String> {
        if (parameters.isEmpty()) {
            return values
        }
        val items = linkedMapOf<String, String>()
        parameters.forEach { parameter ->
            items[parameter.httpName] = values[parameter.httpName].orEmpty()
        }
        values.forEach { (key, value) ->
            items.putIfAbsent(key, value)
        }
        return items
    }

    private fun createParamsPanel(): JComponent {
        return JBPanel<JBPanel<*>>().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = JBUI.Borders.empty(6, 0, 0, 0)
            add(section(DebugToolsBundle.message("toolwindow.invoke.http.query.params"), queryTable))
            add(section(DebugToolsBundle.message("toolwindow.invoke.http.path.variables"), pathTable))
        }
    }

    private fun section(title: String, component: JComponent): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.emptyBottom(8)
            add(JBLabel(title).apply { border = JBUI.Borders.empty(0, 0, 4, 0) }, BorderLayout.NORTH)
            add(component, BorderLayout.CENTER)
        }
    }

    private fun createRequestTabs(): JComponent {
        requestTabs = JBTabbedPane().apply {
            name = TABS_NAME
            isOpaque = true
            addTab(DebugToolsBundle.message("toolwindow.invoke.http.params"), createParamsPanel())
            addTab(DebugToolsBundle.message("main.panel.header"), headerTable)
            addTab(DebugToolsBundle.message("toolwindow.invoke.http.body"), createBodyPanel())
            paramsTab = TabTitleComponent(DebugToolsBundle.message("toolwindow.invoke.http.params"))
            headerTab = TabTitleComponent(DebugToolsBundle.message("main.panel.header"))
            bodyTab = TabTitleComponent(DebugToolsBundle.message("toolwindow.invoke.http.body"))
            setTabComponentAt(PARAMS_TAB_INDEX, paramsTab)
            setTabComponentAt(HEADER_TAB_INDEX, headerTab)
            setTabComponentAt(BODY_TAB_INDEX, bodyTab)
            selectedIndex = initialRequestTabIndex()
        }
        return requestTabs
    }

    private fun refreshTabMarks() {
        if (!::paramsTab.isInitialized || !::headerTab.isInitialized || !::bodyTab.isInitialized) {
            return
        }
        val paramsCount = pathTable.getSelectedMap(stopEditing = false).size +
                queryTable.getSelectedMap(stopEditing = false).size
        paramsTab.setCount(paramsCount)
        headerTab.setCount(currentEffectiveHeaderRows().size)
        bodyTab.setMarked(hasBodyInput())
    }

    private fun initialRequestTabIndex(): Int {
        if (initialMethod == HttpMethod.GET || initialMethod == HttpMethod.HEAD) {
            return PARAMS_TAB_INDEX
        }
        if (bodyModeFromInitialEditor().hasInputComponent()) {
            return BODY_TAB_INDEX
        }
        if (pathTable.getTable().rowCount > 0 || queryTable.getTable().rowCount > 0) {
            return PARAMS_TAB_INDEX
        }
        return BODY_TAB_INDEX
    }

    private fun createBodyPanel(): JComponent {
        val mode = bodyModeFromInitialEditor()
        val group = ButtonGroup()
        val selector = BodyModeSelectorPanel().apply {
            isOpaque = true
            border = JBUI.Borders.empty(6, 0, 6, 0)
            addBodyModeButton(group, ControllerHttpBodyMode.NONE, BODY_NONE_MODE_NAME, "toolwindow.invoke.http.body.none")
            addBodyModeButton(group, ControllerHttpBodyMode.FORM_DATA, BODY_FORM_DATA_MODE_NAME, "toolwindow.invoke.http.body.form.data")
            addBodyModeButton(group, ControllerHttpBodyMode.URLENCODED, BODY_URLENCODED_MODE_NAME, "toolwindow.invoke.http.body.urlencoded")
            addBodyModeButton(group, ControllerHttpBodyMode.JSON, BODY_JSON_MODE_NAME, "toolwindow.invoke.http.body.json")
            addBodyModeButton(group, ControllerHttpBodyMode.TEXT, BODY_TEXT_MODE_NAME, "toolwindow.invoke.http.body.text")
            addBodyModeButton(group, ControllerHttpBodyMode.XML, BODY_XML_MODE_NAME, "toolwindow.invoke.http.body.xml")
            addBodyModeButton(group, ControllerHttpBodyMode.BINARY, BODY_BINARY_MODE_NAME, "toolwindow.invoke.http.body.binary")
        }
        bodyCards.add(JBPanel<JBPanel<*>>(BorderLayout()).apply { isOpaque = true }, ControllerHttpBodyMode.NONE.name)
        bodyCards.add(formDataTable, ControllerHttpBodyMode.FORM_DATA.name)
        bodyCards.add(urlencodedTable, ControllerHttpBodyMode.URLENCODED.name)
        bodyCards.add(textBodyEditors, TEXT_BODY_CARD_NAME)
        bodyCards.add(createBinaryPanel(), ControllerHttpBodyMode.BINARY.name)
        selectBodyMode(mode)
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            add(selector, BorderLayout.NORTH)
            add(bodyCards, BorderLayout.CENTER)
        }
    }

    private fun JPanel.addBodyModeButton(
        group: ButtonGroup,
        mode: ControllerHttpBodyMode,
        name: String,
        messageKey: String,
    ) {
        val button = JBRadioButton(DebugToolsBundle.message(messageKey)).apply {
            this.name = name
            isOpaque = true
            addActionListener {
                textBodyEditors.syncText(selectedBodyModeValue, mode)
                selectBodyMode(mode)
                notifyInputChanged()
            }
        }
        bodyModeButtons[mode] = button
        group.add(button)
        add(button)
    }

    private fun selectBodyMode(mode: ControllerHttpBodyMode) {
        selectedBodyModeValue = mode
        bodyModeButtons[mode]?.isSelected = true
        bodyCards.isVisible = mode.hasInputComponent()
        (bodyCards.layout as CardLayout).show(bodyCards, mode.bodyCardName())
        textBodyEditors.showMode(mode)
    }

    private fun ControllerHttpBodyMode.hasInputComponent(): Boolean {
        return this == ControllerHttpBodyMode.FORM_DATA ||
                this == ControllerHttpBodyMode.URLENCODED ||
                this == ControllerHttpBodyMode.JSON ||
                this == ControllerHttpBodyMode.TEXT ||
                this == ControllerHttpBodyMode.XML ||
                this == ControllerHttpBodyMode.BINARY
    }

    private fun ControllerHttpBodyMode.bodyCardName(): String {
        return if (isTextualBodyMode()) TEXT_BODY_CARD_NAME else name
    }

    /**
     * Body 类型选项保持 FlowLayout 的换行布局，同时让 preferredSize 按当前宽度返回多行高度。
     */
    private class BodyModeSelectorPanel : JBPanel<BodyModeSelectorPanel>(
        FlowLayout(FlowLayout.LEFT, JBUI.scale(12), 0),
    ) {
        override fun getPreferredSize(): Dimension {
            val baseSize = super.getPreferredSize()
            val targetWidth = when {
                width > 0 -> width
                parent?.width ?: 0 > 0 -> parent.width
                else -> 0
            }
            if (targetWidth <= 0) {
                return baseSize
            }
            val flowLayout = layout as? FlowLayout ?: return baseSize
            val availableWidth = targetWidth - insets.left - insets.right - flowLayout.hgap * 2
            if (availableWidth <= 0) {
                return baseSize
            }

            var rowWidth = 0
            var rowHeight = 0
            var totalHeight = 0
            components.filter { it.isVisible }.forEach { component ->
                val size = component.preferredSize
                val nextWidth = if (rowWidth == 0) size.width else rowWidth + flowLayout.hgap + size.width
                if (nextWidth > availableWidth && rowWidth > 0) {
                    totalHeight += rowHeight + flowLayout.vgap
                    rowWidth = size.width
                    rowHeight = size.height
                } else {
                    rowWidth = nextWidth
                    rowHeight = maxOf(rowHeight, size.height)
                }
            }
            if (rowWidth > 0) {
                totalHeight += rowHeight
            }
            val wrappedHeight = insets.top + insets.bottom + flowLayout.vgap * 2 + totalHeight
            return Dimension(baseSize.width, maxOf(baseSize.height, wrappedHeight))
        }
    }

    private fun bodyModeFromInitialEditor(): ControllerHttpBodyMode {
        return when {
            binaryFileField.text.isNotBlank() -> ControllerHttpBodyMode.BINARY
            formDataTable.getTable().rowCount > 0 -> ControllerHttpBodyMode.FORM_DATA
            urlencodedTable.getTable().rowCount > 0 -> ControllerHttpBodyMode.URLENCODED
            else -> textBodyEditors.inferredMode()
        }
    }

    private fun selectedBodyMode(): ControllerHttpBodyMode {
        return selectedBodyModeValue
    }

    private fun currentBody(stopTableEditing: Boolean): ControllerHttpBody {
        return when (selectedBodyMode()) {
            ControllerHttpBodyMode.NONE -> ControllerHttpBody.none()
            ControllerHttpBodyMode.FORM_DATA -> ControllerHttpBody.formData(formDataTable.getSelectedItems(stopTableEditing))
            ControllerHttpBodyMode.URLENCODED -> ControllerHttpBody.urlencoded(urlencodedTable.getSelectedMap(stopTableEditing))
            ControllerHttpBodyMode.JSON,
            ControllerHttpBodyMode.TEXT,
            ControllerHttpBodyMode.XML -> textBodyEditors.body(selectedBodyMode())

            ControllerHttpBodyMode.BINARY -> ControllerHttpBody.binary(binaryFileField.text.trim())
        }
    }

    private fun hasBodyInput(): Boolean {
        return when (selectedBodyMode()) {
            ControllerHttpBodyMode.NONE -> false
            ControllerHttpBodyMode.FORM_DATA -> formDataTable.getSelectedItems(stopEditing = false).isNotEmpty()
            ControllerHttpBodyMode.URLENCODED -> urlencodedTable.getSelectedMap(stopEditing = false).isNotEmpty()
            ControllerHttpBodyMode.JSON,
            ControllerHttpBodyMode.TEXT,
            ControllerHttpBodyMode.XML -> textBodyEditors.text(selectedBodyMode()).isNotBlank()
            ControllerHttpBodyMode.BINARY -> binaryFileField.text.trim().isNotBlank()
        }
    }

    private fun createBinaryPanel(): JComponent {
        val fileRow = JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.empty(6, 0, 0, 0)
            add(JBLabel(DebugToolsBundle.message("toolwindow.invoke.http.body.binary.file")).apply {
                border = JBUI.Borders.empty(0, 0, 4, 0)
                alignmentX = LEFT_ALIGNMENT
            }, BorderLayout.NORTH)
            add(binaryFileField, BorderLayout.CENTER)
            preferredSize = Dimension(0, JBUI.scale(58))
            maximumSize = Dimension(Int.MAX_VALUE, JBUI.scale(58))
        }
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            add(fileRow, BorderLayout.NORTH)
        }
    }

    private fun ControllerHttpBodyMode.isTextualBodyMode(): Boolean {
        return this == ControllerHttpBodyMode.JSON ||
                this == ControllerHttpBodyMode.TEXT ||
                this == ControllerHttpBodyMode.XML
    }

    companion object {
        const val TABS_NAME = "method-http-request-tabs"
        const val PARAMS_TAB_INDEX = 0
        const val HEADER_TAB_INDEX = 1
        const val BODY_TAB_INDEX = 2
        const val PATH_TABLE_NAME = "method-http-path-table"
        const val QUERY_TABLE_NAME = "method-http-query-table"
        const val HEADER_TABLE_NAME = "method-http-header-table"
        const val BODY_CARDS_NAME = "method-http-body-cards"
        const val TEXT_BODY_CARD_NAME = "method-http-body-text-card"
        const val BODY_JSON_EDITOR_NAME = HttpTextBodyEditorPanel.BODY_JSON_EDITOR_NAME
        const val BODY_TEXT_EDITOR_NAME = HttpTextBodyEditorPanel.BODY_TEXT_EDITOR_NAME
        const val BODY_XML_EDITOR_NAME = HttpTextBodyEditorPanel.BODY_XML_EDITOR_NAME
        const val BODY_FORM_DATA_TABLE_NAME = "method-http-body-form-data-table"
        const val BODY_URLENCODED_TABLE_NAME = "method-http-body-urlencoded-table"
        const val BODY_BINARY_FILE_FIELD_NAME = "method-http-body-binary-file-field"
        const val BODY_NONE_MODE_NAME = "method-http-body-mode-none"
        const val BODY_FORM_DATA_MODE_NAME = "method-http-body-mode-form-data"
        const val BODY_URLENCODED_MODE_NAME = "method-http-body-mode-urlencoded"
        const val BODY_JSON_MODE_NAME = "method-http-body-mode-json"
        const val BODY_TEXT_MODE_NAME = "method-http-body-mode-text"
        const val BODY_XML_MODE_NAME = "method-http-body-mode-xml"
        const val BODY_BINARY_MODE_NAME = "method-http-body-mode-binary"
    }
}
