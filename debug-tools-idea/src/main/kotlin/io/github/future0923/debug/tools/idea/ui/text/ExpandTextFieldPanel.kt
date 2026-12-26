package io.github.future0923.debug.tools.idea.ui.text

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.VerticalFlowLayout
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.ui.LanguageTextField
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import io.github.future0923.debug.tools.idea.ui.button.AbstractButton
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import javax.swing.JLayeredPane
import javax.swing.JPanel

/**
 * 带展开编辑按钮的单行文本输入面板。
 */
class ExpandTextFieldPanel(
    project: Project,
    val textField: LanguageTextField = LanguageTextField(),
    val placeholderText: String = "",
) : JBPanel<ExpandTextFieldPanel>(VerticalFlowLayout(1, 0, 0, true, false)), Disposable {

    var okRunnable: Runnable? = null
    private val placeholderLabel = JBLabel(placeholderText).apply {
        foreground = UIUtil.getInactiveTextColor()
        border = JBUI.Borders.empty(0, 8)
        isEnabled = false
        isVisible = placeholderText.isNotBlank() && textField.text.isBlank()
    }

    init {
        val panel = JPanel(BorderLayout())
        panel.add(createTextFieldLayer(), BorderLayout.CENTER)
        textField.document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) = updatePlaceholderVisibility()
        }, this)

        val expandButton = ExpandButton()
        expandButton.addActionListener {
            val inputDialog = InputDialog(project)
            inputDialog.setValue(textField.text)
            inputDialog.show()
            if (DialogWrapper.OK_EXIT_CODE == inputDialog.exitCode) {
                textField.text = inputDialog.getValue().replace(Regex("(\\r?\\n)$"), "")
                okRunnable?.run()
            }
        }

        panel.add(expandButton, BorderLayout.EAST)
        add(panel)
    }

    private fun createTextFieldLayer(): JLayeredPane {
        return object : JLayeredPane() {
            override fun getPreferredSize(): Dimension = textField.preferredSize
            override fun getMinimumSize(): Dimension = textField.minimumSize
            override fun getMaximumSize(): Dimension = textField.maximumSize

            override fun doLayout() {
                textField.setBounds(0, 0, width, height)
                placeholderLabel.setBounds(0, 0, width, height)
            }
        }.apply {
            add(textField, JLayeredPane.DEFAULT_LAYER)
            add(placeholderLabel, JLayeredPane.PALETTE_LAYER)
        }
    }

    private fun updatePlaceholderVisibility() {
        placeholderLabel.isVisible = placeholderText.isNotBlank() && textField.text.isBlank()
    }

    override fun dispose() = Unit

    fun setBackgroundColor(background: Color?) {
        background ?: return
        textField.background = background
        super.setBackground(background)
    }

    private class ExpandButton : AbstractButton() {
        init {
            icon = AllIcons.General.ExpandComponent
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        }
    }
}
