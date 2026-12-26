package io.github.future0923.debug.tools.idea.ui.dialog

import com.intellij.lang.Language
import com.intellij.lexer.Lexer
import com.intellij.lexer.LexerBase
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/**
 * 仅高亮“行首 #”注释
 */
class DebugConfSyntaxHighlighter : SyntaxHighlighter {

    override fun getHighlightingLexer(): Lexer {
        return object : LexerBase() {

            private var buffer: CharSequence = ""
            private var start: Int = 0
            private var end: Int = 0

            override fun start(
                buffer: CharSequence,
                startOffset: Int,
                endOffset: Int,
                initialState: Int
            ) {
                this.buffer = buffer
                this.start = startOffset
                this.end = endOffset
            }

            override fun getState(): Int = 0

            override fun getTokenType(): IElementType? {
                if (start >= end) {
                    return null
                }
                return if (isLineStart(start) && buffer[start] == '#') {
                    DebugConfTokenTypes.COMMENT
                } else {
                    TokenType.WHITE_SPACE
                }
            }

            override fun getTokenStart(): Int = start

            override fun getTokenEnd(): Int {
                if (start >= end) {
                    return start
                }

                if (isLineStart(start) && buffer[start] == '#') {
                    var i = start
                    while (i < end && buffer[i] != '\n') {
                        i++
                    }
                    return i
                }

                return start + 1
            }

            override fun advance() {
                val tokenEnd = tokenEnd
                start = if (tokenEnd <= start) start + 1 else tokenEnd
            }

            override fun getBufferSequence(): CharSequence = buffer

            override fun getBufferEnd(): Int = end

            private fun isLineStart(offset: Int): Boolean {
                return offset == 0 || buffer[offset - 1] == '\n'
            }
        }
    }

    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> {
        return if (tokenType == DebugConfTokenTypes.COMMENT) COMMENT_KEYS else EMPTY_KEYS
    }

    private object DebugConfTokenTypes {
        val COMMENT = IElementType("DEBUG_CONF_COMMENT", Language.ANY)
    }

    companion object {
        val COMMENT: TextAttributesKey = TextAttributesKey.createTextAttributesKey(
            "DEBUG_CONF_COMMENT",
            DefaultLanguageHighlighterColors.LINE_COMMENT
        )

        private val COMMENT_KEYS = arrayOf(COMMENT)
        private val EMPTY_KEYS = emptyArray<TextAttributesKey>()
    }
}