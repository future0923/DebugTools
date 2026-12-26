package io.github.future0923.debug.tools.idea.toolwindow

import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import com.intellij.ui.JBSplitter
import com.intellij.ui.SearchTextField
import com.intellij.ui.table.JBTable
import io.github.future0923.debug.tools.common.dto.RunDTO
import io.github.future0923.debug.tools.common.protocal.packet.Packet
import io.github.future0923.debug.tools.common.protocal.packet.response.RunTargetMethodResponsePacket
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.setting.InvokeRecordDefaultView
import io.github.future0923.debug.tools.idea.setting.LanguageSetting
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.invoke.MethodInvokePanel
import io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordStorageService
import io.github.future0923.debug.tools.idea.ui.main.ClassDataContext
import io.github.future0923.debug.tools.idea.ui.main.MethodDataContext
import io.github.future0923.debug.tools.idea.ui.main.QuickDebugRequestPanel
import java.awt.event.MouseEvent
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JTabbedPane
import javax.swing.JLabel
import javax.swing.JPopupMenu
import javax.swing.JTree
import javax.swing.SwingUtilities
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.tree.TreePath

/**
 * 校验工具窗口页面切换只在状态真实变化时刷新 toolbar，避免 action update 会话被重复排队。
 */
class DebugToolsToolWindowPanelTest : BasePlatformTestCase() {

    private lateinit var oldUserHome: String

    override fun setUp() {
        super.setUp()
        oldUserHome = System.getProperty("user.home")
        System.setProperty("user.home", Files.createTempDirectory("debug-tools-home").toString())
        DebugToolsGlobalSettingState.getInstance().invokeRecordEnabled = true
        DebugToolsGlobalSettingState.getInstance().invokeRecordDefaultView = InvokeRecordDefaultView.TREE
        DebugToolsGlobalSettingState.getInstance().invokeRecordDeduplicateSameMethod = false
        DebugToolsGlobalSettingState.getInstance().invokeRecordDeduplicateSameParameter = false
    }

    override fun tearDown() {
        try {
            System.setProperty("user.home", oldUserHome)
        } finally {
            super.tearDown()
        }
    }

    fun testShowingCurrentPageDoesNotRequestToolbarUpdate() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val updateCount = AtomicInteger()
            replacePageToolbarWithCountingProxy(panel, updateCount)

            panel.showPage(ToolWindowPageType.CONNECT)

            assertEquals(0, updateCount.get())
        } finally {
            panel.dispose()
        }
    }

    fun testSwitchingPageDoesNotRequestToolbarUpdate() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val updateCount = AtomicInteger()
            replacePageToolbarWithCountingProxy(panel, updateCount)

            panel.showPage(ToolWindowPageType.INVOKE)

            assertEquals(0, updateCount.get())
        } finally {
            panel.dispose()
        }
    }

    fun testPageToolbarContainsSqlHistoryPage() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val toolbar = findComponentByName(panel, "debug-tools-page-toolbar")
            val pageTypes = toolbar.getClientProperty("debug-tools-page-types") as List<*>

            assertTrue(pageTypes.contains(ToolWindowPageType.SQL_HISTORY.id))
        } finally {
            panel.dispose()
        }
    }

    fun testPageToolbarNavigationActionsUpdateOnBackgroundThread() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val toolbar = findComponentByName(panel, "debug-tools-page-toolbar")
            val pageActions = toolbar.getClientProperty("debug-tools-page-actions") as List<*>

            pageActions.filterIsInstance<AnAction>().forEach { action ->
                assertEquals(ActionUpdateThread.BGT, action.actionUpdateThread)
            }
        } finally {
            panel.dispose()
        }
    }

    fun testRecordPageUsesInvokeRecordPanel() {
        seedRecord(createRecord())
        val panel = DebugToolsToolWindowPanel(project)
        try {
            panel.showPage(ToolWindowPageType.RECORD)

            val recordPanel = findComponentByName(panel, "debug-tools-invoke-record-panel")
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            val toolbar = findComponentByName(recordPanel, "debug-tools-invoke-record-toolbar")

            waitForRowCount(table, 1)
            assertEquals(ToolWindowPageType.RECORD, panel.currentPage)
            assertEquals(5, table.columnCount)
            assertEquals(DebugToolsBundle.message("toolwindow.record.column.status"), table.getColumnName(0))
            assertEquals(DebugToolsBundle.message("toolwindow.record.column.method"), table.getColumnName(1))
            assertEquals(DebugToolsBundle.message("toolwindow.record.column.application"), table.getColumnName(2))
            assertEquals(DebugToolsBundle.message("toolwindow.record.column.time"), table.getColumnName(3))
            assertEquals(DebugToolsBundle.message("toolwindow.record.column.action"), table.getColumnName(4))
            assertEquals("128 ms", table.getValueAt(0, 0))
            assertEquals("DemoService.hello", table.getValueAt(0, 1))
            assertEquals("DemoApplication", table.getValueAt(0, 2))
            assertTableTooltip(table, 0, 1, "hello(String): String")
            assertTableTooltip(table, 0, 2, "<html>DemoApplication</html>")
            assertTrue(table.columnModel.getColumn(4).preferredWidth <= 104)
            assertTrue(table.columnModel.getColumn(4).preferredWidth >= 96)
            assertTrue(table.columnModel.getColumn(4).maxWidth <= 104)
            val renderer = table.columnModel.getColumn(4).cellRenderer
            val rendererComponent = renderer.getTableCellRendererComponent(table, table.getValueAt(0, 4), false, false, 0, 4) as javax.swing.JComponent
            assertEquals(
                listOf(
                    "io.github.future0923.debug.tools.idea.toolwindow.record.LocateInvokeRecordButton",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.RerunInvokeRecordButton",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.FillInvokeRecordRequestButton",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.MoreInvokeRecordButton",
                ),
                rendererComponent.getClientProperty("debug-tools-invoke-record-action-classes")
            )
            assertNotNull(toolbar)
            assertEquals(
                listOf(
                    "io.github.future0923.debug.tools.idea.toolwindow.record.ToggleInvokeRecordViewAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.RefreshInvokeRecordAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.ClearInvokeRecordAction",
                ),
                toolbar.getClientProperty("debug-tools-invoke-record-toolbar-action-classes")
            )
            assertFalse(containsComponentByType(recordPanel, JTabbedPane::class.java))
        } finally {
            panel.dispose()
        }
    }

    fun testRecordPageActionsRefreshAfterLanguageChange() {
        val state = DebugToolsGlobalSettingState.getInstance()
        val originalLanguage = state.language
        state.language = LanguageSetting.ENGLISH
        seedRecord(createRecord())
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            waitForRowCount(table, 1)
            recordPanel.javaClass.getDeclaredMethod("toggleView").apply {
                isAccessible = true
                invoke(recordPanel)
            }

            val tree = findComponentByName(recordPanel, "debug-tools-invoke-record-tree") as JTree
            assertEquals("Search method, class, parameters, or application", findComponentByType(recordPanel, SearchTextField::class.java).textEditor.emptyText.text)
            assertEquals("Locate Source", invokeRecordPopupActionText(tree, 0))

            state.language = LanguageSetting.CHINESE
            recordPanel.refreshBundle()

            assertEquals("搜索方法、类名、参数或应用", findComponentByType(recordPanel, SearchTextField::class.java).textEditor.emptyText.text)
            assertEquals("调用记录", tree.model.root.toString())
            assertEquals("定位源码", invokeRecordPopupActionText(tree, 0))
        } finally {
            state.language = originalLanguage
            recordPanel.dispose()
        }
    }

    fun testRecordPageDefaultsToConfiguredTreeView() {
        seedRecord(createRecord())
        DebugToolsGlobalSettingState.getInstance().invokeRecordDefaultView = InvokeRecordDefaultView.TREE
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            assertEquals("TREE", currentRecordViewName(recordPanel))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordPageCanDefaultToConfiguredListView() {
        seedRecord(createRecord())
        DebugToolsGlobalSettingState.getInstance().invokeRecordDefaultView = InvokeRecordDefaultView.LIST
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            assertEquals("LIST", currentRecordViewName(recordPanel))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordPageLoadsHistoryAsynchronously() {
        seedRecord(createRecord())
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable

            assertEquals(0, table.rowCount)

            waitForRowCount(table, 1)
            assertEquals("DemoService.hello", table.getValueAt(0, 1))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordWorkspaceKeepsEmptyDetailLower() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val workspace = findComponentByName(recordPanel, "debug-tools-invoke-record-workspace") as JBSplitter

            assertEquals(0.65f, workspace.proportion)
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordWorkspaceShowsDetailEquallyWhenContentOpens() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val workspace = findComponentByName(recordPanel, "debug-tools-invoke-record-workspace") as JBSplitter

            recordPanel.javaClass.getDeclaredMethod("showRecordResult", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, createRecord())
            }

            assertEquals(0.15f, workspace.proportion)
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordWorkspaceKeepsUserProportionWhenSwitchingVisibleDetail() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val workspace = findComponentByName(recordPanel, "debug-tools-invoke-record-workspace") as JBSplitter
            val showRecordResult = recordPanel.javaClass.getDeclaredMethod("showRecordResult", InvokeRecordDTO::class.java).apply {
                isAccessible = true
            }

            showRecordResult.invoke(recordPanel, createRecord())
            workspace.proportion = 0.62f
            showRecordResult.invoke(recordPanel, createRecord(id = "record-2", identity = "identity-2"))

            assertEquals(0.62f, workspace.proportion)
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordPageCanToggleBetweenListAndTree() {
        seedRecord(createRecord())
        seedRecord(
            createRecord(
                id = "record-2",
                identity = "identity-2",
                methodName = "world",
                methodSignature = "world(): void",
                methodDescriptor = "()V",
                durationMillis = 41,
            )
        )
        val panel = DebugToolsToolWindowPanel(project)
        try {
            panel.showPage(ToolWindowPageType.RECORD)

            val recordPanel = findComponentByName(panel, "debug-tools-invoke-record-panel")
            val invokeRecordPanelClass = recordPanel.javaClass
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            waitForRowCount(table, 2)
            invokeRecordPanelClass.getDeclaredMethod("toggleView").apply {
                isAccessible = true
                invoke(recordPanel)
            }

            val tree = findComponentByName(recordPanel, "debug-tools-invoke-record-tree") as JTree
            val dateNode = tree.model.getChild(tree.model.root, 0)
            val applicationNode = tree.model.getChild(dateNode, 0)
            val methodNode = tree.model.getChild(applicationNode, 0)

            assertEquals(DebugToolsBundle.message("toolwindow.record.title"), tree.model.root.toString())
            assertEquals("2025-05-15", dateNode.toString())
            assertEquals("DemoApplication", applicationNode.toString())
            assertEquals("DemoService.world", methodNode.toString())
            assertEquals("world(): void", tree.getToolTipText(mouseEventForNode(tree, methodNode)))
            assertEquals("<html>DemoApplication</html>", tree.getToolTipText(mouseEventForNode(tree, applicationNode)))
            assertTrue(tree.cellRenderer.javaClass.name.endsWith("InvokeRecordTreeCellRenderer"))
            assertEquals(0, tree.border.getBorderInsets(tree).left)
            assertEquals("io.github.future0923.debug.tools.idea.model.InvokeRecordDTO", methodNode.javaClass.getMethod("getUserObject").invoke(methodNode).javaClass.name)
            assertEquals(
                listOf(
                    "io.github.future0923.debug.tools.idea.toolwindow.record.LocateInvokeRecordSourceAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.RerunInvokeRecordAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.FillInvokeRecordRequestAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.ShowInvokeRecordResultAction",
                    "io.github.future0923.debug.tools.idea.toolwindow.record.DeleteInvokeRecordAction",
                ),
                (tree.getClientProperty("debug-tools-invoke-record-popup-menu") as JPopupMenu)
                    .getClientProperty("debug-tools-invoke-record-popup-action-classes")
            )
            val secondMethodNode = tree.model.getChild(applicationNode, 1)
            tree.selectionPath = TreePath((methodNode as javax.swing.tree.DefaultMutableTreeNode).path)
            tree.setSize(480, tree.preferredSize.height)
            val secondMethodRow = findRowByNode(tree, secondMethodNode)
            val secondMethodBounds = tree.getRowBounds(secondMethodRow)

            tree.mouseListeners.forEach {
                it.mouseReleased(
                MouseEvent(
                    tree,
                    MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(),
                    MouseEvent.BUTTON3_DOWN_MASK,
                    tree.width - 4,
                    secondMethodBounds.y + secondMethodBounds.height / 2,
                    1,
                    true,
                    MouseEvent.BUTTON3
                )
                )
            }

            assertEquals(secondMethodNode, tree.selectionPath.lastPathComponent)
            assertSame(
                secondMethodNode.javaClass.getMethod("getUserObject").invoke(secondMethodNode),
                tree.getClientProperty("debug-tools-invoke-record-popup-record"),
            )

            val firstMethodBounds = tree.getRowBounds(findRowByNode(tree, methodNode))
            tree.mouseListeners.forEach {
                it.mouseReleased(
                MouseEvent(
                    tree,
                    MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(),
                    MouseEvent.BUTTON3_DOWN_MASK,
                    tree.width - 4,
                    firstMethodBounds.y + firstMethodBounds.height / 2,
                    1,
                    true,
                    MouseEvent.BUTTON3
                )
                )
            }

            assertSame(
                methodNode.javaClass.getMethod("getUserObject").invoke(methodNode),
                tree.getClientProperty("debug-tools-invoke-record-popup-record"),
            )

            invokeRecordPanelClass.getDeclaredMethod("toggleView").apply {
                isAccessible = true
                invoke(recordPanel)
            }

            assertNotNull(findComponentByName(recordPanel, "debug-tools-invoke-record-table"))
        } finally {
            panel.dispose()
        }
    }

    fun testRecordPageSearchFiltersTreeAndTableByParameters() {
        seedRecord(createRecord(parameterJson = """{"name":"debug"}"""))
        seedRecord(
            createRecord(
                id = "record-2",
                identity = "identity-2",
                methodName = "world",
                methodSignature = "world(): void",
                methodDescriptor = "()V",
                parameterJson = """{"name":"history"}""",
            )
        )
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            val tree = findComponentByName(recordPanel, "debug-tools-invoke-record-tree") as JTree
            val searchField = findComponentByType(recordPanel, SearchTextField::class.java)
            waitForRowCount(table, 2)

            searchField.text = "history"
            waitForEdtEvents()

            assertEquals(1, table.rowCount)
            assertEquals("DemoService.world", table.getValueAt(0, 1))
            assertEquals(1, tree.model.getChildCount(tree.model.root))
            val dateNode = tree.model.getChild(tree.model.root, 0)
            val applicationNode = tree.model.getChild(dateNode, 0)
            assertEquals(1, tree.model.getChildCount(applicationNode))
            assertEquals("DemoService.world", tree.model.getChild(applicationNode, 0).toString())

            searchField.text = "missing"
            waitForEdtEvents()

            assertEquals(0, table.rowCount)
            assertEquals(0, tree.model.getChildCount(tree.model.root))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordApplicationColumnShowsShortNameAndFullNameTooltip() {
        seedRecord(createRecord(applicationName = "io.github.demo.DemoApplication"))
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            waitForRowCount(table, 1)

            assertEquals("DemoApplication", table.getValueAt(0, 2))
            assertTableTooltip(table, 0, 2, "<html>io.github.demo.DemoApplication</html>")
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordApplicationColumnTooltipUsesStoredRunContextSnapshot() {
        ProjectState.getInstance(project).connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "test-connection",
        )
        ProjectState.getInstance(project).setRunContext(
            "1001",
            ProjectState.RunContext(
                mainClassName = "io.github.demo.DemoApplication",
                configurationName = "DemoApplication",
                configurationModuleName = "debug-tools-demo",
                mainClassModuleName = null,
                projectName = "debug-tools",
            )
        )
        val record = createRecord(applicationName = "io.github.demo.DemoApplication").apply {
            applicationModuleName = "debug-tools-demo"
            applicationProjectName = "debug-tools"
        }
        seedRecord(record)
        ProjectState.getInstance(project).closeConnection("test-connection")
        ProjectState.getInstance(project).removeRunContext("1001")
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            waitForRowCount(table, 1)

            val tooltip = tableTooltip(table, 0, 2)
            assertTrue(tooltip.startsWith("<html>"))
            assertTrue(tooltip.contains("io.github.demo.DemoApplication"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.module")))
            assertTrue(tooltip.contains("debug-tools-demo"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.project")))
            assertTrue(tooltip.contains("debug-tools"))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordTreeApplicationTooltipUsesStoredRunContextSnapshot() {
        ProjectState.getInstance(project).connectApplication(
            applicationName = "io.github.demo.DemoApplication",
            pid = "1001",
            host = "127.0.0.1",
            port = 10001,
            httpPort = 10002,
            connectionId = "test-connection",
        )
        ProjectState.getInstance(project).setRunContext(
            "1001",
            ProjectState.RunContext(
                mainClassName = "io.github.demo.DemoApplication",
                configurationName = "DemoApplication",
                configurationModuleName = "debug-tools-demo",
                mainClassModuleName = null,
                projectName = "debug-tools",
            )
        )
        val record = createRecord(applicationName = "io.github.demo.DemoApplication").apply {
            applicationModuleName = "debug-tools-demo"
            applicationProjectName = "debug-tools"
        }
        seedRecord(record)
        ProjectState.getInstance(project).closeConnection("test-connection")
        ProjectState.getInstance(project).removeRunContext("1001")
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            waitForRowCount(table, 1)
            val tree = findComponentByName(recordPanel, "debug-tools-invoke-record-tree") as JTree
            val dateNode = tree.model.getChild(tree.model.root, 0)
            val applicationNode = tree.model.getChild(dateNode, 0)

            val tooltip = tree.getToolTipText(mouseEventForNode(tree, applicationNode))
            assertTrue(tooltip.startsWith("<html>"))
            assertTrue(tooltip.contains("io.github.demo.DemoApplication"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.module")))
            assertTrue(tooltip.contains("debug-tools-demo"))
            assertTrue(tooltip.contains(DebugToolsBundle.message("attach.server.project")))
            assertTrue(tooltip.contains("debug-tools"))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordResultPanelShowsStoredSuccessResult() {
        seedRecord(createRecord(resultJson = """{"result":"history"}"""))
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val table = findComponentByName(recordPanel, "debug-tools-invoke-record-table") as JBTable
            waitForRowCount(table, 1)

            recordPanel.javaClass.getDeclaredMethod("showRecordResultForTest", Int::class.javaPrimitiveType).apply {
                isAccessible = true
                invoke(recordPanel, 0)
            }

            val resultPanel = findComponentByName(recordPanel, "debug-tools-invoke-record-result-panel")
            assertEquals("debug-tools-invoke-record-result-json", resultPanel.getClientProperty("debug-tools-invoke-record-result-kind"))
            assertEquals("DemoService.hello", findComponentByName(recordPanel, "debug-tools-invoke-record-result-method").getClientProperty("debug-tools-text"))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordResultPanelShowsStoredFailureThrowable() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            recordPanel.javaClass.getDeclaredMethod("showRecordResult", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(
                    recordPanel,
                    createRecord(status = RunStatus.FAILED, throwable = "java.lang.IllegalStateException: boom")
                )
            }

            val resultPanel = findComponentByName(recordPanel, "debug-tools-invoke-record-result-panel")
            assertEquals("debug-tools-invoke-record-result-console", resultPanel.getClientProperty("debug-tools-invoke-record-result-kind"))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordResultPanelShowsTostringAndJsonTabsWhenBothWereViewed() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            recordPanel.javaClass.getDeclaredMethod("showRecordResult", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(
                    recordPanel,
                    createRecord(
                        resultJson = "DemoService.Result(name=debug)",
                        resultJsonText = """{"name":"debug"}"""
                    )
                )
            }

            val tabbedPane = findComponentByType(recordPanel, JTabbedPane::class.java)
            assertEquals(DebugToolsBundle.message("result.tab.to.string"), tabbedPane.getTitleAt(0))
            assertEquals(DebugToolsBundle.message("result.tab.json"), tabbedPane.getTitleAt(1))
            assertEquals(0, tabbedPane.selectedIndex)
            assertEquals(
                "debug-tools-invoke-record-result-tabs",
                findComponentByName(recordPanel, "debug-tools-invoke-record-result-panel")
                    .getClientProperty("debug-tools-invoke-record-result-kind")
            )
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordResultPanelShowsStoredJsonWhenOnlyJsonWasViewed() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            recordPanel.javaClass.getDeclaredMethod("showRecordResult", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, createRecord(resultJson = null, resultJsonText = """{"name":"debug"}"""))
            }

            val resultPanel = findComponentByName(recordPanel, "debug-tools-invoke-record-result-panel")
            assertEquals("debug-tools-invoke-record-result-json", resultPanel.getClientProperty("debug-tools-invoke-record-result-kind"))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordFillRequestShowsRestoredMethodPanelBelowHistory() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
            val record = createRecord(
                className = "demo.DemoService",
                parameterJson = """{"name":"history"}""",
            ).apply {
                formatRunDTO(RunDTO())
            }

            recordPanel.javaClass.getDeclaredMethod("showRecordRequest", MethodDataContext::class.java, InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, createMethodDataContext(), record)
            }

            val methodPanel = findComponentByType(recordPanel, MethodInvokePanel::class.java)
            val requestPanel = findComponentByType(methodPanel, QuickDebugRequestPanel::class.java)
            assertEquals("DemoService.hello", findComponentByName(recordPanel, "debug-tools-invoke-record-result-method").getClientProperty("debug-tools-text"))
            assertEquals("""{"name":"history"}""", requestPanel.getFormData().paramText)
        } finally {
            panel.dispose()
        }
    }

    fun testRecordFillRequestShowsNotFoundWhenMethodResolveFails() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            recordPanel.javaClass.getDeclaredMethod("fillRecordRequestInDetail", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, createRecord(className = "demo.MissingService"))
            }
            waitForCondition {
                (findComponentByName(
                    recordPanel,
                    "debug-tools-invoke-record-result-panel"
                ).components.singleOrNull() as? JLabel)?.text ==
                        DebugToolsBundle.message("toolwindow.record.result.method.not.found")
            }

            val methodLabel = findComponentByName(recordPanel, "debug-tools-invoke-record-result-method")
            assertEquals("DemoService.hello", methodLabel.getClientProperty("debug-tools-text"))
            assertEquals(
                DebugToolsBundle.message("toolwindow.record.result.method.not.found"),
                (findComponentByName(
                    recordPanel,
                    "debug-tools-invoke-record-result-panel"
                ).components.single() as JLabel).text
            )
            assertFalse(containsComponentByType(recordPanel, MethodInvokePanel::class.java))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordFillRequestFallsBackToStoredSourceFileWhenClassIsOutsideProjectIndex() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val method = createSourceBackedMethod()
            val record = createRecord(
                className = "demo.MissingService",
                sourceFileUrl = method.containingFile.virtualFile.url,
                sourceFilePath = method.containingFile.virtualFile.path,
                sourceTextOffset = method.textOffset,
            ).apply {
                formatRunDTO(RunDTO())
            }

            recordPanel.javaClass.getDeclaredMethod("fillRecordRequestInDetail", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, record)
            }
            waitForCondition { containsComponentByType(recordPanel, MethodInvokePanel::class.java) }

            assertTrue(containsComponentByType(recordPanel, MethodInvokePanel::class.java))
        } finally {
            recordPanel.dispose()
        }
    }

    fun testRecordDetailCanBeClosedBackToEmptyState() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val resultContainer = findComponentByName(recordPanel, "debug-tools-invoke-record-result-container")
            val record = createRecord().apply {
                formatRunDTO(RunDTO())
            }
            recordPanel.javaClass.getDeclaredMethod("showRecordRequest", MethodDataContext::class.java, InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, createMethodDataContext(), record)
            }

            assertTrue(containsComponentByType(recordPanel, MethodInvokePanel::class.java))
            assertEquals(
                listOf("io.github.future0923.debug.tools.idea.toolwindow.record.CloseInvokeRecordDetailAction"),
                findComponentByName(recordPanel, "debug-tools-invoke-record-result-close-toolbar")
                    .getClientProperty("debug-tools-invoke-record-result-close-action-classes")
            )

            recordPanel.javaClass.getDeclaredMethod("closeDetailForTest").apply {
                isAccessible = true
                invoke(recordPanel)
            }

            assertFalse(containsComponentByType(recordPanel, MethodInvokePanel::class.java))
            assertFalse(resultContainer.isVisible)
            assertEquals(
                DebugToolsBundle.message("toolwindow.record.result.empty"),
                findComponentByName(recordPanel, "debug-tools-invoke-record-result-method").getClientProperty("debug-tools-text")
            )
            assertEquals(
                "debug-tools-invoke-record-result-empty",
                findComponentByName(recordPanel, "debug-tools-invoke-record-result-panel")
                    .getClientProperty("debug-tools-invoke-record-result-kind")
            )
        } finally {
            recordPanel.dispose()
        }
    }

    fun testEmptyRecordDetailCanBeClosedAndReopened() {
        val recordPanel = io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel(project)
        try {
            val resultContainer = findComponentByName(recordPanel, "debug-tools-invoke-record-result-container")

            assertTrue(resultContainer.isVisible)

            recordPanel.javaClass.getDeclaredMethod("closeDetailForTest").apply {
                isAccessible = true
                invoke(recordPanel)
            }

            assertFalse(resultContainer.isVisible)

            recordPanel.javaClass.getDeclaredMethod("showRecordResult", InvokeRecordDTO::class.java).apply {
                isAccessible = true
                invoke(recordPanel, createRecord())
            }

            assertTrue(resultContainer.isVisible)
        } finally {
            recordPanel.dispose()
        }
    }

    private fun findRowByNode(tree: JTree, node: Any): Int {
        for (row in 0 until tree.rowCount) {
            if (tree.getPathForRow(row).lastPathComponent == node) {
                return row
            }
        }
        error("Tree row not found for $node")
    }

    private fun assertTableTooltip(table: JBTable, row: Int, column: Int, expected: String) {
        assertEquals(expected, tableTooltip(table, row, column))
    }

    private fun tableTooltip(table: JBTable, row: Int, column: Int): String {
        val renderer = table.getCellRenderer(row, column)
        val component = renderer.getTableCellRendererComponent(
            table,
            table.getValueAt(row, column),
            false,
            false,
            row,
            column
        )
        return (component as DefaultTableCellRenderer).toolTipText
    }

    private fun invokeRecordPopupActionText(tree: JTree, index: Int): String? {
        val popupMenu = tree.getClientProperty("debug-tools-invoke-record-popup-menu") as JPopupMenu
        val children = popupMenu.getClientProperty("debug-tools-invoke-record-popup-actions") as List<*>
        return (children[index] as AnAction).templatePresentation.text
    }

    private fun mouseEventForNode(tree: JTree, node: Any): MouseEvent {
        val row = findRowByNode(tree, node)
        val bounds = tree.getRowBounds(row)
        return MouseEvent(
            tree,
            MouseEvent.MOUSE_MOVED,
            System.currentTimeMillis(),
            0,
            bounds.x + 4,
            bounds.y + bounds.height / 2,
            0,
            false,
        )
    }

    private fun seedRecord(record: InvokeRecordDTO) {
        InvokeRecordStorageService.getInstance(project).appendRunning(record)
        InvokeRecordStorageService.getInstance(project).updateResponse(
            record.identity,
            RunTargetMethodResponsePacket().apply {
                resultFlag = Packet.SUCCESS
                applicationName = record.applicationName
                printResult = record.resultJson
                duration = record.durationMillis
            }
        )
    }

    private fun createRecord(
        id: String = "record-1",
        identity: String = "identity-1",
        methodName: String = "hello",
        methodSignature: String = "hello(String): String",
        methodDescriptor: String = "(Ljava/lang/String;)Ljava/lang/String;",
        durationMillis: Long = 128,
        applicationName: String = "DemoApplication",
        className: String = "demo.DemoService",
        parameterJson: String = """{"name":"debug"}""",
        status: RunStatus = RunStatus.SUCCESS,
        resultJson: String? = """{"result":"ok"}""",
        resultJsonText: String? = null,
        throwable: String? = null,
        sourceFileUrl: String? = null,
        sourceFilePath: String? = null,
        sourceTextOffset: Int? = null,
    ): InvokeRecordDTO {
        return InvokeRecordDTO(
            id = id,
            identity = identity,
            applicationName = applicationName,
            connectionId = "test-connection",
            className = className,
            classSimpleName = "DemoService",
            methodName = methodName,
            methodSignature = methodSignature,
            methodDescriptor = methodDescriptor,
            status = status,
            durationMillis = durationMillis,
            startTimeMillis = 1_747_304_520_000L,
            parameterTypes = listOf("java.lang.String"),
            parameterJson = parameterJson,
            resultJson = resultJson,
            resultJsonText = resultJsonText,
            throwable = throwable,
            sourceFileUrl = sourceFileUrl,
            sourceFilePath = sourceFilePath,
            sourceTextOffset = sourceTextOffset,
        )
    }

    private fun createMethodDataContext(): MethodDataContext {
        val file = myFixture.configureByText(
            "DemoService.java",
            """
                package demo;

                class DemoService {
                    String hello(String name) {
                        return name;
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val psiClass: PsiClass = file.classes.single()
        val psiMethod = psiClass.methods.single()
        return MethodDataContext(ClassDataContext(psiClass), psiMethod)
    }

    private fun createSourceBackedMethod(): PsiMethod = createMethodDataContext().psiMethod

    fun testSwitchingToSqlHistoryPageDoesNotReloadHistoryPanel() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val sqlHistoryPanel = DebugToolsToolWindowPanel::class.java.getDeclaredField("sqlHistoryPanel").run {
                isAccessible = true
                get(panel)
            }
            val reloadCount = sqlHistoryPanel.javaClass.getDeclaredField("reloadCountForTest").run {
                isAccessible = true
                get(sqlHistoryPanel) as AtomicInteger
            }
            val before = reloadCount.get()

            panel.showPage(ToolWindowPageType.SQL_HISTORY)

            assertEquals(before, reloadCount.get())
        } finally {
            panel.dispose()
        }
    }

    fun testOpenSqlHistorySwitchesPageAndSearchesApplication() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            panel.openSqlHistory("DemoApplication")

            val sqlHistoryPanel = DebugToolsToolWindowPanel::class.java.getDeclaredField("sqlHistoryPanel").run {
                isAccessible = true
                get(panel)
            } as javax.swing.JComponent
            val searchField = findComponentByType(sqlHistoryPanel, SearchTextField::class.java)

            assertEquals(ToolWindowPageType.SQL_HISTORY, panel.currentPage)
            assertEquals("DemoApplication", searchField.text)
        } finally {
            panel.dispose()
        }
    }

    fun testRestoreInvokeRecordSwitchesToInvokePageAndFillsRequest() {
        val panel = DebugToolsToolWindowPanel(project)
        try {
            val record = createRecord(parameterJson = """{"name":"history"}""").apply {
                formatRunDTO(RunDTO())
            }

            panel.restoreInvokeRecord(createMethodDataContext(), record)

            val requestPanel = findComponentByType(panel, QuickDebugRequestPanel::class.java)
            assertEquals(ToolWindowPageType.INVOKE, panel.currentPage)
            assertEquals("""{"name":"history"}""", requestPanel.getFormData().paramText)
        } finally {
            panel.dispose()
        }
    }

    /**
     * 用代理只统计 updateActionsAsync 调用，其他行为继续委托给真实 ActionToolbar。
     */
    private fun replacePageToolbarWithCountingProxy(
        panel: DebugToolsToolWindowPanel,
        updateCount: AtomicInteger,
    ) {
        val field = DebugToolsToolWindowPanel::class.java.getDeclaredField("pageToolbar").apply {
            isAccessible = true
        }
        val original = field.get(panel) as ActionToolbar
        val proxy = Proxy.newProxyInstance(
            ActionToolbar::class.java.classLoader,
            arrayOf(ActionToolbar::class.java),
        ) { _, method, args ->
            if (method.name == "updateActionsAsync" && method.parameterCount == 0) {
                updateCount.incrementAndGet()
            }
            method.invoke(original, *(args ?: emptyArray()))
        } as ActionToolbar
        field.set(panel, proxy)
    }

    private fun findComponentByName(component: java.awt.Component, name: String): javax.swing.JComponent {
        if (component is javax.swing.JComponent && component.name == name) {
            return component
        }
        if (component is java.awt.Container) {
            component.components.forEach {
                runCatching { return findComponentByName(it, name) }
            }
        }
        error("Component not found: $name")
    }

    private fun <T : javax.swing.JComponent> findComponentByType(component: java.awt.Component, type: Class<T>): T {
        if (type.isInstance(component)) {
            return type.cast(component)
        }
        if (component is java.awt.Container) {
            component.components.forEach {
                runCatching { return findComponentByType(it, type) }
            }
        }
        error("Component of type ${type.simpleName} not found")
    }

    private fun containsComponentByType(component: java.awt.Component, type: Class<out javax.swing.JComponent>): Boolean {
        if (type.isInstance(component)) {
            return true
        }
        if (component is java.awt.Container) {
            return component.components.any { containsComponentByType(it, type) }
        }
        return false
    }

    private fun waitForRowCount(table: javax.swing.JTable, expected: Int) {
        repeat(50) {
            waitForEdtEvents()
            if (table.rowCount == expected) {
                return
            }
            Thread.sleep(50)
        }
        assertEquals(expected, table.rowCount)
    }

    private fun waitForEdtEvents() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeAndWait { }
        } else {
            UIUtil.dispatchAllInvocationEvents()
        }
    }

    private fun waitForCondition(condition: () -> Boolean) {
        repeat(50) {
            waitForEdtEvents()
            if (condition()) {
                return
            }
            Thread.sleep(50)
        }
        assertTrue(condition())
    }

    private fun currentRecordViewName(recordPanel: io.github.future0923.debug.tools.idea.toolwindow.record.InvokeRecordPanel): String {
        val field = recordPanel.javaClass.getDeclaredField("currentView").apply {
            isAccessible = true
        }
        return (field.get(recordPanel) as Enum<*>).name
    }
}
