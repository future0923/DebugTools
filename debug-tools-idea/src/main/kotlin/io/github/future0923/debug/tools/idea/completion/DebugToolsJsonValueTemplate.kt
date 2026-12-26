package io.github.future0923.debug.tools.idea.completion

/**
 * JSON 补全插入模板及插入后光标偏移。
 */
internal data class DebugToolsJsonValueTemplate(
    val text: String,
    val caretOffset: Int,
)
