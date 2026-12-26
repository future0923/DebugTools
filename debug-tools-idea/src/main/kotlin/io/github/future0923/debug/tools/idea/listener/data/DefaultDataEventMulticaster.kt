package io.github.future0923.debug.tools.idea.listener.data

import io.github.future0923.debug.tools.common.utils.DebugToolsTypeUtils
import io.github.future0923.debug.tools.idea.listener.data.event.DataEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * @author future0923
 */
open class DefaultDataEventMulticaster : DataEventMulticaster {

    private val cacheTypeListenerMap: MutableMap<String, MutableList<DataListener>> = ConcurrentHashMap()

    override fun addListener(listener: DataListener) {
        val typeName = DebugToolsTypeUtils.getTypeArgument(listener.javaClass).typeName
        val dataListeners = cacheTypeListenerMap.computeIfAbsent(typeName) { CopyOnWriteArrayList() }
        dataListeners.add(listener)
    }

    override fun removeListener(listener: DataListener) {
        val typeName = DebugToolsTypeUtils.getTypeArgument(listener.javaClass).typeName
        cacheTypeListenerMap.computeIfPresent(typeName) { _, listeners ->
            listeners.remove(listener)
            listeners.takeIf { it.isNotEmpty() }
        }
    }

    override fun multicastEvent(event: DataEvent) {
        cacheTypeListenerMap.getOrDefault(event.javaClass.typeName, emptyList()).forEach { dataListener ->
            dataListener.event(event)
        }
    }
}
