package io.github.future0923.debug.tools.idea.camel

import com.intellij.openapi.actionSystem.DefaultActionGroup
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle

/**
 * @author future0923
 */
class ToggleCamelCaseGroup : DefaultActionGroup() {

    init {
        templatePresentation.setText(DebugToolsBundle.message("action.convert.toggle"))
    }
}
