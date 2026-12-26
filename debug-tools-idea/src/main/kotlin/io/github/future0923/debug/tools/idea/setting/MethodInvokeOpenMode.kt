package io.github.future0923.debug.tools.idea.setting

/**
 * 从代码方法入口打开调用页面时使用的承载方式。
 */
enum class MethodInvokeOpenMode(
    val bundleKey: String,
) {
    TOOL_WINDOW("setting.method.invoke.open.mode.tool.window"),
    DIALOG("setting.method.invoke.open.mode.dialog"),
}
