package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.DefaultActionGroup
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * Trace method action group with multi-language support.
 */
class TraceMethodGroup : DefaultActionGroup() {

    init {
        templatePresentation.text = DebugToolsBundle.message("action.trace.method.group")
        templatePresentation.icon = DebugToolsIcons.HttpMethod.Trace
    }
}
