package io.github.future0923.debug.tools.idea.listener.data.impl

import io.github.future0923.debug.tools.idea.listener.data.BaseDataListener
import io.github.future0923.debug.tools.idea.listener.data.event.PrettyDataEvent
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor

/**
 * @author future0923
 */
open class PrettyDataListener(
    private val jsonEditor: MainJsonEditor,
) : BaseDataListener<PrettyDataEvent>() {

    override fun onEvent(event: PrettyDataEvent) {
        jsonEditor.prettyJsonText()
    }
}
