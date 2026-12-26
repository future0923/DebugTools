package io.github.future0923.debug.tools.idea.k8s.ui

import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetItem
import io.github.future0923.debug.tools.idea.k8s.model.K8sTargetType
import javax.swing.AbstractListModel

class K8sTargetListModel : AbstractListModel<K8sTargetItem>() {
    private val allItems = mutableListOf<K8sTargetItem>()
    private val filteredItems = mutableListOf<K8sTargetItem>()

    var filterText: String = ""
        set(value) {
            field = value
            applyFilter()
        }

    var isShowPods: Boolean = true
        set(value) {
            field = value
            applyFilter()
        }

    var isShowDeployments: Boolean = true
        set(value) {
            field = value
            applyFilter()
        }

    fun setItems(items: List<K8sTargetItem>) {
        allItems.clear()
        allItems.addAll(items)
        applyFilter()
    }

    private fun applyFilter() {
        val oldSize = filteredItems.size
        filteredItems.clear()
        val query = filterText.trim().lowercase()

        for (item in allItems) {
            if (item.type == K8sTargetType.POD && !isShowPods) continue
            if (item.type == K8sTargetType.DEPLOYMENT && !isShowDeployments) continue

            if (query.isNotEmpty() && !item.name.lowercase().contains(query)) {
                if (item.hasDebugTools && (query == "debug" || query == "debugtool" || query == "debugtools" || query == "agent")) {
                    // match
                } else {
                    continue
                }
            }
            filteredItems.add(item)
        }

        fireContentsChanged(this, 0, maxOf(oldSize, filteredItems.size))
    }

    override fun getSize(): Int = filteredItems.size

    override fun getElementAt(index: Int): K8sTargetItem = filteredItems[index]

    fun indexOf(item: K8sTargetItem?): Int {
        if (item == null) return -1
        return filteredItems.indexOfFirst { it.type == item.type && it.name == item.name && it.namespace == item.namespace }
    }
}
