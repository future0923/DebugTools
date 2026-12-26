package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.openapi.Disposable
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBRadioButton
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import io.github.future0923.debug.tools.idea.ui.editor.TextEditor
import io.github.future0923.debug.tools.idea.ui.editor.XmlBodyEditor
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Dimension
import java.awt.FlowLayout
import javax.swing.ButtonGroup
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JRadioButton

/**
 * HTTP 响应 Body 查看器，提供 Pretty/Raw 与 JSON/Text/XML/HTML 展示格式。
 */
class HttpResponseBodyViewer(
    private val project: Project,
    private val rawBody: String,
    responseHeaders: Map<String, List<String>>,
) : JBPanel<HttpResponseBodyViewer>(BorderLayout()), Disposable {

    private val prettyButton = createModeButton(
        HttpResponseBodyViewerMode.PRETTY,
        HttpResponsePanel.HTTP_RESPONSE_BODY_PRETTY_NAME,
        DebugToolsBundle.message("toolwindow.invoke.http.response.body.pretty"),
    )
    private val rawButton = createModeButton(
        HttpResponseBodyViewerMode.RAW,
        HttpResponsePanel.HTTP_RESPONSE_BODY_RAW_NAME,
        DebugToolsBundle.message("toolwindow.invoke.http.response.body.raw"),
    )
    private val formatBox = ComboBox(HttpResponseBodyFormat.values()).apply {
        name = HttpResponsePanel.HTTP_RESPONSE_BODY_FORMAT_NAME
        selectedItem = inferFormat(rawBody, responseHeaders)
        isFocusable = false
        addActionListener { refreshBody() }
    }
    private val jsonEditor = JsonEditor(project, "").apply {
        name = HttpResponsePanel.HTTP_RESPONSE_BODY_JSON_EDITOR_NAME
        isViewer = true
    }
    private val textEditor = TextEditor(project, "").apply {
        name = HttpResponsePanel.HTTP_RESPONSE_BODY_TEXT_EDITOR_NAME
        isViewer = true
    }
    private val xmlEditor = XmlBodyEditor(project, "").apply {
        name = HttpResponsePanel.HTTP_RESPONSE_BODY_XML_EDITOR_NAME
        isViewer = true
    }
    private val htmlPreviewPanel = HttpHtmlPreviewPanel()
    private val editorCards = JBPanel<JBPanel<*>>(CardLayout()).apply {
        minimumSize = Dimension(0, 0)
        add(jsonEditor, HttpResponseBodyFormat.JSON.name)
        add(textEditor, HttpResponseBodyFormat.TEXT.name)
        add(xmlEditor, HttpResponseBodyFormat.XML.name)
        add(htmlPreviewPanel, HttpResponseBodyFormat.HTML.name)
    }
    private var viewerMode = HttpResponseBodyViewerMode.PRETTY

    init {
        name = HttpResponsePanel.HTTP_RESPONSE_BODY_VIEWER_NAME
        isOpaque = true
        minimumSize = Dimension(0, 0)
        add(createToolbar(), BorderLayout.NORTH)
        add(editorCards, BorderLayout.CENTER)
        prettyButton.isSelected = true
        refreshBody()
    }

    private fun createToolbar(): JComponent {
        val group = ButtonGroup().apply {
            add(prettyButton)
            add(rawButton)
        }
        return JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0)).apply {
            isOpaque = true
            border = JBUI.Borders.empty(6, 10, 6, 10)
            add(prettyButton)
            add(rawButton)
            add(formatBox)
        }
    }

    private fun createModeButton(mode: HttpResponseBodyViewerMode, componentName: String, text: String): JRadioButton {
        return JBRadioButton(text).apply {
            name = componentName
            putClientProperty(HttpResponsePanel.HTTP_RESPONSE_BODY_VIEWER_MODE_PROPERTY, mode)
            isOpaque = false
            addActionListener {
                viewerMode = mode
                refreshBody()
            }
        }
    }

    private fun refreshBody() {
        formatBox.isVisible = viewerMode == HttpResponseBodyViewerMode.PRETTY
        if (viewerMode == HttpResponseBodyViewerMode.RAW) {
            textEditor.setText(rawBody)
            (editorCards.layout as CardLayout).show(editorCards, HttpResponseBodyFormat.TEXT.name)
            return
        }
        val format = formatBox.selectedItem as? HttpResponseBodyFormat ?: HttpResponseBodyFormat.TEXT
        val text = bodyText(format)
        when (format) {
            HttpResponseBodyFormat.JSON -> {
                if (DebugToolsJsonUtils.isTypeJSON(rawBody)) {
                    jsonEditor.setText(text)
                } else {
                    jsonEditor.setRawText(text)
                }
            }
            HttpResponseBodyFormat.TEXT -> textEditor.setText(text)
            HttpResponseBodyFormat.XML -> xmlEditor.setRawText(text)
            HttpResponseBodyFormat.HTML -> htmlPreviewPanel.setHtml(text)
        }
        (editorCards.layout as CardLayout).show(editorCards, format.name)
    }

    private fun bodyText(format: HttpResponseBodyFormat): String {
        return when (format) {
            HttpResponseBodyFormat.JSON -> {
                if (DebugToolsJsonUtils.isTypeJSON(rawBody)) DebugToolsJsonUtils.toJsonPrettyStr(rawBody) else rawBody
            }
            HttpResponseBodyFormat.TEXT -> rawBody
            HttpResponseBodyFormat.XML -> rawBody
            HttpResponseBodyFormat.HTML -> rawBody
        }
    }

    override fun dispose() {
        removeAll()
    }

    companion object {
        private fun inferFormat(body: String, headers: Map<String, List<String>>): HttpResponseBodyFormat {
            val trimmed = body.trimStart()
            return when {
                DebugToolsJsonUtils.isTypeJSON(body) -> HttpResponseBodyFormat.JSON
                isHtmlContentType(headers) -> HttpResponseBodyFormat.HTML
                isHtmlBody(trimmed) -> HttpResponseBodyFormat.HTML
                trimmed.startsWith("<") -> HttpResponseBodyFormat.XML
                else -> HttpResponseBodyFormat.TEXT
            }
        }

        private fun isHtmlContentType(headers: Map<String, List<String>>): Boolean {
            return headers.entries.any { (key, values) ->
                key.equals("Content-Type", ignoreCase = true) &&
                        values.any { value -> value.lowercase().contains("text/html") }
            }
        }

        private fun isHtmlBody(trimmedBody: String): Boolean {
            val lower = trimmedBody.lowercase()
            return lower.startsWith("<!doctype html") ||
                    lower.startsWith("<html") ||
                    lower.startsWith("<head") ||
                    lower.startsWith("<body")
        }
    }
}

enum class HttpResponseBodyViewerMode {
    PRETTY,
    RAW,
}

enum class HttpResponseBodyFormat(private val messageKey: String) {
    JSON("toolwindow.invoke.http.body.json"),
    TEXT("toolwindow.invoke.http.body.text"),
    XML("toolwindow.invoke.http.body.xml"),
    HTML("toolwindow.invoke.http.body.html");

    override fun toString(): String = DebugToolsBundle.message(messageKey)
}
