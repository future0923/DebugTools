package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBPanel
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import io.github.future0923.debug.tools.idea.ui.editor.TextEditor
import io.github.future0923.debug.tools.idea.ui.editor.XmlBodyEditor
import java.awt.CardLayout

/**
 * 管理 HTTP Body 的 json/text/xml 三种文本编辑器及模式切换时的内容同步。
 */
class HttpTextBodyEditorPanel(
    project: Project,
) : JBPanel<HttpTextBodyEditorPanel>(CardLayout()) {

    val jsonEditor: JsonEditor = JsonEditor(project, "").apply { name = BODY_JSON_EDITOR_NAME }
    val textEditor: TextEditor = TextEditor(project, "").apply { name = BODY_TEXT_EDITOR_NAME }
    val xmlEditor: XmlBodyEditor = XmlBodyEditor(project, "").apply { name = BODY_XML_EDITOR_NAME }

    init {
        add(jsonEditor, ControllerHttpBodyMode.JSON.name)
        add(textEditor, ControllerHttpBodyMode.TEXT.name)
        add(xmlEditor, ControllerHttpBodyMode.XML.name)
    }

    fun addDocumentChangeListener(parentDisposable: Disposable, onChanged: () -> Unit) {
        listOf(jsonEditor, textEditor, xmlEditor).forEach { editor ->
            editor.document.addDocumentListener(object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) = onChanged()
            }, parentDisposable)
        }
    }

    fun setBodyText(mode: ControllerHttpBodyMode, body: String) {
        when (mode) {
            ControllerHttpBodyMode.JSON -> jsonEditor.setHttpBodyText(body)
            ControllerHttpBodyMode.TEXT -> textEditor.setText(body)
            ControllerHttpBodyMode.XML -> xmlEditor.setRawText(body)
            else -> Unit
        }
    }

    fun clear() {
        jsonEditor.setRawText("")
        textEditor.setText("")
        xmlEditor.setRawText("")
    }

    fun syncText(fromMode: ControllerHttpBodyMode, toMode: ControllerHttpBodyMode) {
        if (!fromMode.isTextualBodyMode() || !toMode.isTextualBodyMode() || fromMode == toMode) {
            return
        }
        setBodyText(toMode, text(fromMode))
    }

    fun showMode(mode: ControllerHttpBodyMode) {
        if (mode.isTextualBodyMode()) {
            (layout as CardLayout).show(this, mode.name)
        }
    }

    fun inferredMode(): ControllerHttpBodyMode {
        val text = text()
        return if (text.isBlank()) ControllerHttpBodyMode.NONE else ControllerHttpBody.inferredTextual(text).mode
    }

    fun body(mode: ControllerHttpBodyMode): ControllerHttpBody {
        return when (mode) {
            ControllerHttpBodyMode.JSON -> ControllerHttpBody.json(jsonEditor.text.takeIf { it.isNotBlank() } ?: "")
            ControllerHttpBodyMode.TEXT -> ControllerHttpBody.text(textEditor.text.takeIf { it.isNotBlank() } ?: "")
            ControllerHttpBodyMode.XML -> ControllerHttpBody.xml(xmlEditor.text.takeIf { it.isNotBlank() } ?: "")
            else -> ControllerHttpBody.none()
        }
    }

    fun text(mode: ControllerHttpBodyMode? = null): String {
        return when (mode) {
            ControllerHttpBodyMode.JSON -> jsonEditor.text
            ControllerHttpBodyMode.TEXT -> textEditor.text
            ControllerHttpBodyMode.XML -> xmlEditor.text
            else -> listOf(jsonEditor.text, textEditor.text, xmlEditor.text)
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
        }
    }

    private fun JsonEditor.setHttpBodyText(body: String) {
        val text = body.ifBlank { "{}" }
        if (DebugToolsJsonUtils.isTypeJSON(text)) {
            setText(text)
        } else {
            setRawText(text)
        }
    }

    private fun ControllerHttpBodyMode.isTextualBodyMode(): Boolean {
        return this == ControllerHttpBodyMode.JSON ||
                this == ControllerHttpBodyMode.TEXT ||
                this == ControllerHttpBodyMode.XML
    }

    companion object {
        const val BODY_JSON_EDITOR_NAME = "method-http-body-json-editor"
        const val BODY_TEXT_EDITOR_NAME = "method-http-body-text-editor"
        const val BODY_XML_EDITOR_NAME = "method-http-body-xml-editor"
    }
}
