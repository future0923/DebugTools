package io.github.future0923.debug.tools.idea.camel

import com.intellij.openapi.editor.actions.TextComponentEditorAction
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

/**
 * 文本大小写转换动作的公共基类。
 */
abstract class ConvertCaseAction(
    messageKey: String,
    handler: BaseEditorActionHandler,
    setDescription: Boolean = true,
) : TextComponentEditorAction(handler) {

    init {
        val message = DebugToolsBundle.message(messageKey)
        templatePresentation.setText(message)
        if (setDescription) {
            templatePresentation.description = message
        }
    }
}
