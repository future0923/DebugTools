package io.github.future0923.debug.tools.idea.action

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.state.ProjectState

/**
 * 校验 Trace 方法动作在多应用连接下的候选连接选择策略。
 */
class TraceMethodConnectionSelectorTest : BasePlatformTestCase() {

    fun testNoConnectionReturnsEmptySelection() {
        val selection = TraceMethodConnectionSelector.resolveSelection(emptyList())

        assertSame(TraceMethodConnectionSelector.Selection.None, selection)
    }

    fun testSingleConnectionIsSelectedDirectly() {
        val info = connectionInfo("app-a")

        val selection = TraceMethodConnectionSelector.resolveSelection(listOf(info))

        assertTrue(selection is TraceMethodConnectionSelector.Selection.Direct)
        assertSame(info, (selection as TraceMethodConnectionSelector.Selection.Direct).info)
    }

    fun testMultipleConnectionsRequirePopupWithAllCandidates() {
        val first = connectionInfo("app-a")
        val second = connectionInfo("app-b")

        val selection = TraceMethodConnectionSelector.resolveSelection(listOf(first, second))

        assertTrue(selection is TraceMethodConnectionSelector.Selection.Popup)
        assertEquals(listOf(first, second), (selection as TraceMethodConnectionSelector.Selection.Popup).connections)
    }

    fun testResolveSelectionByConnectionIdsUsesRecordedConnectionOnly() {
        val first = connectionInfo("app-a")
        val second = connectionInfo("app-b")

        val selection = TraceMethodConnectionSelector.resolveSelectionByConnectionIds(
            listOf(first, second),
            setOf(second.connectionId)
        )

        assertTrue(selection is TraceMethodConnectionSelector.Selection.Direct)
        assertSame(second, (selection as TraceMethodConnectionSelector.Selection.Direct).info)
    }

    fun testResolveSelectionByConnectionIdsReturnsNoneWhenRecordedConnectionMissing() {
        val first = connectionInfo("app-a")
        val second = connectionInfo("app-b")

        val selection = TraceMethodConnectionSelector.resolveSelectionByConnectionIds(
            listOf(first, second),
            setOf("missing")
        )

        assertSame(TraceMethodConnectionSelector.Selection.None, selection)
    }

    fun testTitleTextUsesRemarkWhenPresent() {
        val info = connectionInfo(
            "io.github.future0923.debug.tools.test.spring.boot.order.OrderApplication",
            remark = "local debug"
        )

        assertEquals("local debug (OrderApplication)", TraceMethodConnectionSelector.titleText(info))
    }

    fun testTitleTextUsesShortApplicationName() {
        val info = connectionInfo("io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis")

        assertEquals("SpringBootMybatis", TraceMethodConnectionSelector.titleText(info))
    }

    fun testSourceTextUsesLocalSource() {
        val info = connectionInfo("io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis")

        assertEquals("Local", TraceMethodConnectionSelector.sourceText(info))
    }

    fun testSourceTextUsesRemoteSource() {
        val info = connectionInfo(
            "io.github.future0923.debug.tools.test.spring.boot.remote.RemoteApplication",
            source = ProjectState.ConnectionSource.REMOTE,
        )

        assertEquals("Remote", TraceMethodConnectionSelector.sourceText(info))
    }

    fun testTooltipUsesFullApplicationName() {
        val info = connectionInfo("io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis")

        assertEquals(
            "io.github.future0923.debug.tools.test.spring.boot.mybatis.SpringBootMybatis",
            TraceMethodConnectionSelector.tooltipText(info)
        )
    }

    private fun connectionInfo(
        applicationName: String,
        remark: String? = null,
        source: ProjectState.ConnectionSource = ProjectState.ConnectionSource.LOCAL,
    ): ProjectState.ConnectionInfo {
        return ProjectState.getInstance(project).createConnectionInfo(
            applicationName = applicationName,
            pid = "1001",
            host = "127.0.0.1",
            port = 12345,
            connectionId = applicationName,
            remark = remark,
            source = source,
        )
    }
}
