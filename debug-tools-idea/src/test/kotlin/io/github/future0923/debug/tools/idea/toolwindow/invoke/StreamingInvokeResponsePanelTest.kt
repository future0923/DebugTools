package io.github.future0923.debug.tools.idea.toolwindow.invoke

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.JBSplitter
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.main.StreamAggregatePathField
import io.github.future0923.debug.tools.idea.ui.main.StreamDefaultView
import io.github.future0923.debug.tools.idea.ui.main.StreamDisplayConfig
import java.awt.Container
import java.time.LocalTime
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JScrollPane

/**
 * 校验 Flux 流式响应面板在 ToolWindow 窄区域内的核心交互。
 */
class StreamingInvokeResponsePanelTest : BasePlatformTestCase() {

    fun testAppendEventsAndSelectDetail() {
        val panel = StreamingInvokeResponsePanel(project, "identity-1") {}

        panel.appendEvent(
            StreamingInvokeResponseEvent.next(
                sequence = 1,
                data = """{"name":"Alice"}""",
                dataClassName = "demo.UserEvent",
            )
        )
        panel.appendEvent(
            StreamingInvokeResponseEvent.sse(
                sequence = 2,
                event = "user-update",
                id = "evt-2",
                retry = "3000",
                data = """{"name":"Bob"}""",
                dataClassName = "demo.UserEvent",
            )
        )

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>
        assertEquals(2, list.model.size)
        assertEquals("NEXT", (list.model.getElementAt(0) as StreamingInvokeResponseEvent).typeText())
        assertEquals("SSE", (list.model.getElementAt(1) as StreamingInvokeResponseEvent).typeText())

        list.selectedIndex = 1

        val detail = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_TEXT_NAME) as com.intellij.ui.EditorTextField
        assertTrue(detail.text.contains("Bob"))
        assertFalse(detail.text.contains("event: user-update"))

        val metadata = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_METADATA_NAME)
        assertTrue(containsLabelText(metadata, "user-update"))
        assertTrue(containsLabelText(metadata, "evt-2"))
    }

    fun testDefaultShowsEventViewAndHidesAggregatePathInput() {
        val panel = StreamingInvokeResponsePanel(project, "identity-default-view") {}

        val tabs = findComponentByName(panel, StreamingInvokeResponsePanel.VIEW_TABS_NAME) as JBTabbedPane
        assertEquals(StreamingInvokeResponsePanel.EVENT_TAB_INDEX, tabs.selectedIndex)
        assertNotNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME))
        assertNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME))
    }

    fun testAggregateViewShowsPathInputAndConfirmBuildsContent() {
        val panel = StreamingInvokeResponsePanel(project, "identity-aggregate") {}
        panel.appendEvent(
            StreamingInvokeResponseEvent.sse(
                sequence = 1,
                event = "agent_delta",
                id = null,
                retry = null,
                data = """{"content":"您好，","payload":{"source":"direct_answer"}}""",
            )
        )
        panel.appendEvent(
            StreamingInvokeResponseEvent.sse(
                sequence = 2,
                event = "agent_delta",
                id = null,
                retry = null,
                data = """{"content":"有什么可以帮您的？😊","payload":{"source":"direct_answer"}}""",
            )
        )

        val tabs = findComponentByName(panel, StreamingInvokeResponsePanel.VIEW_TABS_NAME) as JBTabbedPane
        tabs.selectedIndex = StreamingInvokeResponsePanel.AGGREGATE_TAB_INDEX

        val pathField = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_PATH_FIELD_NAME) as StreamAggregatePathField
        assertEquals("$", pathField.selectedPath())
        pathField.setPath("$.content")
        assertNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME))

        val confirmButton = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_CONFIRM_BUTTON_NAME) as JButton
        confirmButton.doClick()

        val result = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME) as JBTextArea
        assertEquals("您好，有什么可以帮您的？😊", result.text)
    }

    fun testAggregatePathCanFilterSseEventType() {
        val panel = StreamingInvokeResponsePanel(project, "identity-event-filter") {}
        panel.appendEvent(
            StreamingInvokeResponseEvent.sse(
                sequence = 1,
                event = "workflow_node",
                id = null,
                retry = null,
                data = """{"content":"ignore"}""",
            )
        )
        panel.appendEvent(
            StreamingInvokeResponseEvent.sse(
                sequence = 2,
                event = "agent_delta",
                id = null,
                retry = null,
                data = """{"content":"你"}""",
            )
        )
        panel.appendEvent(
            StreamingInvokeResponseEvent.sse(
                sequence = 3,
                event = "agent_delta",
                id = null,
                retry = null,
                data = """{"content":"好"}""",
            )
        )

        val tabs = findComponentByName(panel, StreamingInvokeResponsePanel.VIEW_TABS_NAME) as JBTabbedPane
        tabs.selectedIndex = StreamingInvokeResponsePanel.AGGREGATE_TAB_INDEX

        val pathField = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_PATH_FIELD_NAME) as StreamAggregatePathField
        pathField.setPath("$[agent_delta].content")
        val confirmButton = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_CONFIRM_BUTTON_NAME) as JButton
        confirmButton.doClick()

        val result = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME) as JBTextArea
        assertEquals("你好", result.text)
    }

    fun testInitialAggregateConfigSelectsAggregateTabAndUpdatesDynamically() {
        val panel = StreamingInvokeResponsePanel(
            project = project,
            identity = "identity-initial-aggregate",
            streamDisplayConfig = StreamDisplayConfig(
                defaultView = StreamDefaultView.AGGREGATE,
                aggregatePath = "$.content",
            ),
        ) {}

        val tabs = findComponentByName(panel, StreamingInvokeResponsePanel.VIEW_TABS_NAME) as JBTabbedPane
        assertEquals(StreamingInvokeResponsePanel.AGGREGATE_TAB_INDEX, tabs.selectedIndex)

        panel.appendEvent(StreamingInvokeResponseEvent.next(1, """{"content":"你"}"""))
        panel.appendEvent(StreamingInvokeResponseEvent.next(2, """{"content":"好"}"""))

        val pathField = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_PATH_FIELD_NAME) as StreamAggregatePathField
        val result = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME) as JBTextArea

        assertEquals("$.content", pathField.selectedPath())
        assertEquals("你好", result.text)
    }

    fun testAggregateResultWrapsInVisibleArea() {
        val panel = StreamingInvokeResponsePanel(project, "identity-wrap") {}
        panel.appendEvent(StreamingInvokeResponseEvent.next(1, """{"content":"a very long message"}"""))

        val tabs = findComponentByName(panel, StreamingInvokeResponsePanel.VIEW_TABS_NAME) as JBTabbedPane
        tabs.selectedIndex = StreamingInvokeResponsePanel.AGGREGATE_TAB_INDEX
        val pathField = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_PATH_FIELD_NAME) as StreamAggregatePathField
        pathField.setPath("$.content")
        val confirmButton = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_CONFIRM_BUTTON_NAME) as JButton
        confirmButton.doClick()

        val result = findComponentByName(panel, StreamingInvokeResponsePanel.AGGREGATE_RESULT_NAME) as JBTextArea
        assertTrue(result.lineWrap)
        assertTrue(result.wrapStyleWord)
        assertFalse(result.isEditable)
    }

    fun testViewSwitcherUsesTabs() {
        val panel = StreamingInvokeResponsePanel(project, "identity-switcher") {}

        val tabs = findComponentByName(panel, StreamingInvokeResponsePanel.VIEW_TABS_NAME) as JBTabbedPane
        assertEquals(2, tabs.tabCount)
        assertEquals(DebugToolsBundle.message("toolwindow.invoke.streaming.view.events"), tabs.getTitleAt(0))
        assertEquals(DebugToolsBundle.message("toolwindow.invoke.streaming.view.aggregate"), tabs.getTitleAt(1))
    }

    fun testDetailPanelAppearsOnlyAfterRowSelection() {
        val panel = StreamingInvokeResponsePanel(project, "identity-detail") {}
        panel.appendEvent(StreamingInvokeResponseEvent.next(1, "first"))

        assertNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_PANEL_NAME))

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>
        list.selectedIndex = 0

        assertNotNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_PANEL_NAME))
    }

    fun testCloseDetailClearsSelectionAndHidesDetailPanel() {
        val panel = StreamingInvokeResponsePanel(project, "identity-close") {}
        panel.appendEvent(StreamingInvokeResponseEvent.next(1, "first"))

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>
        list.selectedIndex = 0

        assertNotNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_CLOSE_TOOLBAR_NAME))

        panel.closeDetailForTest()

        assertEquals(-1, list.selectedIndex)
        assertNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_PANEL_NAME))
    }

    fun testSimpleDataUsesPlainLabelInsteadOfEditor() {
        val panel = StreamingInvokeResponsePanel(project, "identity-simple") {}
        panel.appendEvent(
            StreamingInvokeResponseEvent.next(
                sequence = 1,
                data = "second",
                dataClassName = "java.lang.String",
            )
        )

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>
        list.selectedIndex = 0

        val simpleData = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_SIMPLE_DATA_NAME) as JLabel
        assertEquals("second", simpleData.text)
        assertNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_TEXT_NAME))
    }

    fun testAppendEventScrollsWithoutSelectingRow() {
        val panel = StreamingInvokeResponsePanel(project, "identity-scroll") {}

        panel.appendEvent(StreamingInvokeResponseEvent.next(1, "first"))
        panel.appendEvent(StreamingInvokeResponseEvent.next(2, "second"))

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>

        assertEquals(-1, list.selectedIndex)
        assertNull(findOptionalComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_PANEL_NAME))
    }

    fun testDetailShowsMillisecondReceiveTime() {
        val event = StreamingInvokeResponseEvent.next(
            sequence = 1,
            data = "ok",
            receivedAt = LocalTime.of(13, 54, 10, 123_000_000),
        )

        assertTrue(event.detailText().contains("13:54:10.123"))
    }

    fun testMetadataRowsCoverTerminalAndSseEvents() {
        val sseRows = StreamingInvokeResponseEvent.sse(
            sequence = 1,
            event = "chat-message",
            id = "evt-1",
            retry = "3000",
            data = "ok",
            dataClassName = "demo.Event",
            comment = "comment",
            receivedAt = LocalTime.of(13, 54, 10, 123_000_000),
        ).metadataRows().map { it.second }

        assertTrue(sseRows.contains("chat-message"))
        assertTrue(sseRows.contains("evt-1"))
        assertTrue(sseRows.contains("3000"))
        assertTrue(sseRows.contains("comment"))
        assertTrue(sseRows.contains("demo.Event"))

        val errorRows = StreamingInvokeResponseEvent(
            sequence = 2,
            kind = StreamingInvokeResponseEvent.Kind.ERROR,
            throwable = "boom",
        ).metadataRows().map { it.second }

        assertTrue(errorRows.contains("boom"))
    }

    fun testDetailPanelUsesResizableSplitterAndScrollableBody() {
        val panel = StreamingInvokeResponsePanel(project, "identity-3") {}
        panel.appendEvent(StreamingInvokeResponseEvent.next(1, "first"))

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>
        list.selectedIndex = 0

        val eventScroll = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_SCROLL_NAME) as JScrollPane
        val detailPanel = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_PANEL_NAME)
        val detailBody = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_BODY_NAME)
        val splitter = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_SPLITTER_NAME) as JBSplitter

        assertSame(eventScroll, splitter.firstComponent)
        assertSame(detailPanel, splitter.secondComponent)
        assertFalse(hasScrollPaneAncestor(detailPanel))
        assertTrue(hasScrollPaneAncestor(detailBody))
        assertEquals(1, countScrollPanes(detailPanel))
    }

    fun testDetailSplitterDoesNotConstrainDragRangeWithLargeMinimumHeights() {
        val panel = StreamingInvokeResponsePanel(project, "identity-min-size") {}
        panel.appendEvent(StreamingInvokeResponseEvent.next(1, "first"))

        val list = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_NAME) as JBList<*>
        list.selectedIndex = 0

        val eventScroll = findComponentByName(panel, StreamingInvokeResponsePanel.EVENT_LIST_SCROLL_NAME) as JScrollPane
        val detailPanel = findComponentByName(panel, StreamingInvokeResponsePanel.DETAIL_PANEL_NAME)

        assertTrue(eventScroll.minimumSize.height <= 1)
        assertTrue(detailPanel.minimumSize.height <= 1)
    }

    fun testStopButtonMarksCancelledAndInvokesCallback() {
        var cancelledIdentity: String? = null
        val panel = StreamingInvokeResponsePanel(project, "identity-2") { identity ->
            cancelledIdentity = identity
        }

        panel.cancelStreaming()

        assertEquals("identity-2", cancelledIdentity)

        val status = findComponentByName(panel, StreamingInvokeResponsePanel.STATUS_LABEL_NAME) as JLabel
        assertEquals(DebugToolsBundle.message("toolwindow.invoke.streaming.status.cancelled"), status.text)
    }

    private fun findComponentByName(component: JComponent, name: String): JComponent {
        return findOptionalComponentByName(component, name) ?: error("Component `$name` not found")
    }

    private fun findOptionalComponentByName(component: JComponent, name: String): JComponent? {
        if (component.name == name) {
            return component
        }
        return findInContainer(component, name)
    }

    private fun findInContainer(component: java.awt.Component, name: String): JComponent? {
        if (component is JComponent && component.name == name) {
            return component
        }
        if (component is Container) {
            for (child in component.components) {
                val found = findInContainer(child, name)
                if (found != null) {
                    return found
                }
            }
        }
        return null
    }

    private fun containsLabelText(component: JComponent, text: String): Boolean {
        if (component is JLabel && component.text == text) {
            return true
        }
        for (child in component.components) {
            if (child is JComponent && containsLabelText(child, text)) {
                return true
            }
        }
        return false
    }

    private fun countScrollPanes(component: java.awt.Component): Int {
        val self = if (component is JScrollPane) 1 else 0
        if (component !is Container) {
            return self
        }
        return self + component.components.sumOf(::countScrollPanes)
    }

    private fun hasScrollPaneAncestor(component: java.awt.Component): Boolean {
        var parent = component.parent
        while (parent != null) {
            if (parent is JScrollPane) {
                return true
            }
            parent = parent.parent
        }
        return false
    }
}
