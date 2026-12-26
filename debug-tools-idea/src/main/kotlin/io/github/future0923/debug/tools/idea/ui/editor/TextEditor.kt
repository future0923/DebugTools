package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.openapi.editor.EditorSettings
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.FileTypes
import com.intellij.openapi.project.Project

/**
 * 支持软换行的普通文本编辑器。
 */
open class TextEditor(
    project: Project? = null,
    text: String? = null,
) : BaseEditor(project, TEXT_FILE_TYPE, text) {

    override val editorFileName: String
        get() = FILE_NAME

    override fun configureSettings(settings: EditorSettings) {
        super.configureSettings(settings)
        settings.isUseSoftWraps = true
    }

    companion object {
        const val FILE_NAME = "DebugToolsEditFile.text"
        val TEXT_FILE_TYPE: FileType = FileTypes.PLAIN_TEXT
    }
}
