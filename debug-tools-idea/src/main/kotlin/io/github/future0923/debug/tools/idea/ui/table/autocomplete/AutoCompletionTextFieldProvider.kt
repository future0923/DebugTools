package io.github.future0923.debug.tools.idea.ui.table.autocomplete

import com.intellij.ui.TextFieldWithAutoCompletionListProvider
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import javax.swing.Icon

/**
 * 提供自动补全的信息
 *
 * @author future0923
 */
class AutoCompletionTextFieldProvider(
    variants: Collection<AutoCompletionItem>?,
) : TextFieldWithAutoCompletionListProvider<AutoCompletionItem>(variants?.toMutableList()) {

    override fun getLookupString(item: AutoCompletionItem): String = item.lookupString()

    override fun getTypeText(item: AutoCompletionItem): String? = item.getTypeText()

    override fun getIcon(item: AutoCompletionItem): Icon? = item.getIcon()

    override fun getTailText(item: AutoCompletionItem): String? = item.tailText()

    fun addAutoCompletionItem(item: AutoCompletionItem) {
        if (myVariants.any { StrUtil.equals(it.lookupString(), item.lookupString()) }) {
            return
        }
        myVariants.add(item)
    }

    fun clearAllAutoCompletionItem() {
        myVariants.clear()
    }
}
