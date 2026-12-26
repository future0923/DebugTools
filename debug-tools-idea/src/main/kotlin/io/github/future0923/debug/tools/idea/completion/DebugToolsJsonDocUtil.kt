package io.github.future0923.debug.tools.idea.completion

import com.intellij.psi.PsiDocCommentOwner
import com.intellij.psi.PsiField
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiParameter
import com.intellij.psi.javadoc.PsiDocComment

internal object DebugToolsJsonDocUtil {

    fun javaDocSummary(owner: PsiDocCommentOwner): String? {
        return extractFirstSummaryLine(owner.docComment?.text)
            ?: (owner as? PsiField)?.recordComponentParamDocSummary()
    }

    fun parameterJavaDocSummary(parameter: PsiParameter): String? {
        val method = parameter.declarationScope as? PsiMethod ?: return null
        val docComment: PsiDocComment = method.docComment ?: return null
        return docComment.paramTagSummary(parameter.name)
    }

    private fun PsiField.recordComponentParamDocSummary(): String? {
        val containingClass = containingClass ?: return null
        if (!containingClass.isRecord || containingClass.recordComponents.none { it.name == name }) {
            return null
        }
        // record 组件说明常写在 record JavaDoc 的 @param 中，隐式字段本身没有 docComment。
        return containingClass.docComment?.paramTagSummary(name)
    }

    private fun PsiDocComment.paramTagSummary(parameterName: String): String? {
        return tags
            .firstOrNull { it.name == "param" && it.text.removePrefix("@param").trimStart().isParamTagFor(parameterName) }
            ?.text
            ?.removePrefix("@param")
            ?.trimStart()
            ?.removePrefix(parameterName)
            ?.trimStart()
            ?.let(::extractFirstSummaryLine)
    }

    private fun String.isParamTagFor(parameterName: String): Boolean {
        if (!startsWith(parameterName)) {
            return false
        }
        return length == parameterName.length || get(parameterName.length).isWhitespace()
    }

    private fun extractFirstSummaryLine(text: String?): String? {
        if (text.isNullOrBlank()) {
            return null
        }

        text.lineSequence().forEach { rawLine ->
            val line = rawLine
                .trim()
                .removePrefix("/**")
                .removeSuffix("*/")
                .trim()
                .removePrefix("*")
                .trim()
            if (line.isNotEmpty() && !line.startsWith("@")) {
                return line
            }
        }
        return null
    }
}
