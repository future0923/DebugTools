package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.openapi.actionSystem.Separator
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.setting.MethodInvokeTabLayout
import junit.framework.TestCase

/**
 * 校验方法调用工作台的批量关闭规则，避免左右侧关闭受 UI 细节影响。
 */
class MethodInvokeTabCloseSelectionTest : TestCase() {

    fun testSelectsOtherTabsAroundCurrentTab() {
        val keys = listOf("first", "second", "third", "fourth")

        assertEquals(
            listOf("first", "third", "fourth"),
            MethodInvokeTabCloseSelection.others(keys, "second")
        )
    }

    fun testSelectsTabsToTheLeftOfCurrentTab() {
        val keys = listOf("first", "second", "third", "fourth")

        assertEquals(
            listOf("first", "second"),
            MethodInvokeTabCloseSelection.leftOf(keys, "third")
        )
    }

    fun testSelectsTabsToTheRightOfCurrentTab() {
        val keys = listOf("first", "second", "third", "fourth")

        assertEquals(
            listOf("third", "fourth"),
            MethodInvokeTabCloseSelection.rightOf(keys, "second")
        )
    }

    fun testReturnsEmptyWhenCurrentTabIsMissing() {
        val keys = listOf("first", "second")

        assertTrue(MethodInvokeTabCloseSelection.others(keys, "missing").isEmpty())
        assertTrue(MethodInvokeTabCloseSelection.leftOf(keys, "missing").isEmpty())
        assertTrue(MethodInvokeTabCloseSelection.rightOf(keys, "missing").isEmpty())
    }

    fun testPopupTargetOverridesSelectedTabWhenResolvingCloseScope() {
        assertEquals(
            "right-clicked",
            MethodInvokeTabCloseSelection.targetKey(
                popupKey = "right-clicked",
                selectedKey = "selected",
            )
        )
    }

    fun testSelectedTabIsFallbackWhenPopupTargetIsMissing() {
        assertEquals(
            "selected",
            MethodInvokeTabCloseSelection.targetKey(
                popupKey = null,
                selectedKey = "selected",
            )
        )
    }

    fun testMapsTabLayoutToSingleRowFlag() {
        assertTrue(MethodInvokeTabCloseSelection.singleRowFlag(MethodInvokeTabLayout.SINGLE_ROW))
        assertFalse(MethodInvokeTabCloseSelection.singleRowFlag(MethodInvokeTabLayout.MULTI_ROW))
    }

    fun testPopupPlacesPopOutActionBeforeCloseActions() {
        val actions = createMethodInvokeTabPopupActionGroup(PopupController()).getChildren(null)

        assertEquals(DebugToolsBundle.message("toolwindow.invoke.action.pop.out"), actions[0].templatePresentation.text)
        assertTrue(actions[1] is Separator)
        assertEquals(DebugToolsBundle.message("toolwindow.invoke.tab.close"), actions[2].templatePresentation.text)
    }

    private class PopupController : MethodInvokeTabPopupController {
        override val currentTabLayout = MethodInvokeTabLayout.SINGLE_ROW
        override val hasSelectedTab = true
        override val hasClosableOtherTabs = true
        override val hasClosableTabsToLeft = true
        override val hasClosableTabsToRight = true
        override val hasAnyTabs = true
        override val canPopOutSelectedTab = true

        override fun popOutSelectedSession() = Unit
        override fun closeSelectedTab() = Unit
        override fun closeOtherTabs() = Unit
        override fun closeAllTabs() = Unit
        override fun closeTabsToLeft() = Unit
        override fun closeTabsToRight() = Unit
        override fun applyTabLayout(layout: MethodInvokeTabLayout) = Unit
        override fun closeActiveTabPopup() = Unit
    }
}
