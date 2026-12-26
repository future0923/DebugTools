package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import io.github.future0923.debug.tools.idea.ui.editor.JsonEditor
import javax.swing.JComponent

/**
 * 展示 JSON 内容的对话框。
 */
class JsonDialogWrapper(
    project: Project,
    title: String,
    private val content: String,
) : DialogWrapper(project, true, IdeModalityType.MODELESS) {

    private val jsonEditor = JsonEditor(project)

    init {
        this.title = title
        setOKButtonText("Ok")
        setSize(800, 600)
        init()
    }

    override fun createCenterPanel(): JComponent {
        jsonEditor.setText(content)
        return jsonEditor
    }
}
