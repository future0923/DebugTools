package io.github.future0923.debug.tools.idea.listener.data

import io.github.future0923.debug.tools.idea.listener.data.event.DataEvent

/**
 * @author future0923
 */
interface DataEventMulticaster {

    fun addListener(listener: DataListener)

    fun removeListener(listener: DataListener)

    fun multicastEvent(event: DataEvent)
}
