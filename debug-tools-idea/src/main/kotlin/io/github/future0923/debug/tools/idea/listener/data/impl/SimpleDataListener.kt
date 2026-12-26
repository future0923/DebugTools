package io.github.future0923.debug.tools.idea.listener.data.impl

import io.github.future0923.debug.tools.idea.listener.data.BaseDataListener
import io.github.future0923.debug.tools.idea.listener.data.event.ExampleDataEvent
import io.github.future0923.debug.tools.idea.ui.editor.MainJsonEditor

/**
 * @author future0923
 */
open class SimpleDataListener(
    private val jsonEditor: MainJsonEditor,
) : BaseDataListener<ExampleDataEvent>() {

    override fun onEvent(event: ExampleDataEvent) {
        jsonEditor.regenerateJsonText(event.type)
    }
}
