package io.github.future0923.debug.tools.idea.ui.table.autocomplete

import com.intellij.codeInsight.AutoPopupController
import com.intellij.openapi.Disposable
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.project.Project
import com.intellij.ui.TextFieldWithAutoCompletion
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.Insets
/**
 * @author future0923
 */

open class AutoCompletionTextField(
    private val project: Project,
    private val provider: AutoCompletionTextFieldProvider,
    private val borderless: Boolean = true,
) : TextFieldWithAutoCompletion<AutoCompletionItem>(project, provider, false, null), Disposable {

    private var autoPopupPredicate: ((String) -> Boolean)? = null

    init {
        if (borderless) {
            val borderInsets: Insets = UIUtil.getTextFieldBorder().getBorderInsets(this)
            border = JBUI.Borders.empty(
                borderInsets.top,
                borderInsets.left,
                borderInsets.bottom,
                borderInsets.right
            )
        } else {
            border = UIUtil.getTextFieldBorder()
        }
    }

    override fun createEditor(): EditorEx {
        val editor = super.createEditor()
        editor.isOneLineMode = true
        editor.document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                val predicate = autoPopupPredicate ?: return
                if (predicate(event.document.text)) {
                    AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
                }
            }
        }, this)
        val borderInsets: Insets = UIUtil.getTextFieldBorder().getBorderInsets(this)
        editor.setBorder(
            JBUI.Borders.empty(
                borderInsets.top,
                borderInsets.left,
                borderInsets.bottom,
                borderInsets.right
            )
        )
        return editor
    }

    fun replaceAutoCompletionItems(items: Collection<AutoCompletionItem>) {
        provider.clearAllAutoCompletionItem()
        items.forEach(provider::addAutoCompletionItem)
    }

    fun setAutoPopupPredicate(predicate: ((String) -> Boolean)?) {
        autoPopupPredicate = predicate
    }

    override fun dispose() = Unit
}
