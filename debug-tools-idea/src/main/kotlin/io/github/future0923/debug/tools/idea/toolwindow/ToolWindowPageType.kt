package io.github.future0923.debug.tools.idea.toolwindow

/**
 * @author future0923
 */
enum class ToolWindowPageType(
    val id: String,
    val tooltipKey: String,
) {
    CONNECT("connect", "toolwindow.nav.connect"),
    INVOKE("invoke", "toolwindow.nav.invoke"),
    RECORD("record", "toolwindow.nav.record"),
    SQL_HISTORY("sql-history", "toolwindow.nav.sql.history"),
}
