package io.github.future0923.debug.tools.idea.navigation

import com.intellij.json.psi.JsonProperty
import com.intellij.navigation.DirectNavigationProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.github.future0923.debug.tools.idea.completion.DebugToolsJsonCompletionContextResolver
import io.github.future0923.debug.tools.idea.completion.DebugToolsJsonPsiTypeResolver
import io.github.future0923.debug.tools.idea.completion.JsonCompletionContext
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil

/**
 * 支持在 DebugTools 参数 JSON 中直接导航到 Java 参数或字段。
 */
@Suppress("UnstableApiUsage")
class DebugToolsJsonEditorDirectNavigationProvider : DirectNavigationProvider {

    override fun getNavigationElement(element: PsiElement): PsiElement? {
        val file = element.containingFile ?: return null
        if (file.name != MainJsonEditor.FILE_NAME) {
            return null
        }
        val parameterList = file.getUserData(MainJsonEditor.DEBUG_POWER_EDIT_CONTENT) ?: return null
        if (!DebugToolsJsonElementUtil.isJsonKey(element)) {
            return null
        }

        val property = PsiTreeUtil.getParentOfType(element, JsonProperty::class.java, false) ?: return null
        return when (val context = DebugToolsJsonCompletionContextResolver.resolve(element)) {
            is JsonCompletionContext.RootObjectKey -> {
                DebugToolsJsonPsiTypeResolver.resolveParameter(parameterList, property.name)
            }
            is JsonCompletionContext.ParameterObjectKey -> {
                DebugToolsJsonPsiTypeResolver.resolveParameter(parameterList, context.topLevelProperty.name)
            }
            is JsonCompletionContext.ContentKey -> {
                DebugToolsJsonPsiTypeResolver.resolveNestedField(
                    parameterList,
                    context.topLevelProperty.name,
                    context.contentPath + property.name,
                )
            }
            is JsonCompletionContext.ContentValue,
            is JsonCompletionContext.FileContentValue,
            JsonCompletionContext.TypeValue,
            null,
            -> null
        }
    }
}
