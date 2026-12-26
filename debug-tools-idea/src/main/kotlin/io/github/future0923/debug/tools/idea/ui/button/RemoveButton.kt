package io.github.future0923.debug.tools.idea.ui.button

import com.intellij.icons.AllIcons
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import java.awt.event.ActionListener

/**
 * @author future0923
 */
class RemoveButton() : AbstractButton() {

    constructor(actionListener: ActionListener?) : this() {
        actionListener?.let(::addActionListener)
//        icon = DebugToolsIcons.Action.Remove
    }

    init {
        icon = DebugToolsIcons.Action.Remove
    }
}
