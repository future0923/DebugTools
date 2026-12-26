package io.github.future0923.debug.tools.idea.camel

import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Caret
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorModificationUtil
import com.intellij.openapi.editor.actionSystem.EditorActionHandler
import com.intellij.openapi.editor.actions.EditorActionUtil
import com.intellij.openapi.project.Project

/**
 * @author future0923
 */
abstract class BaseEditorActionHandler : EditorActionHandler(true) {

    protected open fun useCamelCase(): Boolean = false

    protected open fun useLowerSnakeCase(): Boolean = false

    protected open fun usePascalCase(): Boolean = false

    protected open fun useUpperSnakeCase(): Boolean = false

    protected open fun useKebabCase(): Boolean = false

    protected open fun useSpaceCase(): Boolean = false

    protected open fun usePascalSpaceCase(): Boolean = false

    final override fun doExecute(editor: Editor, caret: Caret?, dataContext: DataContext) {
        beforeWriteAction(editor)
    }

    private fun beforeWriteAction(editor: Editor) {
        var text = editor.selectionModel.selectedText
        if (text.isNullOrEmpty()) {
            if (editor.document.textLength == 0) {
                return
            }

            editor.selectionModel.selectWordAtCaret(true)
            var moveLeft = true
            var moveRight = true
            var start = editor.selectionModel.selectionStart
            var end = editor.selectionModel.selectionEnd
            if (end <= start) {
                end = (start + 1).coerceAtMost(editor.document.textLength)
            }

            while (moveLeft && start != 0) {
                start--
                EditorActionUtil.moveCaret(editor.caretModel.currentCaret, start, true)
                if (selectionContainsBoundary(editor)) {
                    start++
                    moveLeft = false
                }
            }

            editor.selectionModel.setSelection(end - 1, end)

            while (moveRight && end != editor.document.textLength) {
                end++
                EditorActionUtil.moveCaret(editor.caretModel.currentCaret, end, true)
                if (selectionContainsBoundary(editor)) {
                    end--
                    moveRight = false
                }
            }
            editor.selectionModel.setSelection(start, end)
            text = editor.selectionModel.selectedText
        }

        val replacement = runWithoutConfig(text)
        val runnable = Runnable { replaceText(editor, replacement) }
        ApplicationManager.getApplication().runWriteAction(getRunnableWrapper(editor.project, runnable))
    }

    private fun runWithoutConfig(text: String?): String {
        return Conversion.transform(
            text,
            usePascalSpaceCase(),
            useSpaceCase(),
            useKebabCase(),
            useUpperSnakeCase(),
            usePascalCase(),
            useCamelCase(),
            useLowerSnakeCase(),
        )
    }

    private fun getRunnableWrapper(project: Project?, runnable: Runnable): Runnable {
        return Runnable {
            CommandProcessor.getInstance().executeCommand(project, runnable, "CamelCase", ActionGroup.EMPTY_GROUP)
        }
    }

    companion object {
        private val log = Logger.getInstance(BaseEditorActionHandler::class.java)
        private val boundaryRegex = Regex("[^A-Za-z0-9._\\-]")

        private fun selectionContainsBoundary(editor: Editor): Boolean {
            val selectedText = editor.selectionModel.selectedText ?: return true
            return boundaryRegex.containsMatchIn(selectedText)
        }

        private fun replaceText(editor: Editor, replacement: String) {
            try {
                val start = editor.selectionModel.selectionStart
                EditorModificationUtil.insertStringAtCaret(editor, replacement)
                editor.selectionModel.setSelection(start, start + replacement.length)
            } catch (exception: RuntimeException) {
                log.warn("Failed to replace selected text for case conversion", exception)
            }
        }
    }
}
