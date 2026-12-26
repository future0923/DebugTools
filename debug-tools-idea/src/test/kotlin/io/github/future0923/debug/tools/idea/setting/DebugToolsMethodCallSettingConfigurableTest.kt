package io.github.future0923.debug.tools.idea.setting

import com.intellij.openapi.ui.ComboBox
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.awt.Component
import java.awt.Container
import javax.swing.JComboBox

/**
 * 校验独立弹窗模式只禁用工具窗口专属的页签布局配置。
 */
class DebugToolsMethodCallSettingConfigurableTest : BasePlatformTestCase() {

    fun testDialogModeDisablesTabLayoutWithoutChangingItsValue() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalOpenMode = state.methodInvokeOpenMode
        val originalTabLayout = state.methodInvokeTabLayout
        state.methodInvokeOpenMode = MethodInvokeOpenMode.TOOL_WINDOW
        state.methodInvokeTabLayout = MethodInvokeTabLayout.MULTI_ROW
        val configurable = DebugToolsMethodCallSettingConfigurable()
        try {
            val component = configurable.createComponent()
            val openModeComboBox = findEnumComboBox<MethodInvokeOpenMode>(component)
            val tabLayoutComboBox = findEnumComboBox<MethodInvokeTabLayout>(component)

            openModeComboBox.selectedItem = MethodInvokeOpenMode.DIALOG

            assertFalse(tabLayoutComboBox.isEnabled)
            assertEquals(MethodInvokeTabLayout.MULTI_ROW, tabLayoutComboBox.selectedItem)

            openModeComboBox.selectedItem = MethodInvokeOpenMode.TOOL_WINDOW

            assertTrue(tabLayoutComboBox.isEnabled)
            assertEquals(MethodInvokeTabLayout.MULTI_ROW, tabLayoutComboBox.selectedItem)
        } finally {
            configurable.disposeUIResources()
            state.methodInvokeOpenMode = originalOpenMode
            state.methodInvokeTabLayout = originalTabLayout
        }
    }

    private inline fun <reified T : Enum<T>> findEnumComboBox(root: Component): JComboBox<*> {
        return allComponents(root)
            .filterIsInstance<ComboBox<*>>()
            .firstOrNull { comboBox ->
                (0 until comboBox.itemCount).any { comboBox.getItemAt(it) is T }
            }
            ?: error("Missing combo box for ${T::class.java.simpleName}")
    }

    private fun allComponents(root: Component): Sequence<Component> = sequence {
        yield(root)
        if (root is Container) {
            root.components.forEach { child ->
                yieldAll(allComponents(child))
            }
        }
    }
}
