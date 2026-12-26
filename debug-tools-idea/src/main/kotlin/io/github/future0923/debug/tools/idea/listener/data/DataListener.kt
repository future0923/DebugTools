package io.github.future0923.debug.tools.idea.listener.data

import io.github.future0923.debug.tools.idea.listener.data.event.DataEvent

/**
 * @author future0923
 */
fun interface DataListener {

    fun event(event: DataEvent)
}
