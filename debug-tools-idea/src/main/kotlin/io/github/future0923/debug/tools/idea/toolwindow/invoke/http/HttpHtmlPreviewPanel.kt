package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.JBUI
import java.awt.Dimension
import javax.swing.JEditorPane
import javax.swing.ScrollPaneConstants

/**
 * HTTP HTML 响应预览组件，集中维护 Swing HTML 预览和滚动容器配置。
 */
class HttpHtmlPreviewPanel : JBScrollPane() {

    private val preview = JEditorPane().apply {
        name = HttpResponsePanel.HTTP_RESPONSE_BODY_HTML_PREVIEW_NAME
        contentType = HTML_CONTENT_TYPE
        isEditable = false
        isOpaque = true
        border = JBUI.Borders.empty(8, 10)
    }

    init {
        setViewportView(preview)
        isOpaque = true
        viewport.isOpaque = true
        border = JBUI.Borders.empty()
        minimumSize = Dimension(0, 0)
        horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
        verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
    }

    fun setHtml(text: String) {
        // Swing HTML 预览只做简单渲染，不执行脚本，Raw 模式保留真实响应源码。
        preview.text = text
        preview.caretPosition = 0
    }

    companion object {
        private const val HTML_CONTENT_TYPE = "text/html"
    }
}
