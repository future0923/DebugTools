package io.github.future0923.debug.tools.idea.ui.table.header

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.table.definition.DataType
import java.awt.Color
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JTable

/**
 * 校验方法 Header 页在同一张表中展示继承 Header，同时保存时只保留方法行。
 */
class HeaderTablePanelSourceRowsTest : BasePlatformTestCase() {

    fun testInheritedRowsShareMethodHeaderTableButDoNotSaveAsMethodHeaders() {
        val panel = HeaderTablePanel(project, showMethodSourceTag = true)

        panel.addRowData("Method-Token", "method")
        panel.setInheritedHeaderRows(
            listOf(
                HeaderDisplayRow("Connection-Token", "connection", HeaderDisplaySource.CONNECTION, editable = false),
                HeaderDisplayRow("Global-Token", "global", HeaderDisplaySource.GLOBAL, editable = false),
            )
        )

        assertEquals(3, panel.getTable().rowCount)
        assertEquals(
            mapOf("Method-Token" to "method"),
            panel.getHeaderMap(DataType.SELECTED),
        )
        assertFalse(panel.getTable().isCellEditable(0, 1))
        assertTrue(panel.getTable().isCellEditable(0, 2))
        assertTrue(panel.getTable().isCellEditable(0, 3))
        assertFalse(panel.getTable().isCellEditable(1, 1))
        assertTrue(panel.getTable().isCellEditable(1, 2))
        assertTrue(panel.getTable().isCellEditable(1, 3))
        assertTrue(panel.getTable().isCellEditable(2, 1))
    }

    fun testInheritedRowsStayAboveMethodRows() {
        val panel = HeaderTablePanel(project, showMethodSourceTag = true)
        panel.addRowData("Method-Token", "method")
        val inheritedRows = listOf(
            HeaderDisplayRow("Global-Token", "global", HeaderDisplaySource.GLOBAL, editable = false),
        )
        panel.setInheritedHeaderRows(inheritedRows)

        panel.addRowData(arrayOf(true, "", "", ""))

        assertEquals(3, panel.getTable().rowCount)
        assertEquals(HeaderDisplaySource.GLOBAL, panel.sourceAt(0))
        assertEquals(HeaderDisplaySource.METHOD, panel.sourceAt(1))
        assertEquals(HeaderDisplaySource.METHOD, panel.sourceAt(2))
        assertEquals("Global-Token", panel.getValueAt(0, 1))
        assertEquals("Method-Token", panel.getValueAt(1, 1))
        assertEquals("", panel.getValueAt(2, 1))
    }

    fun testActionButtonsMatchHeaderSource() {
        val panel = HeaderTablePanel(project, mode = HeaderTableMode.METHOD_LAYERED)
        panel.addRowData("Method-Token", "method")
        panel.setInheritedHeaderRows(
            listOf(
                HeaderDisplayRow("Global-Token", "global", HeaderDisplaySource.GLOBAL, editable = false),
                HeaderDisplayRow("Connection-Token", "connection", HeaderDisplaySource.CONNECTION, editable = false),
            )
        )

        assertEquals(2, rowActionsAt(panel, 0).size)
        assertEquals(3, rowActionsAt(panel, 1).size)
        assertEquals(3, rowActionsAt(panel, 2).size)
    }

    fun testProjectSettingsRowsUseProjectSourceAndOnlyDeleteAction() {
        val panel = HeaderTablePanel(project, mode = HeaderTableMode.PROJECT_SETTINGS)

        panel.addRowData("Project-Token", "project")
        panel.addRowData(arrayOf(true, "", "", ""))

        assertEquals(HeaderDisplaySource.GLOBAL, panel.sourceAt(0))
        assertEquals(HeaderDisplaySource.GLOBAL, panel.sourceAt(1))
        assertEquals(1, rowActionsAt(panel, 0).size)
        assertTrue(panel.getTable().getCellRenderer(0, 1) is HeaderSourceKeyCellRenderer)
    }

    fun testApplicationSettingsRowsUseApplicationSourceAndSyncProjectDeleteActions() {
        val panel = HeaderTablePanel(project, mode = HeaderTableMode.APPLICATION_SETTINGS)

        panel.addRowData("Application-Token", "application")
        panel.addRowData(arrayOf(true, "", "", ""))

        assertEquals(HeaderDisplaySource.CONNECTION, panel.sourceAt(0))
        assertEquals(HeaderDisplaySource.CONNECTION, panel.sourceAt(1))
        assertEquals(2, rowActionsAt(panel, 0).size)
        assertTrue(panel.getTable().getCellRenderer(0, 1) is HeaderSourceKeyCellRenderer)
    }

    fun testApplicationSettingsSyncToProjectRemovesApplicationRowAfterCallbackSucceeds() {
        var syncedAction: HeaderSyncAction? = null
        var syncedSource: HeaderDisplaySource? = null
        var syncedKey: String? = null
        var syncedValue: String? = null
        val panel = HeaderTablePanel(
            project,
            mode = HeaderTableMode.APPLICATION_SETTINGS,
            syncHeaderHandler = { action, source, key, value ->
                syncedAction = action
                syncedSource = source
                syncedKey = key
                syncedValue = value
                true
            },
        )
        panel.addRowData("Application-Token", "application")

        clickAction(panel, row = 0, buttonIndex = 0)

        assertEquals(0, panel.getTable().rowCount)
        assertEquals(HeaderSyncAction.PROJECT, syncedAction)
        assertEquals(HeaderDisplaySource.CONNECTION, syncedSource)
        assertEquals("Application-Token", syncedKey)
        assertEquals("application", syncedValue)
    }

    fun testActionColumnActionsProvideToolbarDescriptions() {
        val panel = HeaderTablePanel(project, mode = HeaderTableMode.METHOD_LAYERED)
        panel.addRowData("Method-Token", "method")
        val actions = rowActionsAt(panel, 0)

        assertEquals(
            DebugToolsBundle.message("toolwindow.invoke.header.action.sync.application"),
            actions[0].templatePresentation.description,
        )
        assertEquals(
            DebugToolsBundle.message("toolwindow.invoke.header.action.sync.project"),
            actions[1].templatePresentation.description,
        )
        assertEquals(
            DebugToolsBundle.message("toolwindow.invoke.header.action.delete"),
            actions[2].templatePresentation.description,
        )
    }

    fun testActionColumnRendererPaintsVisibleActionIcons() {
        val panel = HeaderTablePanel(project, mode = HeaderTableMode.METHOD_LAYERED)
        panel.addRowData("Method-Token", "method")

        val actionPanel = actionPanelAt(panel, 0)
        actionPanel.setBounds(0, 0, 104, 32)
        val image = BufferedImage(104, 32, BufferedImage.TYPE_INT_ARGB)

        actionPanel.paint(image.graphics)

        assertTrue(hasPaintedPixel(image))
        assertEquals(
            DebugToolsBundle.message("toolwindow.invoke.header.action.sync.application"),
            actionPanel.getToolTipText(mouseEvent(actionPanel, x = 28, y = 16)),
        )
    }

    fun testActionColumnShowsTooltipFromTableMouseHover() {
        val panel = HeaderTablePanel(project, mode = HeaderTableMode.METHOD_LAYERED)
        panel.addRowData("Method-Token", "method")
        val table = panel.getTable()
        table.setSize(600, 200)
        table.doLayout()

        val hoverPoint = actionButtonPoint(panel, row = 0, buttonIndex = 0)

        assertEquals(
            DebugToolsBundle.message("toolwindow.invoke.header.action.sync.application"),
            table.getToolTipText(mouseEvent(table, x = hoverPoint.first, y = hoverPoint.second)),
        )
    }

    fun testSourceDotColorsAreVisiblyDifferent() {
        val sources = listOf(HeaderDisplaySource.METHOD, HeaderDisplaySource.CONNECTION, HeaderDisplaySource.GLOBAL)
        val renderer = HeaderSourceKeyCellRenderer { _, row -> sources[row] }
        val table = JTable(sources.size, 2)
        val colors = sources.indices.map { row ->
            val label = renderer.getTableCellRendererComponent(table, "Header", false, false, row, 1) as JLabel
            paintedIconColor(label)
        }

        assertTrue(colorDistance(colors[0], colors[1]) >= SOURCE_DOT_MIN_COLOR_DISTANCE)
        assertTrue(colorDistance(colors[0], colors[2]) >= SOURCE_DOT_MIN_COLOR_DISTANCE)
        assertTrue(colorDistance(colors[1], colors[2]) >= SOURCE_DOT_MIN_COLOR_DISTANCE)
    }

    fun testSyncInheritedRowKeepsRowAndPassesActionSourceAndEditedValue() {
        var syncedAction: HeaderSyncAction? = null
        var syncedSource: HeaderDisplaySource? = null
        var syncedKey: String? = null
        var syncedValue: String? = null
        val panel = HeaderTablePanel(
            project,
            mode = HeaderTableMode.METHOD_LAYERED,
            syncHeaderHandler = { action, source, key, value ->
                syncedAction = action
                syncedSource = source
                syncedKey = key
                syncedValue = value
                true
            },
        )
        panel.addRowData("Method-Token", "method")
        panel.setInheritedHeaderRows(
            listOf(
                HeaderDisplayRow("Global-Token", "global", HeaderDisplaySource.GLOBAL, editable = false),
            )
        )
        panel.setValueAt(0, 2, "edited-global")

        clickAction(panel, row = 0, buttonIndex = 0)

        assertEquals(2, panel.getTable().rowCount)
        assertEquals(HeaderDisplaySource.GLOBAL, panel.sourceAt(0))
        assertEquals(HeaderDisplaySource.METHOD, panel.sourceAt(1))
        assertEquals("Global-Token", panel.getValueAt(0, 1))
        assertEquals("Method-Token", panel.getValueAt(1, 1))
        assertEquals(
            mapOf(
                "Method-Token" to "method",
            ),
            panel.getHeaderMap(DataType.SELECTED),
        )
        assertEquals(HeaderSyncAction.PROJECT, syncedAction)
        assertEquals(HeaderDisplaySource.GLOBAL, syncedSource)
        assertEquals("Global-Token", syncedKey)
        assertEquals("edited-global", syncedValue)
    }

    private fun actionPanelAt(panel: HeaderTablePanel, row: Int): JComponent {
        val table = panel.getTable()
        val renderer = table.getCellRenderer(row, 3)
        return renderer.getTableCellRendererComponent(table, null, false, false, row, 3) as JComponent
    }

    private fun rowActionsAt(panel: HeaderTablePanel, row: Int): List<AnAction> {
        @Suppress("UNCHECKED_CAST")
        return actionPanelAt(panel, row).getClientProperty(HeaderTablePanel.ACTION_OBJECTS_PROPERTY) as List<AnAction>
    }

    private fun clickAction(panel: HeaderTablePanel, row: Int, buttonIndex: Int) {
        val table = panel.getTable()
        assertTrue(table.editCellAt(row, 3))
        @Suppress("UNCHECKED_CAST")
        val actions = (table.editorComponent as JComponent)
            .getClientProperty(HeaderTablePanel.ACTION_OBJECTS_PROPERTY) as List<AnAction>
        assertTrue(buttonIndex in actions.indices)
        val editor = table.editorComponent as JComponent
        editor.setBounds(0, 0, 104, 32)
        val slotSize = 24
        val startX = ((editor.width - slotSize * actions.size) / 2).coerceAtLeast(0)
        editor.dispatchEvent(mouseEvent(editor, x = startX + buttonIndex * slotSize + slotSize / 2, y = 16))
    }

    private fun actionButtonPoint(panel: HeaderTablePanel, row: Int, buttonIndex: Int): Pair<Int, Int> {
        val table = panel.getTable()
        val actions = rowActionsAt(panel, row)
        assertTrue(buttonIndex in actions.indices)
        val rect = table.getCellRect(row, 3, false)
        val slotSize = 24
        val startX = rect.x + ((rect.width - slotSize * actions.size) / 2).coerceAtLeast(0)
        return Pair(startX + buttonIndex * slotSize + slotSize / 2, rect.y + rect.height / 2)
    }

    private fun mouseEvent(component: JComponent, x: Int, y: Int): MouseEvent {
        return MouseEvent(
            component,
            MouseEvent.MOUSE_RELEASED,
            System.currentTimeMillis(),
            0,
            x,
            y,
            1,
            false,
        )
    }

    private fun hasPaintedPixel(image: BufferedImage): Boolean {
        for (x in 0 until image.width) {
            for (y in 0 until image.height) {
                if ((image.getRGB(x, y) ushr 24) != 0) {
                    return true
                }
            }
        }
        return false
    }

    private fun paintedIconColor(label: JLabel): Color {
        val icon = label.icon
        val image = BufferedImage(icon.iconWidth, icon.iconHeight, BufferedImage.TYPE_INT_ARGB)
        icon.paintIcon(label, image.graphics, 0, 0)
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        for (x in 0 until image.width) {
            for (y in 0 until image.height) {
                val argb = image.getRGB(x, y)
                if ((argb ushr 24) != 0) {
                    val color = Color(argb, true)
                    red += color.red
                    green += color.green
                    blue += color.blue
                    count++
                }
            }
        }
        assertTrue(count > 0)
        return Color(red / count, green / count, blue / count)
    }

    private fun colorDistance(first: Color, second: Color): Double {
        val red = first.red - second.red
        val green = first.green - second.green
        val blue = first.blue - second.blue
        return Math.sqrt((red * red + green * green + blue * blue).toDouble())
    }

    companion object {
        private const val SOURCE_DOT_MIN_COLOR_DISTANCE = 170.0
    }
}
