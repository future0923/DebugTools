package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.DataProvider
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.InvokeRecordDefaultView
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokePanel
import io.github.future0923.debug.tools.idea.ui.LocalizableUi
import io.github.future0923.debug.tools.idea.ui.console.MyConsolePanel
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.tree.DefaultTreeModel

/**
 * 调用记录列表页。主区域只负责快速筛选和打开详情，详情内容放到独立弹框。
 */
class InvokeRecordPanel(
    private val project: Project,
) : JPanel(BorderLayout()), DataProvider, Disposable, LocalizableUi {

    private val recordStorage = InvokeRecordStorageService.getInstance(project)
    private var records = emptyList<InvokeRecordDTO>()
    private val tableModel = InvokeRecordTableModel()
    private val table = JBTable(tableModel).apply {
        name = INVOKE_RECORD_TABLE_NAME
    }
    private val recordTree = createRecordTree()
    private val contentLayout = CardLayout()
    private val contentPanel = JPanel(contentLayout).apply {
        name = INVOKE_RECORD_CONTENT_NAME
    }
    private lateinit var recordWorkspaceSplitter: JBSplitter
    private val resultContentPanel = JPanel(BorderLayout()).apply {
        name = INVOKE_RECORD_RESULT_PANEL_NAME
    }
    private val resultHeaderPanel = JPanel(BorderLayout()).apply {
        name = INVOKE_RECORD_RESULT_HEADER_NAME
        border = JBUI.Borders.empty(6, 8)
    }
    private val resultContainerPanel = JPanel(BorderLayout()).apply {
        name = INVOKE_RECORD_RESULT_CONTAINER_NAME
        border = JBUI.Borders.customLine(JBColor.border(), 1, 0, 0, 0)
    }
    private val resultMethodLabel = JBLabel(DebugToolsBundle.message("toolwindow.record.result.empty")).apply {
        name = INVOKE_RECORD_RESULT_METHOD_NAME
        putClientProperty(DEBUG_TOOLS_TEXT_PROPERTY, text)
    }
    private val resultMetaLabel = JBLabel().apply {
        name = INVOKE_RECORD_RESULT_META_NAME
    }
    private val closeDetailAction = CloseInvokeRecordDetailAction(::closeDetail)
    private var currentResultComponent: JComponent? = null
    private var currentDetailRecordIdentity: String? = null
    private val searchField = SearchTextField()
    private val statusLabel = JBLabel()
    private var toolbarComponent: JComponent? = null
    private val reloadGeneration = AtomicInteger()
    private val detailGeneration = AtomicInteger()
    private var currentView = InvokeRecordView.fromSetting(DebugToolsGlobalSettingState.getInstance().invokeRecordDefaultView)
    private var disposed = false

    init {
        name = INVOKE_RECORD_PANEL_NAME
        border = JBUI.Borders.empty()
        setupTable()
        setupContent()
        add(createSearchPanel(), BorderLayout.NORTH)
        add(createRecordWorkspace(), BorderLayout.CENTER)
        add(createStatusPanel(), BorderLayout.SOUTH)
        refreshRecords()
        updateStatus()
    }

    private fun setupContent() {
        contentPanel.add(JScrollPane(table), InvokeRecordView.LIST.id)
        contentPanel.add(
            JBScrollPane(recordTree).apply { name = INVOKE_RECORD_TREE_SCROLL_NAME },
            InvokeRecordView.TREE.id
        )
        contentLayout.show(contentPanel, currentView.id)
        showEmptyResult()
    }

    private fun createRecordWorkspace(): JComponent {
        return JBSplitter(true, EMPTY_DETAIL_PROPORTION).apply {
            name = INVOKE_RECORD_WORKSPACE_NAME
            firstComponent = contentPanel
            secondComponent = createResultPanel()
            dividerWidth = JBUI.scale(6)
            recordWorkspaceSplitter = this
        }
    }

    private fun createResultPanel(): JComponent {
        return resultContainerPanel.apply {
            resultHeaderPanel.add(resultMethodLabel, BorderLayout.CENTER)
            resultHeaderPanel.add(createResultHeaderRightPanel(), BorderLayout.EAST)
            add(resultHeaderPanel, BorderLayout.NORTH)
            add(resultContentPanel, BorderLayout.CENTER)
        }
    }

    private fun createResultHeaderRightPanel(): JComponent {
        return JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            add(resultMetaLabel, BorderLayout.CENTER)
            add(createCloseDetailToolbar(), BorderLayout.EAST)
        }
    }

    private fun createCloseDetailToolbar(): JComponent {
        val toolbar = ActionManager.getInstance().createActionToolbar(
            "DebugToolsInvokeRecordDetailToolbar",
            DefaultActionGroup().apply {
                add(closeDetailAction)
            },
            true
        ).apply {
            targetComponent = this@InvokeRecordPanel
            minimumButtonSize = JBUI.size(24, 24)
        }
        return toolbar.component.apply {
            name = INVOKE_RECORD_RESULT_CLOSE_TOOLBAR_NAME
            putClientProperty(
                INVOKE_RECORD_RESULT_CLOSE_ACTION_CLASSES_PROPERTY,
                listOf(CloseInvokeRecordDetailAction::class.java.name)
            )
        }
    }

    private fun setupTable() {
        table.apply {
            autoResizeMode = JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS
            setShowGrid(false)
            showVerticalLines = true
            showHorizontalLines = true
            putClientProperty("Table.paintOutsideAlternateRows", true)
            putClientProperty("Table.focusCellHighlightBorder", JBUI.Borders.empty())
            rowHeight = JBUI.scale(30)
            setDefaultRenderer(Any::class.java, InvokeRecordCellRenderer(project))
            columnModel.getColumn(0).apply {
                minWidth = JBUI.scale(82)
                preferredWidth = JBUI.scale(96)
                maxWidth = JBUI.scale(112)
            }
            columnModel.getColumn(2).apply {
                minWidth = JBUI.scale(128)
                preferredWidth = JBUI.scale(160)
                maxWidth = JBUI.scale(220)
            }
            columnModel.getColumn(3).apply {
                minWidth = JBUI.scale(132)
                preferredWidth = JBUI.scale(148)
                maxWidth = JBUI.scale(168)
            }
            columnModel.getColumn(4).apply {
                minWidth = JBUI.scale(96)
                preferredWidth = JBUI.scale(104)
                maxWidth = JBUI.scale(104)
            }
            columnModel.getColumn(4).cellRenderer = InvokeRecordActionCell(
                project,
                ::showRecordResult,
                ::fillRecordRequestInDetail,
                ::deleteRecords,
            )
            columnModel.getColumn(4).cellEditor = InvokeRecordActionCell(
                project,
                ::showRecordResult,
                ::fillRecordRequestInDetail,
                ::deleteRecords,
            )
        }
    }

    private fun createSearchPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyBottom(6)
            searchField.textEditor.emptyText.text = DebugToolsBundle.message("toolwindow.record.search.placeholder")
            searchField.textEditor.document.addDocumentListener(object : DocumentListener {
                override fun insertUpdate(e: DocumentEvent) = updateFilter()
                override fun removeUpdate(e: DocumentEvent) = updateFilter()
                override fun changedUpdate(e: DocumentEvent) = updateFilter()
            })
            add(searchField, BorderLayout.CENTER)
            toolbarComponent = createToolbar()
            add(toolbarComponent, BorderLayout.EAST)
        }
    }

    private fun createToolbar(): JComponent {
        val toolbar: ActionToolbar = ActionManager.getInstance().createActionToolbar(
            "DebugToolsInvokeRecordToolbar",
            DefaultActionGroup().apply {
                add(ToggleInvokeRecordViewAction(::toggleView))
                add(RefreshInvokeRecordAction(::reloadRecords))
                add(ClearInvokeRecordAction())
            },
            true
        ).apply {
            targetComponent = this@InvokeRecordPanel
            minimumButtonSize = JBUI.size(24, 24)
        }
        return toolbar.component.apply {
            name = INVOKE_RECORD_TOOLBAR_NAME
            putClientProperty(
                INVOKE_RECORD_TOOLBAR_ACTION_CLASSES_PROPERTY,
                listOf(
                    ToggleInvokeRecordViewAction::class.java.name,
                    RefreshInvokeRecordAction::class.java.name,
                    ClearInvokeRecordAction::class.java.name,
                )
            )
        }
    }

    override fun getData(dataId: String): Any? {
        if (INVOKE_RECORD_PANEL_DATA_KEY.`is`(dataId)) {
            return this
        }
        return null
    }

    private fun createStatusPanel(): JPanel {
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.emptyTop(6)
            add(statusLabel, BorderLayout.WEST)
            add(JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)), BorderLayout.EAST)
        }
    }

    private fun updateFilter() {
        val text = searchField.text.trim()
        val visibleRecords = records.filter { it.matchesSearchText(text) }
        tableModel.setItems(visibleRecords)
        recordTree.model = DefaultTreeModel(createRecordTreeRoot(visibleRecords))
        recordTree.expandVisibleRows()
        recordTree.putClientProperty(INVOKE_RECORD_POPUP_RECORD_PROPERTY, null)
        updateStatus()
    }

    private fun reloadRecords() {
        val generation = reloadGeneration.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val loadedRecords = recordStorage.loadRecent()
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed || generation != reloadGeneration.get()) {
                    return@invokeLater
                }
                applyRecords(loadedRecords)
            }
        }
    }

    fun refreshRecords() {
        reloadRecords()
    }

    private fun applyRecords(newRecords: List<InvokeRecordDTO>) {
        records = newRecords
        updateFilter()
    }

    fun toggleView() {
        currentView = if (currentView == InvokeRecordView.LIST) InvokeRecordView.TREE else InvokeRecordView.LIST
        contentLayout.show(contentPanel, currentView.id)
    }

    fun showRecordResultForTest(modelRow: Int) {
        tableModel.itemAt(modelRow)?.let(::showRecordResult)
    }

    private fun createRecordTree(): JTree {
        val root = createRecordTreeRoot(records)
        return createInvokeRecordTree(root, INVOKE_RECORD_TREE_NAME, project).apply {
            putClientProperty(INVOKE_RECORD_PANEL_PROPERTY, this@InvokeRecordPanel)
        }
    }

    fun showRecordResult(record: InvokeRecordDTO) {
        detailGeneration.incrementAndGet()
        ensureDetailVisible(CONTENT_DETAIL_PROPORTION)
        clearResultBody()
        currentDetailRecordIdentity = record.identity
        updateDetailHeader(record)

        val body = when (record.status) {
            RunStatus.SUCCESS -> createSuccessResultBody(record)
            RunStatus.FAILED -> createFailureResultBody(record)
            RunStatus.RUNNING -> createEmptyState(DebugToolsBundle.message("toolwindow.record.result.running"))
        }
        resultContentPanel.add(body, BorderLayout.CENTER)
        resultContentPanel.revalidate()
        resultContentPanel.repaint()
    }

    fun showRecordRequest(methodDataContext: MethodDataContext, record: InvokeRecordDTO) {
        ensureDetailVisible(CONTENT_DETAIL_PROPORTION)
        clearResultBody()
        currentDetailRecordIdentity = record.identity
        updateDetailHeader(record)
        val panel = MethodInvokePanel(project, methodDataContext).apply {
            name = INVOKE_RECORD_REQUEST_PANEL_NAME
            restoreFromRecord(record)
        }
        currentResultComponent = panel
        resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, INVOKE_RECORD_RESULT_KIND_REQUEST)
        resultContentPanel.add(panel, BorderLayout.CENTER)
        resultContentPanel.revalidate()
        resultContentPanel.repaint()
    }

    fun fillRecordRequestInDetail(record: InvokeRecordDTO) {
        val generation = detailGeneration.incrementAndGet()
        showRecordLoading(record)
        resolveRecordMethod(project, record) { methodDataContext ->
            if (!disposed && !project.isDisposed && generation == detailGeneration.get()) {
                ApplicationManager.getApplication().invokeLater {
                    if (!disposed && !project.isDisposed && generation == detailGeneration.get()) {
                        if (methodDataContext == null) {
                            showRecordMethodNotFound(record)
                            return@invokeLater
                        }
                        showRecordRequest(methodDataContext, record)
                    }
                }
            }
        }
    }

    private fun showRecordLoading(record: InvokeRecordDTO) {
        ensureDetailVisible(CONTENT_DETAIL_PROPORTION)
        clearResultBody()
        currentDetailRecordIdentity = record.identity
        updateDetailHeader(record)
        resultContentPanel.add(createEmptyState(DebugToolsBundle.message("common.loading")), BorderLayout.CENTER)
        resultContentPanel.revalidate()
        resultContentPanel.repaint()
    }

    private fun showRecordMethodNotFound(record: InvokeRecordDTO) {
        ensureDetailVisible(CONTENT_DETAIL_PROPORTION)
        clearResultBody()
        currentDetailRecordIdentity = record.identity
        updateDetailHeader(record)
        resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, INVOKE_RECORD_RESULT_KIND_EMPTY)
        resultContentPanel.add(
            createEmptyState(DebugToolsBundle.message("toolwindow.record.result.method.not.found")),
            BorderLayout.CENTER
        )
        resultContentPanel.revalidate()
        resultContentPanel.repaint()
    }

    private fun updateDetailHeader(record: InvokeRecordDTO) {
        resultMethodLabel.text = record.methodDisplayName
        resultMethodLabel.putClientProperty(DEBUG_TOOLS_TEXT_PROPERTY, resultMethodLabel.text)
        resultMetaLabel.text = listOf(
            record.statusDisplayText,
            record.applicationShortName,
            record.statusDurationText,
            record.runTimeText,
        ).filter { it.isNotBlank() }.joinToString("  ")
    }

    private fun showEmptyResult() {
        clearResultBody()
        currentDetailRecordIdentity = null
        resultMethodLabel.text = DebugToolsBundle.message("toolwindow.record.result.empty")
        resultMethodLabel.putClientProperty(DEBUG_TOOLS_TEXT_PROPERTY, resultMethodLabel.text)
        resultMetaLabel.text = ""
        resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, INVOKE_RECORD_RESULT_KIND_EMPTY)
        resultContentPanel.add(
            createEmptyState(DebugToolsBundle.message("toolwindow.record.result.empty.description")),
            BorderLayout.CENTER
        )
        resultContentPanel.revalidate()
        resultContentPanel.repaint()
    }

    private fun closeDetail() {
        // 关闭详情时递增代次，避免之前异步解析完成后又把详情区填回来。
        detailGeneration.incrementAndGet()
        showEmptyResult()
        resultContainerPanel.isVisible = false
        recordWorkspaceSplitter.proportion = EMPTY_DETAIL_PROPORTION
        resultContainerPanel.revalidate()
        resultContainerPanel.repaint()
    }

    fun closeDetailForTest() {
        closeDetail()
    }

    fun deleteRecords(records: List<InvokeRecordDTO>) {
        deleteInvokeRecords(project, records) {
            val deletedIdentities = records.map { it.identity }.toSet()
            if (currentDetailRecordIdentity in deletedIdentities) {
                showEmptyResult()
            }
            refreshRecords()
        }
    }

    fun clearAllRecords() {
        val confirmed = Messages.showYesNoDialog(
            project,
            DebugToolsBundle.message("toolwindow.record.delete.confirm.all"),
            DebugToolsBundle.message("toolwindow.record.delete.confirm.title"),
            DebugToolsBundle.message("toolwindow.record.delete.confirm.ok"),
            DebugToolsBundle.message("common.cancel"),
            Messages.getWarningIcon()
        ) == Messages.YES
        if (!confirmed) {
            return
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            val deletedCount = recordStorage.deleteAllRecords()
            ApplicationManager.getApplication().invokeLater {
                if (disposed || project.isDisposed) {
                    return@invokeLater
                }
                if (deletedCount > 0) {
                    showEmptyResult()
                    refreshRecords()
                }
            }
        }
    }

    private fun clearResultBody() {
        (currentResultComponent as? Disposable)?.let(Disposer::dispose)
        currentResultComponent = null
        resultContentPanel.removeAll()
        resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, null)
    }

    private fun ensureDetailVisible(proportion: Float) {
        val shouldApplyDefaultProportion = !resultContainerPanel.isVisible ||
                resultContentPanel.getClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY) == INVOKE_RECORD_RESULT_KIND_EMPTY
        if (shouldApplyDefaultProportion) {
            recordWorkspaceSplitter.proportion = proportion
        }
        if (!resultContainerPanel.isVisible) {
            resultContainerPanel.isVisible = true
        }
        resultContainerPanel.revalidate()
        resultContainerPanel.repaint()
    }

    private fun createSuccessResultBody(record: InvokeRecordDTO): JComponent {
        val toStringResult = record.resultJson.orEmpty()
        val jsonResult = record.resultJsonText.orEmpty()
        return when {
            toStringResult.isNotBlank() && jsonResult.isNotBlank() -> createResultTabs(toStringResult, jsonResult)
            jsonResult.isNotBlank() -> createJsonResult(jsonResult)
            toStringResult.isJsonLike() -> createJsonResult(toStringResult)
            else -> createConsoleResult(toStringResult)
        }
    }

    private fun createResultTabs(toStringResult: String, jsonResult: String): JComponent {
        val toStringComponent = createConsoleResult(toStringResult)
        val jsonComponent = createJsonResult(jsonResult)
        return object : JBTabbedPane(), Disposable {
            override fun dispose() {
                (toStringComponent as? Disposable)?.let(Disposer::dispose)
                (jsonComponent as? Disposable)?.let(Disposer::dispose)
            }
        }.apply {
            name = INVOKE_RECORD_RESULT_TABS_NAME
            addTab(DebugToolsBundle.message("result.tab.to.string"), toStringComponent)
            addTab(DebugToolsBundle.message("result.tab.json"), jsonComponent)
            resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, INVOKE_RECORD_RESULT_KIND_TABS)
            currentResultComponent = this
        }
    }

    private fun createJsonResult(result: String): JComponent {
        return JsonEditor(project, null).apply {
            name = INVOKE_RECORD_RESULT_JSON_NAME
            resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, INVOKE_RECORD_RESULT_KIND_JSON)
            setText(result)
        }
    }

    private fun createConsoleResult(result: String): JComponent {
        return MyConsolePanel(project).apply {
            name = INVOKE_RECORD_RESULT_CONSOLE_NAME
            resultContentPanel.putClientProperty(
                INVOKE_RECORD_RESULT_KIND_PROPERTY,
                INVOKE_RECORD_RESULT_KIND_CONSOLE
            )
            print(result)
        }
    }

    private fun createFailureResultBody(record: InvokeRecordDTO): JComponent {
        return MyConsolePanel(project).apply {
            name = INVOKE_RECORD_RESULT_CONSOLE_NAME
            resultContentPanel.putClientProperty(INVOKE_RECORD_RESULT_KIND_PROPERTY, INVOKE_RECORD_RESULT_KIND_CONSOLE)
            print(record.throwable.orEmpty(), ConsoleViewContentType.ERROR_OUTPUT)
            currentResultComponent = this
        }
    }

    private fun createEmptyState(text: String): JComponent {
        return JBLabel(text).apply {
            horizontalAlignment = JBLabel.CENTER
            foreground = JBColor.GRAY
            preferredSize = Dimension(0, JBUI.scale(90))
        }
    }

    private fun updateStatus() {
        statusLabel.text = DebugToolsBundle.message("toolwindow.record.page.status", tableModel.rowCount, records.size)
    }

    override fun refreshBundle() {
        searchField.textEditor.emptyText.text = DebugToolsBundle.message("toolwindow.record.search.placeholder")
        (searchField.parent as? JPanel)?.let { searchPanel ->
            toolbarComponent?.let(searchPanel::remove)
            toolbarComponent = createToolbar()
            searchPanel.add(toolbarComponent, BorderLayout.EAST)
        }
        for (column in 0 until table.columnModel.columnCount) {
            val modelIndex = table.columnModel.getColumn(column).modelIndex
            table.columnModel.getColumn(column).headerValue = tableModel.getColumnName(modelIndex)
        }
        table.tableHeader.revalidate()
        table.tableHeader.repaint()
        table.columnModel.getColumn(4).cellRenderer = InvokeRecordActionCell(
            project,
            ::showRecordResult,
            ::fillRecordRequestInDetail,
            ::deleteRecords,
        )
        table.columnModel.getColumn(4).cellEditor = InvokeRecordActionCell(
            project,
            ::showRecordResult,
            ::fillRecordRequestInDetail,
            ::deleteRecords,
        )
        refreshInvokeRecordTreeBundle(recordTree, records, project)
        updateStatus()
        if (currentDetailRecordIdentity == null) {
            showEmptyResult()
        }
        (currentResultComponent as? LocalizableUi)?.refreshBundle()
        revalidate()
        repaint()
    }

    override fun dispose() {
        disposed = true
        reloadGeneration.incrementAndGet()
        (currentResultComponent as? Disposable)?.let(Disposer::dispose)
        currentResultComponent = null
    }
}

private fun InvokeRecordDTO.matchesSearchText(text: String): Boolean {
    if (text.isBlank()) {
        return true
    }
    return listOf(
        methodDisplayName,
        methodName,
        methodSignature,
        className,
        classSimpleName,
        parameterJson,
        applicationName,
        applicationShortName,
        runTimeText,
        statusDurationText,
    ).any { it.contains(text, ignoreCase = true) }
}

private enum class InvokeRecordView(val id: String) {
    LIST("list"),
    TREE("tree");

    companion object {
        fun fromSetting(defaultView: InvokeRecordDefaultView): InvokeRecordView {
            return when (defaultView) {
                InvokeRecordDefaultView.TREE -> TREE
                InvokeRecordDefaultView.LIST -> LIST
            }
        }
    }
}
