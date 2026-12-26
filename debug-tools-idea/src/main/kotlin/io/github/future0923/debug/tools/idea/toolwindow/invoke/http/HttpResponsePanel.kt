package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.ScrollPaneConstants
import javax.swing.table.DefaultTableModel

/**
 * 展示 HTTP 请求执行结果，包括响应摘要、响应明细和最终发送请求。
 */
class HttpResponsePanel(
    private val project: Project,
    request: ControllerHttpRequest,
    response: ControllerHttpResponse,
) : JBPanel<HttpResponsePanel>(BorderLayout()), Disposable {

    init {
        isOpaque = true
        add(createHttpResponseSummary(response), BorderLayout.NORTH)
        add(createHttpResponseTabs(request, response), BorderLayout.CENTER)
    }

    private fun createHttpResponseTabs(request: ControllerHttpRequest, response: ControllerHttpResponse): JComponent {
        return JBTabbedPane().apply {
            name = HTTP_RESPONSE_TABS_NAME
            isOpaque = true
            minimumSize = Dimension(0, 0)
            addTab(
                DebugToolsBundle.message("toolwindow.invoke.http.preview.body"),
                createHttpResponseBodyPanel(formatResponseBody(response), response.headers),
            )
            addTab(
                DebugToolsBundle.message("toolwindow.invoke.http.preview.headers"),
                createResponseHeaderPanel(response.headers),
            )
            addTab(
                DebugToolsBundle.message("toolwindow.invoke.http.actual.request"),
                createActualRequestPanel(request),
            )
        }
    }

    private fun createHttpResponseSummary(response: ControllerHttpResponse): JComponent {
        return JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.CENTER, JBUI.scale(8), 0)).apply {
            name = HTTP_RESPONSE_SUMMARY_NAME
            isOpaque = true
            border = JBUI.Borders.empty(4, 8, 0, 8)
            addHttpResponseSummaryItem(
                DebugToolsBundle.message("toolwindow.invoke.http.response.status"),
                response.statusCode?.toString() ?: "-",
                HTTP_RESPONSE_STATUS_NAME,
                httpResponseStatusColor(response.statusCode),
            )
            addHttpResponseSummaryItem(
                DebugToolsBundle.message("toolwindow.invoke.http.response.time"),
                "${response.durationMillis}ms",
                HTTP_RESPONSE_TIME_NAME,
                httpResponseTimeColor(response.durationMillis),
            )
            addHttpResponseSummaryItem(
                DebugToolsBundle.message("toolwindow.invoke.http.response.size"),
                formatHttpBodySize(response.body),
                HTTP_RESPONSE_SIZE_NAME,
                HTTP_RESPONSE_SUCCESS_COLOR,
            )
        }
    }

    private fun JPanel.addHttpResponseSummaryItem(labelText: String, valueText: String, valueName: String, valueColor: Color) {
        add(JLabel(labelText).apply {
            foreground = TARGET_TEXT_COLOR
        })
        add(JLabel(valueText).apply {
            name = valueName
            foreground = valueColor
        })
    }

    private fun createHttpTextPanel(text: String, componentName: String): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.empty(4, 10, 0, 10)
            minimumSize = Dimension(0, 0)
            add(createHttpResponseTextScrollPane(text, componentName), BorderLayout.CENTER)
        }
    }

    private fun createHttpResponseBodyPanel(text: String, headers: Map<String, List<String>>): JComponent {
        val viewer = HttpResponseBodyViewer(project, text, headers)
        Disposer.register(this, viewer)
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            minimumSize = Dimension(0, 0)
            add(viewer, BorderLayout.CENTER)
        }
    }

    private fun createResponseHeaderPanel(headers: Map<String, List<String>>): JComponent {
        val rows = headers.entries
            .filter { (key, _) -> !key.isNullOrBlank() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
            .map { (key, values) -> key to values.joinToString() }
        return createHeaderTablePanel(rows, HTTP_RESPONSE_HEADER_TABLE_NAME, DebugToolsBundle.message("toolwindow.invoke.http.empty.header"))
    }

    private fun createActualRequestPanel(request: ControllerHttpRequest): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            name = HTTP_ACTUAL_REQUEST_PANEL_NAME
            isOpaque = true
            border = JBUI.Borders.empty(10, 18, 8, 18)
            minimumSize = Dimension(0, 0)

            val content = JBPanel<JBPanel<*>>().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = true
                minimumSize = Dimension(0, 0)
                add(sectionTitle(DebugToolsBundle.message("toolwindow.invoke.http.actual.request.url")))
                add(actualRequestUrlRow(request))
                add(Box.createVerticalStrut(JBUI.scale(12)))
                add(sectionTitle(DebugToolsBundle.message("toolwindow.invoke.http.preview.headers")))
                add(createHeaderTablePanel(request.actualRequestHeaders().toSortedMap(String.CASE_INSENSITIVE_ORDER).toList(), HTTP_ACTUAL_REQUEST_HEADER_TABLE_NAME))
                add(Box.createVerticalStrut(JBUI.scale(12)))
                add(actualRequestBodyTitle(request))
                add(createActualRequestBodyPanel(request))
            }
            add(content, BorderLayout.NORTH)
        }
    }

    private fun createActualRequestBodyPanel(request: ControllerHttpRequest): JComponent {
        if (request.formDataItems.isNotEmpty()) {
            val rows = request.formDataItems.map { item ->
                item.key.orEmpty() to actualRequestFormDataValue(item.valueType, item.value.orEmpty())
            }
            return createHeaderTablePanel(
                rows,
                HTTP_ACTUAL_REQUEST_BODY_TABLE_NAME,
                DebugToolsBundle.message("toolwindow.invoke.http.empty.body"),
            )
        }
        return createHttpResponseTextScrollPane(actualRequestBodyText(request), HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME)
    }

    private fun actualRequestFormDataValue(valueType: HttpFormDataValueType, value: String): String {
        if (valueType != HttpFormDataValueType.FILE) {
            return value
        }
        val path = Path.of(value)
        val size = runCatching {
            if (Files.isRegularFile(path)) formatHttpSize(Files.size(path).toDouble()) else null
        }.getOrNull()
        return buildString {
            append(path.fileName?.toString().orEmpty())
            if (size != null) {
                append(" (").append(size).append(")")
            }
            if (value.isNotBlank()) {
                append(" - ").append(value)
            }
        }
    }

    private fun createHeaderTablePanel(
        rows: List<Pair<String, String>>,
        tableName: String,
        emptyText: String = DebugToolsBundle.message("toolwindow.invoke.http.empty.header"),
    ): JComponent {
        if (rows.isEmpty()) {
            return createEmptyHttpInfoPanel(emptyText, tableName)
        }
        val model = object : DefaultTableModel(
            rows.map { arrayOf<Any>(it.first, it.second) }.toTypedArray(),
            arrayOf(
                DebugToolsBundle.message("common.key"),
                DebugToolsBundle.message("common.value"),
            ),
        ) {
            override fun isCellEditable(row: Int, column: Int): Boolean = false
        }
        val table = JBTable(model).apply {
            name = tableName
            isOpaque = true
            rowHeight = JBUI.scale(24)
            fillsViewportHeight = false
            autoCreateRowSorter = false
            rowSelectionAllowed = false
            columnSelectionAllowed = false
            cellSelectionEnabled = false
            showVerticalLines = true
            showHorizontalLines = true
            intercellSpacing = Dimension(0, 0)
            gridColor = HTTP_TABLE_LIGHT_SEPARATOR_COLOR
            selectionBackground = background
            selectionForeground = foreground
            isFocusable = false
            tableHeader.reorderingAllowed = false
            tableHeader.resizingAllowed = true
            tableHeader.background = background
            tableHeader.border = JBUI.Borders.customLine(HTTP_TABLE_LIGHT_SEPARATOR_COLOR, 0, 0, 1, 0)
            minimumSize = Dimension(0, 0)
        }
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            isOpaque = true
            border = JBUI.Borders.empty(2, 0, 0, 0)
            alignmentX = LEFT_ALIGNMENT
            minimumSize = Dimension(0, 0)
            val tableHeight = table.tableHeader.preferredSize.height + table.rowHeight * rows.size
            add(JBScrollPane(table).apply {
                isOpaque = true
                viewport.isOpaque = true
                border = JBUI.Borders.empty()
                preferredSize = Dimension(0, tableHeight)
                maximumSize = Dimension(Int.MAX_VALUE, tableHeight)
                minimumSize = Dimension(0, 0)
                horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
                verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER
            }, BorderLayout.NORTH)
        }
    }

    private fun createEmptyHttpInfoPanel(text: String, componentName: String): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout()).apply {
            name = componentName
            isOpaque = true
            border = JBUI.Borders.empty(4, 10, 0, 10)
            alignmentX = LEFT_ALIGNMENT
            add(JLabel(text).apply {
                foreground = JBColor.GRAY
            }, BorderLayout.WEST)
        }
    }

    private fun sectionTitle(text: String): JLabel {
        return JLabel(text).apply {
            alignmentX = LEFT_ALIGNMENT
            foreground = TARGET_TEXT_COLOR
            border = JBUI.Borders.empty(0, 0, 6, 0)
        }
    }

    private fun actualRequestUrlRow(request: ControllerHttpRequest): JComponent {
        val row = JBPanel<JBPanel<*>>(
            FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0),
        ).apply {
            isOpaque = true
            background = HTTP_INFO_ROW_BACKGROUND
            border = JBUI.Borders.empty(8, 10)

            add(JLabel(request.method.name).apply {
                name = HTTP_ACTUAL_REQUEST_URL_METHOD_NAME
                foreground = HTTP_RESPONSE_SUCCESS_COLOR
                font = font.deriveFont(Font.BOLD)
            })

            add(JLabel(request.url).apply {
                name = HTTP_ACTUAL_REQUEST_URL_TEXT_NAME
                foreground = TARGET_TEXT_COLOR
            })
        }

        return JBScrollPane(row).apply {
            border = JBUI.Borders.empty()
            alignmentX = LEFT_ALIGNMENT
            verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
            horizontalScrollBar.unitIncrement = JBUI.scale(16)

            val height = row.preferredSize.height +
                    horizontalScrollBar.preferredSize.height
            preferredSize = Dimension(0, height)
            maximumSize = Dimension(Int.MAX_VALUE, height)
        }
    }

    private fun actualRequestBodyTitle(request: ControllerHttpRequest): JComponent {
        val contentType = request.actualRequestHeaders().entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value
        return JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
            isOpaque = true
            alignmentX = LEFT_ALIGNMENT
            border = JBUI.Borders.emptyTop(2)
            add(sectionTitle(DebugToolsBundle.message("toolwindow.invoke.http.preview.body")))
            contentType?.takeIf { it.isNotBlank() }?.let { value ->
                add(JLabel(value).apply {
                    name = HTTP_ACTUAL_REQUEST_BODY_CONTENT_TYPE_NAME
                    foreground = JBColor.GRAY
                })
            }
        }
    }

    private fun actualRequestBodyText(request: ControllerHttpRequest): String {
        return request.body.takeIf { it.isNotBlank() }
            ?: DebugToolsBundle.message("toolwindow.invoke.http.empty.body")
    }

    private fun createHttpResponseTextScrollPane(text: String, componentName: String): JBScrollPane {
        val textArea = JBTextArea(text).apply {
            name = componentName
            isEditable = false
            isOpaque = false
            lineWrap = false
            wrapStyleWord = false
            border = JBUI.Borders.empty(4, 10, 0, 10)
            foreground = TARGET_TEXT_COLOR
            font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
            minimumSize = Dimension(0, 0)
        }
        return JBScrollPane(textArea).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            viewport.isOpaque = false
            border = JBUI.Borders.empty()
            minimumSize = Dimension(0, 0)
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
            verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
        }
    }

    private fun formatResponseBody(response: ControllerHttpResponse): String {
        response.body.takeIf { it.isNotBlank() }?.let { return it }
        response.errorMessage?.takeIf { it.isNotBlank() }?.let { error ->
            return "${DebugToolsBundle.message("toolwindow.invoke.http.response.error")} $error"
        }
        return DebugToolsBundle.message("toolwindow.invoke.http.empty.body")
    }

    override fun dispose() {
        removeAll()
    }

    companion object {
        const val HTTP_RESPONSE_TEXT_NAME = "method-http-response-text"
        const val HTTP_RESPONSE_SUMMARY_NAME = "method-http-response-summary"
        const val HTTP_RESPONSE_TABS_NAME = "method-http-response-tabs"
        const val HTTP_RESPONSE_STATUS_NAME = "method-http-response-status"
        const val HTTP_RESPONSE_DURATION_NAME = "method-http-response-duration"
        const val HTTP_RESPONSE_TIME_NAME = "method-http-response-time"
        const val HTTP_RESPONSE_SIZE_NAME = "method-http-response-size"
        const val HTTP_RESPONSE_BODY_TEXT_NAME = "method-http-response-body-text"
        const val HTTP_RESPONSE_BODY_VIEWER_NAME = "method-http-response-body-viewer"
        const val HTTP_RESPONSE_BODY_PRETTY_NAME = "method-http-response-body-pretty"
        const val HTTP_RESPONSE_BODY_RAW_NAME = "method-http-response-body-raw"
        const val HTTP_RESPONSE_BODY_FORMAT_NAME = "method-http-response-body-format"
        const val HTTP_RESPONSE_BODY_JSON_EDITOR_NAME = "method-http-response-body-json-editor"
        const val HTTP_RESPONSE_BODY_TEXT_EDITOR_NAME = "method-http-response-body-text-editor"
        const val HTTP_RESPONSE_BODY_XML_EDITOR_NAME = "method-http-response-body-xml-editor"
        const val HTTP_RESPONSE_BODY_HTML_PREVIEW_NAME = "method-http-response-body-html-preview"
        const val HTTP_RESPONSE_BODY_VIEWER_MODE_PROPERTY = "method-http-response-body-viewer-mode"
        const val HTTP_RESPONSE_HEADER_TEXT_NAME = "method-http-response-header-text"
        const val HTTP_ACTUAL_REQUEST_TEXT_NAME = "method-http-actual-request-text"
        const val HTTP_RESPONSE_HEADER_TABLE_NAME = "method-http-response-header-table"
        const val HTTP_ACTUAL_REQUEST_PANEL_NAME = "method-http-actual-request-panel"
        const val HTTP_ACTUAL_REQUEST_URL_METHOD_NAME = "method-http-actual-request-url-method"
        const val HTTP_ACTUAL_REQUEST_URL_TEXT_NAME = "method-http-actual-request-url-text"
        const val HTTP_ACTUAL_REQUEST_HEADER_TABLE_NAME = "method-http-actual-request-header-table"
        const val HTTP_ACTUAL_REQUEST_BODY_TEXT_NAME = "method-http-actual-request-body-text"
        const val HTTP_ACTUAL_REQUEST_BODY_TABLE_NAME = "method-http-actual-request-body-table"
        const val HTTP_ACTUAL_REQUEST_BODY_CONTENT_TYPE_NAME = "method-http-actual-request-body-content-type"

        val TARGET_TEXT_COLOR: JBColor = JBColor(0x111827, 0xD8DCE5)
        val HTTP_RESPONSE_SUCCESS_COLOR: JBColor = JBColor(0x1F9D55, 0x6AAB73)
        val HTTP_RESPONSE_WARNING_COLOR: JBColor = JBColor(0xB76E00, 0xD99A2B)
        val HTTP_INFO_ROW_BACKGROUND: JBColor = JBColor(0xF7F8FA, 0x2B2D31)
        val HTTP_TABLE_LIGHT_SEPARATOR_COLOR: JBColor = JBColor(0xEEF0F4, 0x2A2D33)
        private const val HTTP_BODY_SIZE_UNIT = 1024.0

        fun httpResponseStatusColor(statusCode: Int?): Color {
            return when {
                statusCode == null -> JBColor.RED
                statusCode in 200..299 -> HTTP_RESPONSE_SUCCESS_COLOR
                statusCode in 300..399 -> HTTP_RESPONSE_WARNING_COLOR
                else -> JBColor.RED
            }
        }

        fun httpResponseTimeColor(durationMillis: Long): Color {
            return when {
                durationMillis < 1000 -> HTTP_RESPONSE_SUCCESS_COLOR
                durationMillis < 3000 -> HTTP_RESPONSE_WARNING_COLOR
                else -> JBColor.RED
            }
        }

        fun formatHttpBodySize(body: String): String {
            val bytes = body.toByteArray(StandardCharsets.UTF_8).size.toDouble()
            return formatHttpSize(bytes)
        }

        fun formatHttpSize(bytes: Double): String {
            return when {
                bytes < HTTP_BODY_SIZE_UNIT -> String.format(Locale.US, "%.2fB", bytes)
                bytes < HTTP_BODY_SIZE_UNIT * HTTP_BODY_SIZE_UNIT ->
                    String.format(Locale.US, "%.2fKB", bytes / HTTP_BODY_SIZE_UNIT)

                else -> String.format(Locale.US, "%.2fMB", bytes / HTTP_BODY_SIZE_UNIT / HTTP_BODY_SIZE_UNIT)
            }
        }
    }
}
