package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TitledSeparator
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.main.StreamAggregatePathField
import io.github.future0923.debug.tools.idea.ui.main.StreamDefaultView
import io.github.future0923.debug.tools.idea.ui.main.StreamDisplayConfig
import java.awt.BorderLayout
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Dimension
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.swing.DefaultListModel
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.ListSelectionModel
import javax.swing.ScrollPaneConstants

/**
 * ToolWindow 内展示 Flux/ServerSentEvent 这类多段响应的通用面板。
 */
class StreamingInvokeResponsePanel(
    private val project: Project,
    private val identity: String,
    private val streamDisplayConfig: StreamDisplayConfig = StreamDisplayConfig(),
    private val onCancel: (String) -> Unit,
) : JBPanel<StreamingInvokeResponsePanel>(BorderLayout()), Disposable {

    private val events = DefaultListModel<StreamingInvokeResponseEvent>()
    private val statusLabel = JBLabel(DebugToolsBundle.message("toolwindow.invoke.streaming.status.streaming"))
    private val summaryLabel = JBLabel(summaryText())
    private val eventList = JBList(events)
    private val viewTabs = JBTabbedPane()
    private val contentPanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val aggregatePanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val aggregatePathField = StreamAggregatePathField(project, streamDisplayConfig.aggregatePath)
    private val aggregateResultArea = JBTextArea().apply {
        lineWrap = true
        wrapStyleWord = true
        isEditable = false
        border = JBUI.Borders.empty(6, 8)
        font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
    }
    private val detailEditor = EditorTextField("", project, PlainTextFileType.INSTANCE)
    private val detailMetadataPanel = JBPanel<JBPanel<*>>(GridBagLayout())
    private val detailDataPanel = JBPanel<JBPanel<*>>(BorderLayout())
    private val simpleDataLabel = JBLabel()
    private val closeDetailAction = CloseDetailAction()
    private lateinit var detailScrollPane: JBScrollPane
    private lateinit var eventListScrollPane: JBScrollPane
    private var detailSplitter: JBSplitter? = null
    private var detailVisible = false
    private var aggregateViewSelected = false
    private var aggregateConfirmed = false
    private var aggregatePath = streamDisplayConfig.aggregatePath.ifBlank {
        StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH
    }
    private val stopAction = StopStreamingAction()
    private var finished = false

    init {
        name = PANEL_NAME
        border = JBUI.Borders.empty()

        add(createHeader(), BorderLayout.NORTH)
        add(createContent(), BorderLayout.CENTER)
    }

    /**
     * 追加一条流式事件；列表跟随最新事件滚动，但选中态只由用户点击控制。
     */
    fun appendEvent(event: StreamingInvokeResponseEvent) {
        if (finished && event.kind == StreamingInvokeResponseEvent.Kind.NEXT) {
            return
        }
        events.addElement(event)
        aggregatePathField.refreshSuggestions(event.data, event.aggregateType())
        eventList.ensureIndexIsVisible(events.size() - 1)
        updateStatus(event)
        updateSummary()
    }

    /**
     * 取消当前流式响应；供工具栏动作、页签关闭或测试复用同一条路径。
     */
    fun cancelStreaming() {
        if (finished) {
            return
        }
        markFinished(DebugToolsBundle.message("toolwindow.invoke.streaming.status.cancelled"))
        onCancel(identity)
    }

    private fun createHeader(): JComponent {
        statusLabel.name = STATUS_LABEL_NAME
        summaryLabel.foreground = JBColor.GRAY

        val toolbar = ActionManager.getInstance().createActionToolbar(
            STREAMING_RESPONSE_TOOLBAR_PLACE,
            DefaultActionGroup(stopAction),
            true
        ).apply {
            targetComponent = this@StreamingInvokeResponsePanel
        }
        toolbar.component.name = TOOLBAR_NAME

        return JBPanel<JBPanel<*>>(BorderLayout(JBUI.scale(8), 0)).apply {
            border = JBUI.Borders.empty(4, 8)
            add(JBPanel<JBPanel<*>>(BorderLayout(JBUI.scale(8), 0)).apply {
                isOpaque = false
                add(statusLabel, BorderLayout.WEST)
                add(summaryLabel, BorderLayout.CENTER)
            }, BorderLayout.CENTER)
            add(toolbar.component, BorderLayout.EAST)
        }
    }

    private fun createContent(): JComponent {
        eventList.name = EVENT_LIST_NAME
        eventList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        eventList.emptyText.text = DebugToolsBundle.message("toolwindow.invoke.streaming.empty")
        eventList.cellRenderer = EventListCellRenderer()
        eventList.visibleRowCount = 5
        eventList.addListSelectionListener {
            if (!it.valueIsAdjusting) {
                updateSelectedDetail()
            }
        }

        detailEditor.name = DETAIL_TEXT_NAME
        detailEditor.setOneLineMode(false)
        detailEditor.isViewer = true
        detailEditor.border = JBUI.Borders.empty()
        detailMetadataPanel.name = DETAIL_METADATA_NAME
        detailMetadataPanel.isOpaque = false

        eventListScrollPane = JBScrollPane(eventList).apply {
            name = EVENT_LIST_SCROLL_NAME
            minimumSize = Dimension(0, 0)
            border = JBUI.Borders.customLine(JBColor.border(), 1, 0, 0, 0)
        }

        contentPanel.border = JBUI.Borders.empty()
        contentPanel.add(eventListScrollPane, BorderLayout.CENTER)
        return createViewTabs()
    }

    private fun rebuildContent(showDetail: Boolean) {
        if (detailVisible == showDetail) {
            return
        }
        detailVisible = showDetail
        contentPanel.removeAll()
        if (showDetail) {
            detailSplitter = createDetailSplitter()
            contentPanel.add(detailSplitter, BorderLayout.CENTER)
        } else {
            detailSplitter = null
            contentPanel.add(eventListScrollPane.apply {
                minimumSize = Dimension(0, 0)
                preferredSize = null
            }, BorderLayout.CENTER)
        }
        contentPanel.revalidate()
        contentPanel.repaint()
    }

    private fun createDetailSplitter(): JBSplitter {
        return JBSplitter(true, DETAIL_SPLITTER_PROPORTION).apply {
            name = DETAIL_SPLITTER_NAME
            firstComponent = eventListScrollPane.apply {
                minimumSize = Dimension(0, 0)
                preferredSize = null
            }
            secondComponent = createDetailPanel().apply {
                minimumSize = Dimension(0, 0)
                preferredSize = null
            }
        }
    }

    private fun createDetailPanel(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            name = DETAIL_PANEL_NAME
            isOpaque = false
            minimumSize = Dimension(0, 0)
            add(createDetailHeader(), BorderLayout.NORTH)
            add(createScrollableDetailBody(), BorderLayout.CENTER)
        }
    }

    private fun createDetailHeader(): JComponent {
        val toolbar = ActionManager.getInstance().createActionToolbar(
            STREAMING_RESPONSE_DETAIL_TOOLBAR_PLACE,
            DefaultActionGroup(closeDetailAction),
            true
        ).apply {
            targetComponent = this@StreamingInvokeResponsePanel
        }
        toolbar.component.name = DETAIL_CLOSE_TOOLBAR_NAME

        return JBPanel<JBPanel<*>>(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            add(TitledSeparator(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.title")), BorderLayout.CENTER)
            add(toolbar.component, BorderLayout.EAST)
        }
    }

    private fun createDataPanel(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.emptyTop(8)
            add(JBLabel(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.data")).apply {
                foreground = JBColor.GRAY
                font = font.deriveFont(Font.BOLD)
            }, BorderLayout.NORTH)
            detailDataPanel.name = DETAIL_DATA_PANEL_NAME
            detailDataPanel.isOpaque = false
            detailDataPanel.border = JBUI.Borders.emptyTop(6)
            add(detailDataPanel, BorderLayout.CENTER)
        }
    }

    private fun createScrollableDetailBody(): JComponent {
        val detailBody = JBPanel<JBPanel<*>>(BorderLayout()).apply {
            name = DETAIL_BODY_NAME
            isOpaque = false
            border = JBUI.Borders.emptyTop(8)
            add(detailMetadataPanel, BorderLayout.NORTH)
            add(createDataPanel(), BorderLayout.CENTER)
        }
        detailScrollPane = JBScrollPane(detailBody).apply {
            border = JBUI.Borders.empty()
            viewportBorder = JBUI.Borders.empty()
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
            verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
        }
        return detailScrollPane
    }

    private fun updateSelectedDetail() {
        val selectedIndex = eventList.selectedIndex
        val event = if (selectedIndex < 0) null else events.getElementAt(selectedIndex)
        rebuildContent(event != null)
        rebuildMetadata(event)
        rebuildData(event)
        if (::detailScrollPane.isInitialized) {
            detailScrollPane.verticalScrollBar.value = 0
            detailScrollPane.horizontalScrollBar.value = 0
        }
    }

    private fun closeDetail() {
        eventList.clearSelection()
        rebuildContent(false)
        rebuildMetadata(null)
        rebuildData(null)
    }

    internal fun closeDetailForTest() {
        closeDetail()
    }

    private fun rebuildMetadata(event: StreamingInvokeResponseEvent?) {
        detailMetadataPanel.removeAll()
        if (event != null) {
            event.metadataRows().forEachIndexed { index, row ->
                addMetadataRow(index, row.first, row.second)
            }
        }
        detailMetadataPanel.revalidate()
        detailMetadataPanel.repaint()
    }

    private fun rebuildData(event: StreamingInvokeResponseEvent?) {
        detailDataPanel.removeAll()
        if (event != null) {
            val dataText = event.dataText()
            if (event.useSimpleDataLabel()) {
                detailDataPanel.add(simpleDataLabel.apply {
                    name = DETAIL_SIMPLE_DATA_NAME
                    text = dataText
                    toolTipText = dataText
                    font = Font(Font.MONOSPACED, font.style, font.size)
                }, BorderLayout.NORTH)
            } else {
                detailEditor.text = dataText
                detailEditor.border = JBUI.Borders.empty()
                detailDataPanel.add(detailEditor, BorderLayout.CENTER)
            }
        }
        detailDataPanel.revalidate()
        detailDataPanel.repaint()
    }

    private fun createViewTabs(): JComponent {
        viewTabs.name = VIEW_TABS_NAME
        viewTabs.addTab(DebugToolsBundle.message("toolwindow.invoke.streaming.view.events"), contentPanel)
        viewTabs.addTab(DebugToolsBundle.message("toolwindow.invoke.streaming.view.aggregate"), createAggregateTab())
        if (streamDisplayConfig.defaultView == StreamDefaultView.AGGREGATE) {
            viewTabs.selectedIndex = AGGREGATE_TAB_INDEX
            confirmAggregateView()
        } else {
            viewTabs.selectedIndex = EVENT_TAB_INDEX
        }
        viewTabs.addChangeListener {
            aggregateViewSelected = viewTabs.selectedIndex == AGGREGATE_TAB_INDEX
            if (aggregateViewSelected) {
                aggregateConfirmed = findOptionalChildByName(aggregatePanel, AGGREGATE_RESULT_NAME) != null
            }
            updateSummary()
        }
        return viewTabs
    }

    private fun createAggregateTab(): JComponent {
        aggregatePathField.name = AGGREGATE_PATH_FIELD_NAME

        aggregatePathField.addActionListener { confirmAggregateView() }

        aggregatePanel.name = AGGREGATE_PANEL_NAME
        aggregatePanel.border = JBUI.Borders.empty()
        aggregatePanel.add(createAggregateConfigPanel(), BorderLayout.NORTH)
        return aggregatePanel
    }

    private fun createAggregateResultPanel(): JComponent {
        aggregateResultArea.name = AGGREGATE_RESULT_NAME

        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            border = JBUI.Borders.customLine(JBColor.border(), 1, 0, 0, 0)
            add(JBScrollPane(aggregateResultArea).apply {
                border = JBUI.Borders.empty()
                viewportBorder = JBUI.Borders.empty()
                horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
                verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
            }, BorderLayout.CENTER)
        }
    }

    private fun switchToEventView() {
        viewTabs.selectedIndex = EVENT_TAB_INDEX
    }

    private fun switchToAggregateConfig() {
        viewTabs.selectedIndex = AGGREGATE_TAB_INDEX
    }

    internal fun switchToAggregateConfigForTest() {
        switchToAggregateConfig()
    }

    private fun confirmAggregateView() {
        aggregateViewSelected = true
        aggregateConfirmed = true
        aggregatePath = aggregatePathField.selectedPath()
        aggregatePathField.setPath(aggregatePath)
        if (findOptionalChildByName(aggregatePanel, AGGREGATE_RESULT_NAME) == null) {
            aggregatePanel.add(createAggregateResultPanel(), BorderLayout.CENTER)
        }
        rebuildAggregateResult()
        aggregatePanel.revalidate()
        aggregatePanel.repaint()
        updateSummary()
    }

    private fun createAggregateConfigPanel(): JComponent {
        return panel {
            name = AGGREGATE_CONFIG_PANEL_NAME
            isOpaque = false
            row(DebugToolsBundle.message("toolwindow.invoke.streaming.aggregate.path")) {
                cell(aggregatePathField)
                    .resizableColumn()
                    .align(AlignX.FILL)
                    .comment(DebugToolsBundle.message("main.panel.stream.aggregate.path.comment"))
                button(DebugToolsBundle.message("toolwindow.invoke.streaming.aggregate.confirm")) {
                    confirmAggregateView()
                }.component.name = AGGREGATE_CONFIRM_BUTTON_NAME
            }
        }
    }

    private fun findOptionalChildByName(component: java.awt.Component, name: String): JComponent? {
        if (component is JComponent && component.name == name) {
            return component
        }
        if (component is java.awt.Container) {
            for (child in component.components) {
                val found = findOptionalChildByName(child, name)
                if (found != null) {
                    return found
                }
            }
        }
        return null
    }

    private fun rebuildAggregateResult() {
        aggregateResultArea.text = aggregateText(aggregatePath)
        aggregateResultArea.caretPosition = aggregateResultArea.document.length
    }

    private fun aggregateText(path: String): String {
        return eventItems()
            .filter { it.kind == StreamingInvokeResponseEvent.Kind.NEXT }
            .filter { it.matchesAggregatePath(path) }
            .mapNotNull { it.extractDataPath(path) }
            .joinToString(separator = "")
    }

    private fun eventItems(): Sequence<StreamingInvokeResponseEvent> {
        return (0 until events.size()).asSequence().map { events.getElementAt(it) }
    }

    private fun addMetadataRow(rowIndex: Int, name: String, value: String) {
        val labelConstraints = GridBagConstraints().apply {
            gridx = 0
            gridy = rowIndex
            anchor = GridBagConstraints.NORTHWEST
            insets = JBUI.insets(1, 0, 1, 12)
        }
        val valueConstraints = GridBagConstraints().apply {
            gridx = 1
            gridy = rowIndex
            weightx = 1.0
            fill = GridBagConstraints.HORIZONTAL
            anchor = GridBagConstraints.NORTHWEST
            insets = JBUI.insets(1, 0)
        }
        detailMetadataPanel.add(JBLabel(name).apply {
            foreground = JBColor.GRAY
        }, labelConstraints)
        detailMetadataPanel.add(JBLabel(value).apply {
            toolTipText = value
        }, valueConstraints)
    }

    private fun updateStatus(event: StreamingInvokeResponseEvent) {
        when (event.kind) {
            StreamingInvokeResponseEvent.Kind.NEXT -> {
                if (!finished) {
                    statusLabel.text = DebugToolsBundle.message("toolwindow.invoke.streaming.status.streaming")
                }
            }

            StreamingInvokeResponseEvent.Kind.COMPLETE -> {
                markFinished(DebugToolsBundle.message("toolwindow.invoke.streaming.status.completed"))
            }

            StreamingInvokeResponseEvent.Kind.ERROR -> {
                markFinished(DebugToolsBundle.message("toolwindow.invoke.streaming.status.error"))
            }

            StreamingInvokeResponseEvent.Kind.CANCELLED -> {
                markFinished(DebugToolsBundle.message("toolwindow.invoke.streaming.status.cancelled"))
            }
        }
    }

    private fun markFinished(statusText: String) {
        finished = true
        statusLabel.text = statusText
        stopAction.isEnabled = false
    }

    private fun updateSummary() {
        if (aggregateConfirmed) {
            rebuildAggregateResult()
        }
        summaryLabel.text = summaryText()
    }

    private fun summaryText(): String {
        if (aggregateViewSelected && !aggregateConfirmed) {
            return DebugToolsBundle.message("toolwindow.invoke.streaming.aggregate.pending")
        }
        if (aggregateViewSelected) {
            return DebugToolsBundle.message("toolwindow.invoke.streaming.aggregate.summary", aggregatePath)
        }
        return DebugToolsBundle.message("toolwindow.invoke.streaming.summary", events.size())
    }

    override fun dispose() {
        events.clear()
    }

    private inner class StopStreamingAction : AnAction(
        DebugToolsBundle.message("toolwindow.invoke.streaming.stop"),
        DebugToolsBundle.message("toolwindow.invoke.streaming.stop"),
        AllIcons.Actions.Suspend,
    ) {
        var isEnabled: Boolean = true

        override fun actionPerformed(e: AnActionEvent) {
            if (!isEnabled || finished) {
                return
            }
            cancelStreaming()
        }

        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = isEnabled
        }
    }

    private inner class CloseDetailAction : AnAction(
        DebugToolsBundle.message("toolwindow.invoke.tab.close"),
        DebugToolsBundle.message("toolwindow.invoke.tab.close"),
        AllIcons.Actions.Close,
    ) {
        override fun actionPerformed(e: AnActionEvent) {
            closeDetail()
        }
    }

    companion object {
        const val PANEL_NAME = "streaming-invoke-response-panel"
        const val STATUS_LABEL_NAME = "streaming-invoke-response-status"
        const val TOOLBAR_NAME = "streaming-invoke-response-toolbar"
        const val EVENT_LIST_NAME = "streaming-invoke-response-events"
        const val EVENT_LIST_SCROLL_NAME = "streaming-invoke-response-events-scroll"
        const val VIEW_TABS_NAME = "streaming-invoke-response-view-tabs"
        const val AGGREGATE_CONFIG_PANEL_NAME = "streaming-invoke-response-aggregate-config"
        const val AGGREGATE_PATH_FIELD_NAME = "streaming-invoke-response-aggregate-path"
        const val AGGREGATE_CONFIRM_BUTTON_NAME = "streaming-invoke-response-aggregate-confirm"
        const val AGGREGATE_PANEL_NAME = "streaming-invoke-response-aggregate-panel"
        const val AGGREGATE_RESULT_NAME = "streaming-invoke-response-aggregate-result"
        const val DETAIL_PANEL_NAME = "streaming-invoke-response-detail-panel"
        const val DETAIL_BODY_NAME = "streaming-invoke-response-detail-body"
        const val DETAIL_CLOSE_TOOLBAR_NAME = "streaming-invoke-response-detail-close-toolbar"
        const val DETAIL_DATA_PANEL_NAME = "streaming-invoke-response-detail-data-panel"
        const val DETAIL_SIMPLE_DATA_NAME = "streaming-invoke-response-simple-data"
        const val DETAIL_TEXT_NAME = "streaming-invoke-response-detail"
        const val DETAIL_METADATA_NAME = "streaming-invoke-response-metadata"
        private const val STREAMING_RESPONSE_TOOLBAR_PLACE = "DebugTools.StreamingInvokeResponseToolbar"
        private const val STREAMING_RESPONSE_DETAIL_TOOLBAR_PLACE = "DebugTools.StreamingInvokeResponseDetailToolbar"
        const val DETAIL_SPLITTER_NAME = "streaming-invoke-response-detail-splitter"
        private const val DETAIL_SPLITTER_PROPORTION = 0.45f
        const val EVENT_TAB_INDEX = 0
        const val AGGREGATE_TAB_INDEX = 1
    }
}

/**
 * 使用 IntelliJ 标准 ColoredListCellRenderer 渲染事件行，避免手写选中态和主题颜色。
 */
private class EventListCellRenderer : ColoredListCellRenderer<StreamingInvokeResponseEvent>() {

    override fun customizeCellRenderer(
        list: JList<out StreamingInvokeResponseEvent>,
        value: StreamingInvokeResponseEvent?,
        index: Int,
        selected: Boolean,
        hasFocus: Boolean,
    ) {
        if (value == null) {
            return
        }
        border = JBUI.Borders.empty(5, 8)
        append("#${value.sequence}", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
        append("  ", SimpleTextAttributes.REGULAR_ATTRIBUTES)
        append(value.typeText(), typeAttributes(value))
        append("  ", SimpleTextAttributes.REGULAR_ATTRIBUTES)
        if (!value.event.isNullOrBlank()) {
            append(value.event, SimpleTextAttributes.GRAYED_ATTRIBUTES)
            append("  ", SimpleTextAttributes.REGULAR_ATTRIBUTES)
        }
        append(value.previewText(), SimpleTextAttributes.GRAYED_ATTRIBUTES)
    }

    private fun typeAttributes(event: StreamingInvokeResponseEvent): SimpleTextAttributes {
        if (event.isSse()) {
            return SimpleTextAttributes(SimpleTextAttributes.STYLE_BOLD, JBColor(0x2F6FAD, 0x6AA9E9))
        }
        return when (event.kind) {
            StreamingInvokeResponseEvent.Kind.COMPLETE ->
                SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, JBColor(0x1F8A55, 0x7CCF9A))

            StreamingInvokeResponseEvent.Kind.ERROR ->
                SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, JBColor(0xC75450, 0xF2A7A7))

            StreamingInvokeResponseEvent.Kind.CANCELLED ->
                SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, JBColor(0xA86600, 0xD8A348))

            StreamingInvokeResponseEvent.Kind.NEXT ->
                SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, JBColor(0x4B6EAF, 0x88A8F8))
        }
    }
}

private fun aggregatePathType(path: String): String? {
    if (!path.startsWith("$[")) {
        return null
    }
    val endIndex = path.indexOf(']', startIndex = 2)
    if (endIndex <= 2) {
        return null
    }
    return path.substring(2, endIndex)
}

private fun aggregateDataPath(path: String): String? {
    val scopedType = aggregatePathType(path) ?: return path
    val prefixLength = scopedType.length + 3
    val remainingPath = path.substring(prefixLength)
    return when {
        remainingPath.isEmpty() -> StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH
        remainingPath.startsWith(".") || remainingPath.startsWith("[") ->
            StreamDisplayConfig.DEFAULT_STREAM_AGGREGATE_PATH + remainingPath
        else -> null
    }
}

/**
 * IDEA 端内部使用的流式事件模型，后续 socket 协议包只需要转换成它即可展示。
 */
data class StreamingInvokeResponseEvent(
    val sequence: Long,
    val kind: Kind,
    val receivedAt: LocalTime = LocalTime.now(),
    val data: String? = null,
    val dataClassName: String? = null,
    val event: String? = null,
    val id: String? = null,
    val retry: String? = null,
    val comment: String? = null,
    val throwable: String? = null,
) {
    enum class Kind {
        NEXT,
        COMPLETE,
        ERROR,
        CANCELLED,
    }

    fun isSse(): Boolean {
        return event != null || id != null || retry != null || comment != null
    }

    fun typeText(): String {
        return if (isSse()) {
            "SSE"
        } else {
            kind.name
        }
    }

    fun previewText(): String {
        return when (kind) {
            Kind.NEXT -> data.orEmpty()
            Kind.COMPLETE -> DebugToolsBundle.message("toolwindow.invoke.streaming.status.completed")
            Kind.ERROR -> throwable ?: DebugToolsBundle.message("toolwindow.invoke.streaming.status.error")
            Kind.CANCELLED -> DebugToolsBundle.message("toolwindow.invoke.streaming.status.cancelled")
        }
    }

    fun metadataRows(): List<Pair<String, String>> {
        return buildList {
            add(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.time") to receivedTimeText())
            add(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.sequence") to sequence.toString())
            add(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.type") to typeText())
            if (!event.isNullOrBlank()) add("event" to event)
            if (!id.isNullOrBlank()) add("id" to id)
            if (!retry.isNullOrBlank()) add("retry" to retry)
            if (!comment.isNullOrBlank()) add("comment" to comment)
            if (!dataClassName.isNullOrBlank()) {
                add(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.class") to dataClassName)
            }
            if (!throwable.isNullOrBlank()) {
                add(DebugToolsBundle.message("toolwindow.invoke.streaming.detail.throwable") to throwable)
            }
        }
    }

    fun dataText(): String {
        return if (data.isNullOrBlank()) {
            previewText()
        } else {
            prettyData(data)
        }
    }

    fun useSimpleDataLabel(): Boolean {
        val rawData = data ?: return kind != Kind.NEXT
        return !rawData.contains('\n') &&
                rawData.length <= SIMPLE_DATA_LABEL_MAX_LENGTH &&
                !looksLikeJsonContainer(rawData)
    }

    fun detailText(): String {
        return buildString {
            metadataRows().forEach { row ->
                append(row.first).append(": ").append(row.second).append('\n')
            }
            append('\n').append("data").append(':').append('\n')
            append(dataText())
        }
    }

    fun extractDataPath(path: String): String? {
        val dataPath = aggregateDataPath(path) ?: return null
        val rawData = data?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val parsed = DebugToolsJsonUtils.parse(rawData)
            val value = parsed.getByPath(dataPath) ?: return null
            if (value is CharSequence) value.toString() else DebugToolsJsonUtils.toJsonStr(value)
        }.getOrNull()
    }

    fun matchesAggregatePath(path: String): Boolean {
        val scopedType = aggregatePathType(path) ?: return true
        return aggregateType() == scopedType
    }

    fun aggregateType(): String {
        return event?.takeIf { it.isNotBlank() } ?: kind.name
    }

    private fun receivedTimeText(): String {
        return TIME_FORMATTER.format(receivedAt)
    }

    private fun prettyData(text: String): String {
        return if (StringUtil.isEmptyOrSpaces(text)) {
            text
        } else {
            runCatching { DebugToolsJsonUtils.pretty(text) }.getOrDefault(text)
        }
    }

    private fun looksLikeJsonContainer(text: String): Boolean {
        val trimmed = text.trim()
        return (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                (trimmed.startsWith("[") && trimmed.endsWith("]"))
    }

    companion object {
        private const val SIMPLE_DATA_LABEL_MAX_LENGTH = 120
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

        fun next(
            sequence: Long,
            data: String?,
            dataClassName: String? = null,
            receivedAt: LocalTime = LocalTime.now(),
        ): StreamingInvokeResponseEvent {
            return StreamingInvokeResponseEvent(
                sequence = sequence,
                kind = Kind.NEXT,
                receivedAt = receivedAt,
                data = data,
                dataClassName = dataClassName,
            )
        }

        fun sse(
            sequence: Long,
            event: String?,
            id: String?,
            retry: String?,
            data: String?,
            dataClassName: String? = null,
            comment: String? = null,
            receivedAt: LocalTime = LocalTime.now(),
        ): StreamingInvokeResponseEvent {
            return StreamingInvokeResponseEvent(
                sequence = sequence,
                kind = Kind.NEXT,
                receivedAt = receivedAt,
                data = data,
                dataClassName = dataClassName,
                event = event,
                id = id,
                retry = retry,
                comment = comment,
            )
        }
    }
}
