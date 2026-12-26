package io.github.future0923.debug.tools.idea.completion

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.json.codeinsight.JsonCompletionContributor
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor

/**
 * 仅作用于 DebugTools 参数编辑器虚拟 JSON 文件的补全贡献器。
 */
class DebugToolsJsonEditorCompletionContributor : JsonCompletionContributor() {

    override fun fillCompletionVariants(parameters: CompletionParameters, result: CompletionResultSet) {
        super.fillCompletionVariants(parameters, result)
        if (parameters.originalFile.name != MainJsonEditor.FILE_NAME) {
            return
        }
        val parameterList = parameters.editor.getUserData(MainJsonEditor.DEBUG_POWER_EDIT_CONTENT)
        result.caseInsensitive().addAllElements(
            DebugToolsJsonCompletionUtil.resolveLookupElements(
                parameters.position,
                parameterList,
                result.prefixMatcher.prefix,
            )
        )
    }
}
