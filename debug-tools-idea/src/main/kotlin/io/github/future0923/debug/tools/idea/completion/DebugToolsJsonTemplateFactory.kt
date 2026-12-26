package io.github.future0923.debug.tools.idea.completion

import com.intellij.json.psi.JsonProperty
import com.intellij.psi.CommonClassNames
import com.intellij.psi.PsiArrayType
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiField
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiPrimitiveType
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypes
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.idea.utils.DebugToolsJsonElementUtil

/**
 * 为 DebugTools 参数 JSON 补全生成插入模板和默认 content 示例。
 */
internal object DebugToolsJsonTemplateFactory {

    private const val JSON_INDENT = "    "
    private const val MAX_GENERATED_CONTENT_DEPTH = 5

    /**
     * 根据参数协议类型决定 content 字段默认插入对象还是字符串。
     */
    fun contentTemplate(topLevelProperty: JsonProperty): DebugToolsJsonValueTemplate {
        return if (DebugToolsJsonPsiTypeResolver.resolveProtocolType(topLevelProperty) == RunContentType.JSON_ENTITY.type) {
            DebugToolsJsonValueTemplate("{}", 1)
        } else {
            DebugToolsJsonValueTemplate("\"\"", 1)
        }
    }

    /**
     * 根据 Java 类型选择 JSON 字面量模板，同时返回光标落点。
     */
    fun templateForType(psiType: PsiType): DebugToolsJsonValueTemplate {
        val psiClass = DebugToolsJsonPsiTypeResolver.resolveFieldContainerClass(psiType)
        if (psiClass?.isEnum == true) {
            return DebugToolsJsonValueTemplate("\"\"", 1)
        }
        if (psiType == PsiTypes.booleanType() || psiType.equalsToText(CommonClassNames.JAVA_LANG_BOOLEAN)) {
            return DebugToolsJsonValueTemplate("false", 5)
        }
        if (psiType is PsiPrimitiveType && psiType != PsiTypes.booleanType() && psiType != PsiTypes.charType()) {
            return DebugToolsJsonValueTemplate("0", 1)
        }
        if (psiType.equalsToText(CommonClassNames.JAVA_LANG_STRING) || psiType == PsiTypes.charType()) {
            return DebugToolsJsonValueTemplate("\"\"", 1)
        }
        if (psiClass != null) {
            return when {
                psiClass.qualifiedName == CommonClassNames.JAVA_LANG_STRING -> DebugToolsJsonValueTemplate("\"\"", 1)
                psiClass.isInterface -> DebugToolsJsonValueTemplate("\"\"", 1)
                DebugToolsJsonPsiTypeResolver.isNumberWrapper(psiClass.qualifiedName) -> DebugToolsJsonValueTemplate("0", 1)
                else -> DebugToolsJsonValueTemplate("{}", 1)
            }
        }
        return DebugToolsJsonValueTemplate("\"\"", 1)
    }

    /**
     * 生成一个完整参数对象文本，用于根参数名补全后的自动展开。
     */
    fun parameterValueText(parameter: PsiParameter): String {
        val type = parameter.type
        val contentType = DebugToolsJsonElementUtil.getContentType(type)
        return buildString {
            append("{\n")
            append(JSON_INDENT)
            append("\"type\": \"")
            append(escapeJsonString(contentType))
            append("\"")
            if (contentType != RunContentType.BEAN.type) {
                append(",\n")
                append(JSON_INDENT)
                append("\"content\": ")
                append(generatedContentText(type, contentType, depth = 1, level = 1))
            }
            append("\n}")
        }
    }

    /**
     * 仅处理 JSON 字符串必须转义的字符，避免模板插入后变成非法 JSON。
     */
    fun escapeJsonString(text: String): String {
        return buildString(text.length) {
            text.forEach { char ->
                when (char) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(char)
                }
            }
        }
    }

    private fun generatedContentText(
        psiType: PsiType,
        contentType: String = DebugToolsJsonElementUtil.getContentType(psiType),
        depth: Int,
        level: Int,
    ): String {
        if (contentType == RunContentType.CLASS.type || DebugToolsJsonElementUtil.isClassValueType(psiType)) {
            return "\"\""
        }
        if (psiType is PsiArrayType) {
            return "[]"
        }

        val psiClass = DebugToolsJsonPsiTypeResolver.resolveFieldContainerClass(psiType)
        if (psiClass?.isEnum == true) {
            return psiClass.fields
                .filterIsInstance<PsiEnumConstant>()
                .firstOrNull()
                ?.name
                ?.let { "\"${escapeJsonString(it)}\"" }
                ?: "\"\""
        }
        if (
            psiClass == null ||
            DebugToolsJsonPsiTypeResolver.isLeafValueType(psiType, psiClass) ||
            psiClass.isInterface ||
            depth >= MAX_GENERATED_CONTENT_DEPTH
        ) {
            return templateForType(psiType).text
        }

        val fields = DebugToolsJsonPsiTypeResolver.instanceFieldsByName(psiClass)
        if (fields.isEmpty()) {
            return "{}"
        }

        // 限制递归深度，避免自引用或复杂对象图在补全时生成过大的 JSON。
        val currentIndent = JSON_INDENT.repeat(level)
        val childIndent = JSON_INDENT.repeat(level + 1)
        return fields.joinToString(
            separator = ",\n",
            prefix = "{\n",
            postfix = "\n$currentIndent}",
        ) { field: PsiField ->
            "$childIndent\"${escapeJsonString(field.name)}\": ${generatedContentText(field.type, depth = depth + 1, level = level + 1)}"
        }
    }
}
