package io.github.future0923.debug.tools.idea.ui.text

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.project.Project
import com.intellij.ui.LanguageTextField
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil

/**
 * @author future0923
 */
open class TextField(project: Project) : LanguageTextField(PlainTextLanguage.INSTANCE, project, "") {

    override fun createEditor(): EditorEx {
        val editor = super.createEditor()
        editor.isOneLineMode = true
        val borderInsets = UIUtil.getTextFieldBorder().getBorderInsets(this)
        editor.setBorder(
            JBUI.Borders.empty(
                borderInsets.top,
                borderInsets.left,
                borderInsets.bottom,
                borderInsets.right
            )
        )
        return editor
    }
}
