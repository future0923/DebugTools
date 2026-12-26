package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.json.json5.Json5FileType
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * DebugTools JSON/JSON5 编辑器。
 */
open class JsonEditor(
    project: Project,
    text: String? = null,
) : BaseEditor(project, JSON_FILE_TYPE, text) {

    override val editorFileName: String
        get() = FILE_NAME

    /**
     * 设置文本前先格式化为可读 JSON。
     */
    override fun setText(text: String?) {
        setText(DebugToolsJsonUtils.toJsonPrettyStr(text), JSON_FILE_TYPE)
    }

    /**
     * 原样写入 JSON/JSON5 编辑器，用于 HTTP Body 这类允许非 JSON 文本的场景。
     */
    fun setRawText(text: String?) {
        setText(text, JSON_FILE_TYPE)
    }

    companion object {
        const val FILE_NAME = "DebugToolsEditFile.json"
        val JSON_FILE_TYPE: FileType = Json5FileType.INSTANCE
    }
}
