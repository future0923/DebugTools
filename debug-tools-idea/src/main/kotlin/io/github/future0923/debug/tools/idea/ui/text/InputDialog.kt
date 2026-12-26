package io.github.future0923.debug.tools.idea.ui.text

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.UIManager

/**
 * 通用多行文本输入对话框。
 */
class InputDialog(
    project: Project?,
    tip: String? = null,
) : DialogWrapper(project) {

    private val textArea = JBTextArea().apply {
        lineWrap = true
        wrapStyleWord = true
        margin = JBUI.insets(4)
        font = JBUI.Fonts.label()        // 更接近 IDEA 字体
        border = JBUI.Borders.compound(
            UIManager.getBorder("TextField.border"),
            JBUI.Borders.empty(6, 8)
        )
    }

    private val rootPanel = JPanel(BorderLayout(0, 10)).apply {
        border = JBUI.Borders.empty(12)
        preferredSize = Dimension(640, 420)
    }

    init {
        title = "Edit Text"

        if (!tip.isNullOrBlank()) {
            rootPanel.add(JBLabel(tip), BorderLayout.NORTH)
        }

        val scrollPane = JBScrollPane(textArea).apply {
            border = JBUI.Borders.empty()
        }

        rootPanel.add(scrollPane, BorderLayout.CENTER)

        init()
    }

    override fun createCenterPanel(): JComponent = rootPanel

    override fun getPreferredFocusedComponent(): JComponent = textArea

    fun getValue(): String = textArea.text

    fun setValue(value: String?) {
        textArea.text = value ?: ""
//        textArea.caretPosition = 0
    }
}
