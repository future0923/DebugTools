package io.github.future0923.debug.tools.idea.setting

/**
 * 方法调用工作台的请求页签展示方式。
 */
enum class MethodInvokeTabLayout(
    val bundleKey: String,
) {
    SINGLE_ROW("setting.method.invoke.tab.layout.single.row"),
    MULTI_ROW("setting.method.invoke.tab.layout.multi.row"),
}
