package io.github.future0923.debug.tools.idea.ui.table.panel

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.project.Project
import com.intellij.ui.HorizontalScrollBarEditorCustomization
import com.intellij.ui.LanguageTextField

/**
 * @author future0923
 */
class PairPanel(project: Project) : LanguageTextField(PlainTextLanguage.INSTANCE, project, "", false) {

    init {
        border = null
    }

    override fun createEditor(): EditorEx {
        val editor = super.createEditor()
        editor.setHorizontalScrollbarVisible(true)
        editor.setVerticalScrollbarVisible(true)
        HorizontalScrollBarEditorCustomization.ENABLED.customize(editor)
        val settings = editor.settings
        settings.isLineNumbersShown = true
        settings.isRightMarginShown = true
        return editor
    }
}
