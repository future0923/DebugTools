package io.github.future0923.debug.tools.idea.ui.button

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.ui.AnActionButton
import javax.swing.Icon

/**
 * @author future0923
 */
abstract class AbstractAnActionButton(
    title: String,
    iconValue: Icon,
) : AnActionButton(title, title, iconValue) {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
