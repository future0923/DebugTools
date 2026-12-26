package io.github.future0923.debug.tools.idea.ui.table.panel

import java.awt.CardLayout
import java.awt.Container

/**
 * @author future0923
 */
class TableCardLayout : CardLayout() {

    private val callbacks = mutableMapOf<String, MutableList<() -> Unit>>()

    fun register(key: String, runnable: () -> Unit) {
        callbacks.computeIfAbsent(key) { mutableListOf() }.add(runnable)
    }

    override fun show(parent: Container, name: String) {
        callbacks[name].orEmpty().forEach { it.invoke() }
        super.show(parent, name)
    }

    companion object {
        const val PAIR_KEY = "pairText"
        const val TABLE_KEY = "table"
    }
}
