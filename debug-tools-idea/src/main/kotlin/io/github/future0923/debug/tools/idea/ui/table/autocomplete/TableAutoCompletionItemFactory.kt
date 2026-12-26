package io.github.future0923.debug.tools.idea.ui.table.autocomplete

/**
 * @author future0923
 */
interface TableAutoCompletionItemFactory {

    fun getKeyAutoCompletionItems(): Collection<AutoCompletionItem>

    fun getValueAutoCompletionItems(): Collection<AutoCompletionItem>

}