package io.github.future0923.debug.tools.idea.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * 校验通用连接动作选择策略，避免多应用场景误用旧的项目级默认连接。
 */
class ConnectionActionSelectorTest : BasePlatformTestCase() {

    fun testNoConnectionReturnsEmptySelection() {
        val selection = ConnectionActionSelector.resolveSelection(emptyList())

        assertSame(ConnectionActionSelector.Selection.None, selection)
    }

    fun testSingleConnectionIsSelectedDirectly() {
        val info = connectionInfo("app-a")

        val selection = ConnectionActionSelector.resolveSelection(listOf(info))

        assertTrue(selection is ConnectionActionSelector.Selection.Direct)
        assertSame(info, (selection as ConnectionActionSelector.Selection.Direct).info)
    }

    fun testMultipleConnectionsRequirePopupWithAllCandidates() {
        val first = connectionInfo("app-a")
        val second = connectionInfo("app-b")

        val selection = ConnectionActionSelector.resolveSelection(listOf(first, second))

        assertTrue(selection is ConnectionActionSelector.Selection.Popup)
        assertEquals(listOf(first, second), (selection as ConnectionActionSelector.Selection.Popup).connections)
    }

    private fun connectionInfo(applicationName: String): ProjectState.ConnectionInfo {
        return ProjectState.getInstance(project).createConnectionInfo(
            applicationName = applicationName,
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            connectionId = applicationName,
        )
    }
}
