package io.github.future0923.debug.tools.idea.toolwindow.invoke

import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayout

/**
 * 纯计算批量关闭范围，保持 UI action 和测试使用同一套页签顺序规则。
 */
internal object MethodInvokeTabCloseSelection {

    fun singleRowFlag(layout: MethodInvokeTabLayout): Boolean {
        return layout == MethodInvokeTabLayout.SINGLE_ROW
    }

    fun <T> targetInfo(popupInfo: T?, selectedInfo: T?): T? {
        return popupInfo ?: selectedInfo
    }

    fun targetKey(popupKey: String?, selectedKey: String?): String? {
        return targetInfo(popupKey, selectedKey)
    }

    fun others(keys: List<String>, currentKey: String?): List<String> {
        if (currentKey !in keys) {
            return emptyList()
        }
        return keys.filter { it != currentKey }
    }

    fun leftOf(keys: List<String>, currentKey: String?): List<String> {
        val index = keys.indexOf(currentKey)
        if (index <= 0) {
            return emptyList()
        }
        return keys.take(index)
    }

    fun rightOf(keys: List<String>, currentKey: String?): List<String> {
        val index = keys.indexOf(currentKey)
        if (index < 0 || index >= keys.lastIndex) {
            return emptyList()
        }
        return keys.drop(index + 1)
    }
}
