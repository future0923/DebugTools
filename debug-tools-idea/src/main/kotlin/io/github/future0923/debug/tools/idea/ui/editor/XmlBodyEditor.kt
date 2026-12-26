package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.Project

/**
 * HTTP XML Body 编辑器，使用 IDEA 注册的 XML 文件类型提供原生高亮。
 */
class XmlBodyEditor(
    project: Project? = null,
    text: String? = null,
) : BaseEditor(project, XML_FILE_TYPE, text) {

    override val editorFileName: String
        get() = FILE_NAME

    fun setRawText(text: String?) {
        setText(text, XML_FILE_TYPE)
    }

    companion object {
        const val FILE_NAME = "DebugToolsEditFile.xml"
        val XML_FILE_TYPE: FileType = FileTypeManager.getInstance().getFileTypeByExtension("xml")
    }
}
