package io.github.future0923.debug.tools.idea.setting

import io.github.future0923.debug.tools.idea.ui.combobox.TagFlowPanel
import javax.swing.JComponent

/**
 * 设置页中展示禁用插件列表的标签组件。
 */
class DisablePluginsSettingComponent(
    private val state: DebugToolsGlobalSettingState,
    private val pluginOptionsProvider: () -> Map<String, List<String>>
) {

    private var currentValues: LinkedHashSet<String> = linkedSetOf()

    private val tagFlowPanel = TagFlowPanel(currentValues, 215)

    val component: JComponent
        get() = tagFlowPanel

    init {
        tagFlowPanel.setOnClick {
            DisablePluginsPopup.showActionPopup(
                component = tagFlowPanel,
                selectedValues = currentValues,
                options = pluginOptionsProvider()
            ) { newValues ->
                currentValues = LinkedHashSet(newValues)
                tagFlowPanel.setTags(currentValues)
            }
        }
    }

    fun reset() {
        currentValues = LinkedHashSet(state.disablePlugins)
        tagFlowPanel.setTags(currentValues)
    }

    fun apply() {
        state.disablePlugins = LinkedHashSet(currentValues)
    }

    fun isModified(): Boolean {
        return LinkedHashSet(state.disablePlugins) != LinkedHashSet(currentValues)
    }

    fun getValue(): Set<String> = LinkedHashSet(currentValues)

    fun setValue(values: Set<String>) {
        currentValues = LinkedHashSet(values)
        tagFlowPanel.setTags(currentValues)
    }
}
