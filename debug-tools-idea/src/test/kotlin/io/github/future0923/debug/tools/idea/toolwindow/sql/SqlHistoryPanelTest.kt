package io.github.future0923.debug.tools.idea.toolwindow.sql

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import com.intellij.ui.SearchTextField
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import java.nio.file.Files
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JTable
import javax.swing.SwingUtilities
import javax.swing.table.DefaultTableCellRenderer

/**
 * 校验 SQL 历史页面只展示应用、日期和行内操作。
 */
class SqlHistoryPanelTest : BasePlatformTestCase() {

    private lateinit var oldUserHome: String

    override fun setUp() {
        super.setUp()
        oldUserHome = System.getProperty("user.home")
        System.setProperty("user.home", Files.createTempDirectory("debug-tools-home").toString())
    }

    override fun tearDown() {
        try {
            System.setProperty("user.home", oldUserHome)
        } finally {
            super.tearDown()
        }
    }

    fun testPanelUsesSearchAndApplicationDateActionColumns() {
        val panel = SqlHistoryPanel(project)

        val searchField = findComponentByType(panel, SearchTextField::class.java)
        val table = findComponentByType(panel, JTable::class.java)

        assertNotNull(searchField)
        assertEquals(3, table.columnCount)
        assertEquals(DebugToolsBundle.message("toolwindow.sql.history.column.application"), table.getColumnName(0))
        assertEquals(DebugToolsBundle.message("toolwindow.sql.history.column.date"), table.getColumnName(1))
        assertEquals(DebugToolsBundle.message("toolwindow.sql.history.column.action"), table.getColumnName(2))
        assertNotNull(table.getClientProperty("Table.focusCellHighlightBorder"))
    }

    fun testSearchFiltersByApplicationAndDate() {
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/order-service/2026-05-14.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/user-center/2026-05-13.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        val panel = SqlHistoryPanel(project)

        val searchField = findComponentByType(panel, SearchTextField::class.java)
        val table = findComponentByType(panel, JTable::class.java)
        waitForRowCount(table, 2)
        searchField.text = "user"

        assertEquals(1, table.rowCount)
        assertEquals("user-center", table.getValueAt(0, 0))
    }

    fun testActionColumnContainsOpenRevealAndDeleteButtons() {
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/order-service/2026-05-14.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        val panel = SqlHistoryPanel(project)
        val table = findComponentByType(panel, JTable::class.java)
        waitForRowCount(table, 1)
        val renderer = table.columnModel.getColumn(2).cellRenderer
        val rendererComponent = renderer.getTableCellRendererComponent(
            table,
            table.getValueAt(0, 2),
            false,
            false,
            0,
            2
        ) as JComponent

        val actionClasses =
            @Suppress("UNCHECKED_CAST")
            rendererComponent.getClientProperty(SQL_HISTORY_ACTION_CLASSES_PROPERTY) as List<String>

        assertTrue(actionClasses.any { it.endsWith("OpenSqlFileButton") })
        assertTrue(actionClasses.any { it.endsWith("RevealSqlFileButton") })
        assertTrue(actionClasses.any { it.endsWith("DeleteSqlFileButton") })
        assertTrue(rendererComponent.preferredSize.width > 0)
        assertTrue(table.columnModel.getColumn(2).preferredWidth <= 80)
        assertTrue(table.columnModel.getColumn(2).preferredWidth >= 72)
        assertTrue(table.columnModel.getColumn(2).maxWidth <= 80)
    }

    fun testTextCellRendererDoesNotPaintFocusBorder() {
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/order-service/2026-05-14.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        val panel = SqlHistoryPanel(project)
        val table = findComponentByType(panel, JTable::class.java)
        waitForRowCount(table, 1)
        val renderer = table.getCellRenderer(0, 0)
        val component = renderer.getTableCellRendererComponent(
            table,
            table.getValueAt(0, 0),
            true,
            true,
            0,
            0
        ) as JComponent

        assertEquals(0, component.border.getBorderInsets(component).top)
    }

    fun testDateColumnUsesCompactFixedWidthAndApplicationHasTooltip() {
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/very-long-application-name/2026-05-14.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        val panel = SqlHistoryPanel(project)
        val table = findComponentByType(panel, JTable::class.java)
        waitForRowCount(table, 1)

        assertTrue(table.columnModel.getColumn(1).maxWidth <= 116)
        val renderer = table.getCellRenderer(0, 0)
        val component = renderer.getTableCellRendererComponent(
            table,
            table.getValueAt(0, 0),
            false,
            false,
            0,
            0
        ) as DefaultTableCellRenderer

        assertEquals("very-long-application-name", component.toolTipText)
    }

    fun testRefreshActionReloadsSqlHistory() {
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/order-service/2026-05-14.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        val panel = SqlHistoryPanel(project)
        val table = findComponentByType(panel, JTable::class.java)
        waitForRowCount(table, 1)
        assertEquals(1, table.rowCount)

        java.io.File(System.getProperty("user.home"), ".debugTools/sql/user-center/2026-05-15.sql").apply {
            parentFile.mkdirs()
            writeText("select 2;", Charsets.UTF_8)
        }
        assertEquals(1, table.rowCount)

        panel.refreshActionForTest()

        waitForRowCount(table, 2)
        assertEquals(2, table.rowCount)
        assertEquals("user-center", table.getValueAt(0, 0))
    }

    fun testRefreshCancelsActionCellEditing() {
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/order-service/2026-05-14.sql").apply {
            parentFile.mkdirs()
            writeText("select 1;", Charsets.UTF_8)
        }
        java.io.File(System.getProperty("user.home"), ".debugTools/sql/user-center/2026-05-15.sql").apply {
            parentFile.mkdirs()
            writeText("select 2;", Charsets.UTF_8)
        }
        val panel = SqlHistoryPanel(project)
        val table = findComponentByType(panel, JTable::class.java)
        waitForRowCount(table, 2)

        assertTrue(table.editCellAt(1, 2))
        assertTrue(table.isEditing)

        java.io.File(System.getProperty("user.home"), ".debugTools/sql/order-service/2026-05-14.sql").delete()
        panel.refreshActionForTest()

        waitForRowCount(table, 1)
        assertFalse(table.isEditing)
    }

    fun testToolbarContainsRefreshAction() {
        val panel = SqlHistoryPanel(project)
        val toolbar = findComponentByName(panel, SQL_HISTORY_TOOLBAR_NAME)
        val actionClasses =
            @Suppress("UNCHECKED_CAST")
            toolbar.getClientProperty(SQL_HISTORY_TOOLBAR_ACTION_CLASSES_PROPERTY) as List<String>

        assertTrue(actionClasses.any { it.endsWith("RefreshSqlHistoryAction") })
    }

    fun testHistoryLoadsInitialPageAndCanLoadMore() {
        repeat(101) {
            java.io.File(System.getProperty("user.home"), ".debugTools/sql/app-$it/2026-05-15.sql").apply {
                parentFile.mkdirs()
                writeText("select $it;", Charsets.UTF_8)
            }
        }
        val panel = SqlHistoryPanel(project)
        val table = findComponentByType(panel, JTable::class.java)
        val statusLabel = findComponentByName(panel, SQL_HISTORY_STATUS_LABEL_NAME) as JLabel
        val loadMoreButton = findComponentByName(panel, SQL_HISTORY_LOAD_MORE_BUTTON_NAME) as JButton

        waitForRowCount(table, 50)

        assertEquals(DebugToolsBundle.message("toolwindow.sql.history.page.status", 50, 101), statusLabel.text)
        assertTrue(loadMoreButton.isVisible)

        clickButton(loadMoreButton)

        waitForRowCount(table, 100)
        assertEquals(DebugToolsBundle.message("toolwindow.sql.history.page.status", 100, 101), statusLabel.text)
        assertTrue(loadMoreButton.isVisible)
    }

    private fun <T : JComponent> findComponentByType(component: JComponent, type: Class<T>): T {
        return findComponentsByType(component, type).first()
    }

    private fun findComponentByName(component: java.awt.Component, name: String): JComponent {
        if (component is JComponent && component.name == name) {
            return component
        }
        if (component is java.awt.Container) {
            component.components.forEach {
                runCatching { return findComponentByName(it, name) }
            }
        }
        error("Component not found: $name")
    }

    private fun waitForRowCount(table: JTable, expected: Int) {
        repeat(50) {
            if (!SwingUtilities.isEventDispatchThread()) {
                SwingUtilities.invokeAndWait { }
            } else {
                UIUtil.dispatchAllInvocationEvents()
            }
            if (table.rowCount == expected) {
                return
            }
            Thread.sleep(50)
        }
        assertEquals(expected, table.rowCount)
    }

    private fun clickButton(button: JButton) {
        if (SwingUtilities.isEventDispatchThread()) {
            button.doClick()
        } else {
            SwingUtilities.invokeAndWait {
                button.doClick()
            }
        }
    }

    private fun <T : JComponent> findComponentsByType(component: JComponent, type: Class<T>): List<T> {
        val result = mutableListOf<T>()
        fun visit(current: java.awt.Component) {
            if (type.isInstance(current)) {
                result.add(type.cast(current))
            }
            if (current is java.awt.Container) {
                current.components.forEach(::visit)
            }
        }
        visit(component)
        return result
    }
}
