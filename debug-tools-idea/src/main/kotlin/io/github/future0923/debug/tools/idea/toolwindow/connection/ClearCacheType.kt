package io.github.future0923.debug.tools.idea.toolwindow.connection

/**
 * ToolWindow 支持清理的缓存类型。
 */
enum class ClearCacheType(val type: String) {
    CORE_JAR("Core jar cache"),
    METHOD_PARAM("Method param cache"),
}