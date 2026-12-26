package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI

import java.awt.Dimension
import javax.swing.JComponent
import javax.swing.SwingUtilities
import javax.swing.border.CompoundBorder

/**
 * 只展示文本内容的基础对话框。
 */
abstract class ShowDialogWrapper(
    project: Project?,
    title: String,
    private val content: String,
    private val contentType: String,
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    private val editorTextField: EditorTextField

    init {
        this.title = title
        setOKButtonText("Ok")

        val fileType = FileTypeManager.getInstance().getFileTypeByExtension(contentType)

        editorTextField = EditorTextField(content, project, fileType).apply {
            setOneLineMode(false)
            preferredSize = Dimension(600, 400)
        }

        initEditorConfig()

        init()
    }

    override fun createCenterPanel(): JComponent = editorTextField

    private fun initEditorConfig() {
        SwingUtilities.invokeLater {
            val editor = editorTextField.editor as? EditorEx ?: return@invokeLater

            with(editor) {
                setHorizontalScrollbarVisible(true)
                setVerticalScrollbarVisible(true)

                settings.apply {
                    isUseSoftWraps = false
                    lineCursorWidth = EditorUtil.getDefaultCaretWidth()
                    isLineNumbersShown = true
                    isFoldingOutlineShown = true
                }

                contentComponent.border = CompoundBorder(
                    contentComponent.border,
                    JBUI.Borders.emptyLeft(2)
                )

                backgroundColor = JBColor.PanelBackground
            }
        }
    }
}
