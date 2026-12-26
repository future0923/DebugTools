package io.github.future0923.debug.tools.idea.listener.data.impl

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.listener.data.BaseDataListener
import io.github.future0923.debug.tools.idea.listener.data.event.ConvertDataEvent
import io.github.future0923.debug.tools.idea.ui.convert.ConvertDialog
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor

/**
 * @author future0923
 */
open class ConvertDataListener(
    private val project: Project,
    private val jsonEditor: MainJsonEditor,
) : BaseDataListener<ConvertDataEvent>() {

    override fun onEvent(event: ConvertDataEvent) {
        ConvertDialog(project, jsonEditor, event.convertType).show()
    }
}
