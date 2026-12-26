package io.github.future0923.debug.tools.idea.ui.table.autocomplete

import javax.swing.Icon

/**
 * 提示项
 *
 * @author future0923
 */
interface AutoCompletionItem {

    /**
     * 图标
     *
     * @return 图标
     */
    fun getIcon(): Icon?

    /**
     * 显示补全(选中补这个)
     */
    fun lookupString(): String

    /**
     * 尾部补充说明
     */
    fun tailText(): String?

    /**
     * 右侧的类型
     */
    fun getTypeText(): String?
}