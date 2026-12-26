package io.github.future0923.debug.tools.idea.toolwindow.invoke.http

import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.components.JBPanel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.text.ExpandTextFieldPanel
import io.github.future0923.debug.tools.idea.ui.text.TextField
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import javax.swing.JComponent
import javax.swing.JSpinner
import javax.swing.ScrollPaneConstants
import javax.swing.SpinnerNumberModel
import javax.swing.border.LineBorder
import javax.swing.text.DefaultFormatter

/**
 * HTTP 转换模式下的目标地址区域，封装端口、context path 和 URL 预览控件。
 */
class HttpTargetPanel(
    private val project: com.intellij.openapi.project.Project,
    private val parentDisposable: com.intellij.openapi.Disposable,
    private val onTargetChanged: () -> Unit,
) {

    private val schemeComboBox: ComboBox<String> = createHttpSchemeComboBox()
    private val hostPanel: ExpandTextFieldPanel = createHttpTargetField(
        name = HTTP_HOST_FIELD_NAME,
        text = "",
        tooltipKey = "toolwindow.invoke.http.host",
        placeholderKey = "toolwindow.invoke.http.host.placeholder",
        width = HTTP_HOST_FIELD_WIDTH,
    )
    private val hostField: TextField = hostPanel.textField as TextField
    private val portSpinner: JSpinner = createHttpPortSpinner()
    private val contextPathPanel: ExpandTextFieldPanel = createHttpTargetField(
        name = HTTP_CONTEXT_PATH_FIELD_NAME,
        text = "",
        tooltipKey = "toolwindow.invoke.http.context.path",
        placeholderKey = "toolwindow.invoke.http.context.path.placeholder",
    )
    private val contextPathField: TextField = contextPathPanel.textField as TextField
    private val urlField: JBTextField = createTargetDisplayField("").apply {
        name = HTTP_URL_FIELD_NAME
    }

    fun createTargetControlsRow(): JComponent {
        return JBPanel<JBPanel<*>>(BorderLayout(JBUI.scale(8), 0)).apply {
            name = HTTP_TARGET_CONTROLS_NAME
            isOpaque = true
            maximumSize = Dimension(Int.MAX_VALUE, TARGET_FIELD_HEIGHT)
            preferredSize = Dimension(0, TARGET_FIELD_HEIGHT)
            add(createBaseUrlControls(), BorderLayout.WEST)
            add(contextPathPanel, BorderLayout.CENTER)
        }
    }

    fun createUrlRow(actionColumn: JComponent): JComponent {
        val urlScrollPane = JBScrollPane(urlField).apply {
            border = JBUI.Borders.empty()
            verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER
            horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
            horizontalScrollBar.unitIncrement = JBUI.scale(16)

            isOverlappingScrollBar = true

            minimumSize = Dimension(0, RUN_BUTTON_SIZE)
            preferredSize = Dimension(0, RUN_BUTTON_SIZE)
            maximumSize = Dimension(Int.MAX_VALUE, RUN_BUTTON_SIZE)
        }

        return JBPanel<JBPanel<*>>(BorderLayout(JBUI.scale(7), 0)).apply {
            name = HTTP_URL_ROW_NAME
            isOpaque = false

            minimumSize = Dimension(0, RUN_BUTTON_SIZE)
            preferredSize = Dimension(0, RUN_BUTTON_SIZE)
            maximumSize = Dimension(Int.MAX_VALUE, RUN_BUTTON_SIZE)

            add(urlScrollPane, BorderLayout.CENTER)
            add(actionColumn, BorderLayout.EAST)
        }
    }

    fun portText(): String = portNumber().toString()

    fun schemeText(): String = schemeComboBox.selectedItem?.toString().orEmpty()

    fun hostText(): String = hostField.document.text.orEmpty()

    fun portNumber(): Int {
        runCatching { portSpinner.commitEdit() }
        val value = (portSpinner.value as? Number)?.toInt() ?: DEFAULT_HTTP_PORT_NUMBER
        return value.coerceIn(MIN_HTTP_PORT_NUMBER, MAX_HTTP_PORT_NUMBER)
    }

    fun contextPathText(): String = contextPathField.document.text.orEmpty()

    fun applyConfig(port: Int?, contextPath: String?) {
        port?.let { portSpinner.value = it.coerceIn(MIN_HTTP_PORT_NUMBER, MAX_HTTP_PORT_NUMBER) }
        contextPath?.let { contextPathField.text = it }
    }

    fun refreshUrl(request: ControllerHttpRequest) {
        urlField.text = "${request.method.name} ${request.displayUrl}"
    }

    private fun createHttpTargetField(
        name: String,
        text: String,
        tooltipKey: String,
        placeholderKey: String,
        width: Int? = null,
    ): ExpandTextFieldPanel {
        val field = TextField(project).apply {
            this.name = name
            this.text = text
            isEnabled = true
            toolTipText = DebugToolsBundle.message(tooltipKey)
            document.addDocumentListener(object : com.intellij.openapi.editor.event.DocumentListener {
                override fun documentChanged(event: com.intellij.openapi.editor.event.DocumentEvent) = onTargetChanged()
            }, parentDisposable)
        }
        return ExpandTextFieldPanel(project, field, DebugToolsBundle.message(placeholderKey)).apply {
            border = LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1))
            preferredSize = Dimension(width ?: 0, TARGET_FIELD_HEIGHT)
            minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
            maximumSize = Dimension(width ?: Int.MAX_VALUE, TARGET_FIELD_HEIGHT)
            isOpaque = true
            components.filterIsInstance<JComponent>().forEach {
                it.isOpaque = true
            }
        }
    }

    private fun createBaseUrlControls(): JComponent {
        return JBPanel<JBPanel<*>>(FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0)).apply {
            isOpaque = true
            preferredSize = Dimension(HTTP_BASE_URL_CONTROLS_WIDTH, TARGET_FIELD_HEIGHT)
            minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
            maximumSize = Dimension(HTTP_BASE_URL_CONTROLS_WIDTH, TARGET_FIELD_HEIGHT)
            add(schemeComboBox)
            add(hostPanel)
            add(portSpinner)
        }
    }

    private fun createHttpSchemeComboBox(): ComboBox<String> {
        return ComboBox(arrayOf("http", "https")).apply {
            name = HTTP_SCHEME_COMBO_NAME
            toolTipText = DebugToolsBundle.message("toolwindow.invoke.http.scheme")
            border = LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1))
            preferredSize = Dimension(HTTP_SCHEME_FIELD_WIDTH, TARGET_FIELD_HEIGHT)
            minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
            maximumSize = Dimension(HTTP_SCHEME_FIELD_WIDTH, TARGET_FIELD_HEIGHT)
            addActionListener { onTargetChanged() }
        }
    }

    private fun createHttpPortSpinner(): JSpinner {
        return JSpinner(
            SpinnerNumberModel(
                DEFAULT_HTTP_PORT_NUMBER,
                MIN_HTTP_PORT_NUMBER,
                MAX_HTTP_PORT_NUMBER,
                1,
            )
        ).apply {
            name = HTTP_PORT_FIELD_NAME
            toolTipText = DebugToolsBundle.message("toolwindow.invoke.http.port")
            border = LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1))
            preferredSize = Dimension(HTTP_PORT_FIELD_WIDTH, TARGET_FIELD_HEIGHT)
            minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
            maximumSize = Dimension(HTTP_PORT_FIELD_WIDTH, TARGET_FIELD_HEIGHT)
            editor = JSpinner.NumberEditor(this, "#").apply {
                textField.name = "$HTTP_PORT_FIELD_NAME-editor"
                textField.border = JBUI.Borders.empty(0, 8)
                textField.isOpaque = true
                textField.background = TARGET_FIELD_BACKGROUND
                textField.foreground = TARGET_TEXT_COLOR
                (textField.formatter as? DefaultFormatter)?.commitsOnValidEdit = true
            }
            addChangeListener { onTargetChanged() }
        }
    }

    private fun createTargetDisplayField(text: String): JBTextField {
        return object : JBTextField(text) {
            override fun getPreferredSize(): Dimension {
                val size = super.getPreferredSize()
                return Dimension(size.width, TARGET_FIELD_HEIGHT)
            }
        }.apply {
            isEditable = false
            isOpaque = true
            background = TARGET_FIELD_BACKGROUND
            foreground = TARGET_TEXT_COLOR
            border = JBUI.Borders.compound(
                LineBorder(TARGET_BORDER_COLOR, JBUI.scale(1)),
                JBUI.Borders.empty(0, 10),
            )
            font = Font(Font.MONOSPACED, font.style, font.size)

            minimumSize = Dimension(0, TARGET_FIELD_HEIGHT)
            maximumSize = Dimension(Int.MAX_VALUE, TARGET_FIELD_HEIGHT)
        }
    }

    companion object {
        const val HTTP_TARGET_CONTROLS_NAME = "method-http-target-controls"
        const val HTTP_SCHEME_COMBO_NAME = "method-http-scheme-combo"
        const val HTTP_HOST_FIELD_NAME = "method-http-host-field"
        const val HTTP_PORT_FIELD_NAME = "method-http-port-field"
        const val HTTP_CONTEXT_PATH_FIELD_NAME = "method-http-context-path-field"
        const val HTTP_URL_ROW_NAME = "method-http-url-row"
        const val HTTP_URL_FIELD_NAME = "method-http-url-field"
        const val RUN_BUTTON_SIZE = 36
        const val TARGET_FIELD_HEIGHT = 28
        const val HTTP_SCHEME_FIELD_WIDTH = 86
        const val HTTP_HOST_FIELD_WIDTH = 180
        const val HTTP_PORT_FIELD_MIN_VISIBLE_WIDTH = 108
        const val HTTP_PORT_FIELD_WIDTH = HTTP_PORT_FIELD_MIN_VISIBLE_WIDTH
        const val HTTP_BASE_URL_CONTROLS_WIDTH = HTTP_SCHEME_FIELD_WIDTH + HTTP_HOST_FIELD_WIDTH + HTTP_PORT_FIELD_WIDTH + 32
        private const val DEFAULT_HTTP_HOST = "localhost"
        private const val DEFAULT_HTTP_PORT_NUMBER = 8080
        private const val MIN_HTTP_PORT_NUMBER = 1
        private const val MAX_HTTP_PORT_NUMBER = 65535

        val TARGET_FIELD_BACKGROUND = com.intellij.ui.JBColor(0xFFFFFF, 0x2A2D33)
        val TARGET_BORDER_COLOR = com.intellij.ui.JBColor(0xE2E6ED, 0x383D45)
        val TARGET_TEXT_COLOR = HttpResponsePanel.TARGET_TEXT_COLOR
    }
}
