package io.github.future0923.debug.tools.idea.listener.data

import io.github.future0923.debug.tools.idea.listener.data.event.DataEvent

/**
 * @author future0923
 */
abstract class BaseDataListener<E : DataEvent> : DataListener {

    @Suppress("UNCHECKED_CAST")
    override fun event(event: DataEvent) {
        onEvent(event as E)
    }

    abstract fun onEvent(event: E)
}
