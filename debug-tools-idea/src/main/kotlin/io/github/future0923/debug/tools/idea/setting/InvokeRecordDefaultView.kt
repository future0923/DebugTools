package io.github.future0923.debug.tools.idea.setting

/**
 * 调用历史页默认展示方式。
 */
enum class InvokeRecordDefaultView(
    val bundleKey: String,
) {
    TREE("setting.invoke.record.default.view.tree"),
    LIST("setting.invoke.record.default.view.list"),
}
