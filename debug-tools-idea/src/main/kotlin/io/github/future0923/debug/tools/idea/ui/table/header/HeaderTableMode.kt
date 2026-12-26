package io.github.future0923.debug.tools.idea.ui.table.header

/**
 * Header 表格的使用场景决定新增行来源、行内动作和保存数据范围。
 */
enum class HeaderTableMode(
    val newRowSource: HeaderDisplaySource,
) {
    PROJECT_SETTINGS(HeaderDisplaySource.GLOBAL),
    APPLICATION_SETTINGS(HeaderDisplaySource.CONNECTION),
    METHOD_LAYERED(HeaderDisplaySource.METHOD),
}
