package io.github.future0923.debug.tools.idea.completion

import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiParameterList

/**
 * 参数 JSON 补全的入口工具。
 */
object DebugToolsJsonCompletionUtil {

    /**
     * 根据当前 PSI 位置和方法参数上下文返回候选项。
     */
    fun resolveLookupElements(
        position: PsiElement,
        parameterList: PsiParameterList?,
        valuePrefix: String = "",
    ): List<LookupElement> {
        return when (val context = DebugToolsJsonCompletionContextResolver.resolve(position)) {
            is JsonCompletionContext.RootObjectKey -> DebugToolsJsonLookupFactory.parameterLookupElements(
                parameterList ?: return emptyList(),
                context.currentObject,
                context.currentProperty,
            )
            is JsonCompletionContext.ParameterObjectKey -> DebugToolsJsonLookupFactory.fixedPropertyLookupElements(context)
            is JsonCompletionContext.ContentKey -> DebugToolsJsonLookupFactory.contentLookupElements(
                parameterList ?: return emptyList(),
                context,
            )
            is JsonCompletionContext.ContentValue -> DebugToolsJsonLookupFactory.contentValueLookupElements(
                parameterList ?: return emptyList(),
                context,
                valuePrefix,
            )
            JsonCompletionContext.TypeValue -> DebugToolsJsonLookupFactory.runContentTypeLookupElements()
            is JsonCompletionContext.FileContentValue -> DebugToolsJsonLookupFactory.fileContentLookupElements()
            null -> emptyList()
        }
    }
}
