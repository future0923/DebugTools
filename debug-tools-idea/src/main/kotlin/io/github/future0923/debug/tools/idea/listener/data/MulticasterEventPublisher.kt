package io.github.future0923.debug.tools.idea.listener.data

import io.github.future0923.debug.tools.idea.listener.data.event.DataEvent

/**
 * @author future0923
 */
open class MulticasterEventPublisher {

    private val multicaster: DataEventMulticaster = DefaultDataEventMulticaster()

    fun addListener(listener: DataListener) {
        multicaster.addListener(listener)
    }

    fun removeListener(listener: DataListener) {
        multicaster.removeListener(listener)
    }

    fun multicastEvent(event: DataEvent) {
        multicaster.multicastEvent(event)
    }
}
