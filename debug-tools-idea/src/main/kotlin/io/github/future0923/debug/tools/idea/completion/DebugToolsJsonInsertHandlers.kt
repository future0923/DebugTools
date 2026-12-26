package io.github.future0923.debug.tools.idea.completion

import com.intellij.codeInsight.completion.InsertHandler
import com.intellij.codeInsight.completion.InsertionContext
import com.intellij.codeInsight.lookup.LookupElement
import com.intellij.openapi.editor.Document
import com.intellij.psi.PsiParameter

/**
 * DebugTools 参数 JSON 补全的插入处理器集合。
 */
internal object DebugToolsJsonInsertHandlers {

    private const val JSON_KEY_PREFIX_BOUNDARIES = "{[,:"

    private val lookupStringInsertHandler = LookupStringInsertHandler()
    private val stringValueInsertHandler = StringValueInsertHandler()

    fun lookupString(): InsertHandler<LookupElement> {
        return lookupStringInsertHandler
    }

    fun stringValue(): InsertHandler<LookupElement> {
        return stringValueInsertHandler
    }

    fun fieldTemplate(template: DebugToolsJsonValueTemplate): InsertHandler<LookupElement> {
        return FieldTemplateInsertHandler(template)
    }

    fun parameterTemplate(parameter: PsiParameter): InsertHandler<LookupElement> {
        return ParameterTemplateInsertHandler(parameter)
    }

    private class LookupStringInsertHandler : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            normalizeLookupString(context, item)
        }
    }

    private class StringValueInsertHandler : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            val document = context.document
            val range = normalizeLookupString(context, item)
            var valueStart = range.first
            var valueEnd = range.second

            if (!hasCharBefore(document.charsSequence, valueStart, '"')) {
                document.insertString(valueStart, "\"")
                valueStart++
                valueEnd++
            }
            if (!hasCharAt(document.charsSequence, valueEnd, '"')) {
                document.insertString(valueEnd, "\"")
            }
            context.editor.caretModel.moveToOffset(valueEnd + 1)
            context.editor.selectionModel.removeSelection()
        }
    }

    /**
     * 插入字段名后补齐冒号、默认值和必要的逗号。
     */
    private class FieldTemplateInsertHandler(
        private val template: DebugToolsJsonValueTemplate,
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            val keyRange = normalizeJsonKey(context, item)
            insertMissingValue(context, keyRange, template.text, template.caretOffset)
        }
    }

    /**
     * 根参数名补全时展开完整 DebugTools 参数协议对象。
     */
    private class ParameterTemplateInsertHandler(
        private val parameter: PsiParameter,
    ) : InsertHandler<LookupElement> {

        override fun handleInsert(context: InsertionContext, item: LookupElement) {
            val document = context.document
            val keyRange = normalizeJsonKey(context, item)
            if (hasValueSeparatorAfterKey(document, keyRange)) {
                return
            }

            val indent = lineIndent(document.charsSequence, keyRange.keyStart)
            val valueText = indentMultilineValue(DebugToolsJsonTemplateFactory.parameterValueText(parameter), indent)
            val insertText = ": $valueText"
            document.insertString(keyRange.afterKeyOffset, insertText)
            val valueEndOffset = keyRange.afterKeyOffset + insertText.length
            appendCommaBeforeNextProperty(document, valueEndOffset)
            context.editor.caretModel.moveToOffset(valueEndOffset)
            context.editor.selectionModel.removeSelection()
        }
    }

    private fun insertMissingValue(
        context: InsertionContext,
        keyRange: KeyRange,
        valueText: String,
        caretOffsetInValue: Int,
    ) {
        val document = context.document
        if (hasValueSeparatorAfterKey(document, keyRange)) {
            return
        }

        val insertText = ": $valueText"
        document.insertString(keyRange.afterKeyOffset, insertText)
        val valueEndOffset = keyRange.afterKeyOffset + insertText.length
        appendCommaBeforeNextProperty(document, valueEndOffset)
        context.editor.caretModel.moveToOffset(keyRange.afterKeyOffset + 2 + caretOffsetInValue)
        context.editor.selectionModel.removeSelection()
    }

    private fun hasValueSeparatorAfterKey(document: Document, keyRange: KeyRange): Boolean {
        val valueStartOffset = firstNonWhitespaceOffset(document.charsSequence, keyRange.afterKeyOffset)
        return hasCharAt(document.charsSequence, valueStartOffset, ':')
    }

    private fun appendCommaBeforeNextProperty(document: Document, valueEndOffset: Int) {
        val nextOffset = firstNonWhitespaceOffset(document.charsSequence, valueEndOffset)
        if (hasCharAt(document.charsSequence, nextOffset, '"')) {
            document.insertString(valueEndOffset, ",")
        }
    }

    private fun normalizeLookupString(context: InsertionContext, item: LookupElement): Pair<Int, Int> {
        val document = context.document
        val startOffset = context.startOffset
        var tailOffset = context.tailOffset
        val lookupString = item.lookupString
        val insertedText = document.charsSequence.subSequence(startOffset, tailOffset).toString()
        if (insertedText != lookupString && insertedText.equals(lookupString, ignoreCase = true)) {
            document.replaceString(startOffset, tailOffset, lookupString)
            tailOffset = startOffset + lookupString.length
        }
        return startOffset to tailOffset
    }

    /**
     * 把补全结果规范成 JSON key：包裹引号，并在需要时补上前置逗号。
     */
    private fun normalizeJsonKey(context: InsertionContext, item: LookupElement): KeyRange {
        val document = context.document
        val range = normalizeLookupString(context, item)
        var keyStart = range.first
        var keyEnd = range.second

        if (!hasCharBefore(document.charsSequence, keyStart, '"')) {
            document.insertString(keyStart, "\"")
            keyStart++
            keyEnd++
        }
        if (!hasCharAt(document.charsSequence, keyEnd, '"')) {
            document.insertString(keyEnd, "\"")
        }
        val propertyStart = keyStart - 1
        val previousOffset = previousNonWhitespaceOffset(document.charsSequence, propertyStart)
        if (previousOffset != null && document.charsSequence[previousOffset] !in JSON_KEY_PREFIX_BOUNDARIES) {
            document.insertString(previousOffset + 1, ",")
            if (previousOffset < keyStart) {
                keyStart++
                keyEnd++
            }
        }
        return KeyRange(keyStart, keyEnd, keyEnd + 1)
    }

    private fun hasCharBefore(charsSequence: CharSequence, offset: Int, char: Char): Boolean {
        return offset > 0 && charsSequence[offset - 1] == char
    }

    private fun hasCharAt(charsSequence: CharSequence, offset: Int, char: Char): Boolean {
        return offset < charsSequence.length && charsSequence[offset] == char
    }

    private fun firstNonWhitespaceOffset(charsSequence: CharSequence, offset: Int): Int {
        var index = offset
        while (index < charsSequence.length && charsSequence[index].isWhitespace()) {
            index++
        }
        return index
    }

    private fun previousNonWhitespaceOffset(charsSequence: CharSequence, offset: Int): Int? {
        var index = offset - 1
        while (index >= 0 && charsSequence[index].isWhitespace()) {
            index--
        }
        return index.takeIf { it >= 0 }
    }

    private fun lineIndent(charsSequence: CharSequence, offset: Int): String {
        var lineStart = offset
        while (lineStart > 0 && charsSequence[lineStart - 1] != '\n') {
            lineStart--
        }
        var index = lineStart
        while (index < charsSequence.length && charsSequence[index].isWhitespace() && charsSequence[index] != '\n') {
            index++
        }
        return charsSequence.subSequence(lineStart, index).toString()
    }

    private fun indentMultilineValue(text: String, indent: String): String {
        return text.lineSequence()
            .mapIndexed { index, line ->
                if (index == 0) line else indent + line
            }
            .joinToString("\n")
    }

    private data class KeyRange(
        val keyStart: Int,
        val keyEnd: Int,
        val afterKeyOffset: Int,
    )
}
