package io.github.future0923.debug.tools.idea.ui.editor

import com.intellij.json.psi.JsonObject
import com.intellij.json.psi.JsonProperty
import com.intellij.json.psi.JsonStringLiteral
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.idea.completion.DebugToolsJsonTemplateFactory
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 定位 DebugTools 参数 JSON 中可由文件选择器填充的 file/content 字段。
 */
internal object DebugToolsJsonFileContentChooser {

    /**
     * 查找光标所在的 `"type": "file"` 对象里的 `"content": ""` 字符串值范围。
     */
    fun findFileContentValueRange(project: Project, document: Document, offset: Int): TextRange? {
        return findFileContentValue(project, document, offset)?.valueRange
    }

    /**
     * 查找光标所在的 file/content 字符串值和原始内容。
     */
    fun findFileContentValue(project: Project, document: Document, offset: Int): FileContentValue? {
        val psiDocumentManager = PsiDocumentManager.getInstance(project)
        if (!psiDocumentManager.isCommitted(document)) {
            return null
        }
        return DebugToolsReadAction.compute {
            val psiFile = psiDocumentManager.getPsiFile(document) ?: return@compute null
            candidateElements(psiFile, offset)
                .asSequence()
                .mapNotNull { PsiTreeUtil.getParentOfType(it, JsonProperty::class.java, false) }
                .firstNotNullOfOrNull(::fileContentValue)
        }
    }

    /**
     * 查找光标所在 JSON 属性的字符串或 null 值，供 json_entity 中的文件字段复用文件选择器。
     */
    fun findPropertyStringValue(project: Project, document: Document, offset: Int): FileContentValue? {
        val psiDocumentManager = PsiDocumentManager.getInstance(project)
        if (!psiDocumentManager.isCommitted(document)) {
            return null
        }
        return DebugToolsReadAction.compute {
            val psiFile = psiDocumentManager.getPsiFile(document) ?: return@compute null
            candidateElements(psiFile, offset)
                .asSequence()
                .mapNotNull { PsiTreeUtil.getParentOfType(it, JsonProperty::class.java, false) }
                .firstNotNullOfOrNull(::propertyStringValue)
        }
    }

    /**
     * 将本地文件路径包装成 JSON 字符串字面量。
     */
    fun jsonStringValue(path: String): String {
        return "\"${DebugToolsJsonTemplateFactory.escapeJsonString(path)}\""
    }

    private fun fileContentValue(property: JsonProperty): FileContentValue? {
        if (property.name != CONTENT_PROPERTY) return null
        val value = property.value ?: return null
        val protocolObject = property.parent as? JsonObject ?: return null
        if (!protocolObject.isFileProtocolObject()) return null
        return propertyStringValue(property)
    }

    private fun propertyStringValue(property: JsonProperty): FileContentValue? {
        val value = property.value ?: return null
        if (value is JsonStringLiteral) {
            return FileContentValue(value.textRange, value.value)
        }
        if (value.text == NULL_VALUE) {
            return FileContentValue(value.textRange, "")
        }
        return null
    }

    private fun JsonObject.isFileProtocolObject(): Boolean {
        val typeValue = findProperty(TYPE_PROPERTY)?.value as? JsonStringLiteral ?: return false
        return typeValue.value == RunContentType.FILE.type
    }

    private fun candidateElements(root: PsiElement, offset: Int): List<PsiElement> {
        val boundedOffset = offset.coerceIn(0, root.textLength)
        return listOfNotNull(
            root.findElementAt(boundedOffset),
            root.findElementAt((boundedOffset - 1).coerceAtLeast(0)),
        )
    }

    private const val TYPE_PROPERTY = "type"
    private const val CONTENT_PROPERTY = "content"
    private const val NULL_VALUE = "null"

    data class FileContentValue(
        val valueRange: TextRange,
        val value: String,
    )
}
