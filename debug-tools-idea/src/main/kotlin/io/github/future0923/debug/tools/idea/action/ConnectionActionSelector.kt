package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBList
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.state.ProjectState
import io.github.future0923.debug.tools.idea.toolwindow.connection.AttachServerPanel
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.Font
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import javax.swing.DefaultListModel
import javax.swing.JLabel
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.ToolTipManager

/**
 * 通用连接动作选择器：单应用直接执行，多应用交给用户选择目标应用。
 */
object ConnectionActionSelector {

    fun resolveSelection(connections: List<ProjectState.ConnectionInfo>): Selection {
        return when (connections.size) {
            0 -> Selection.None
            1 -> Selection.Direct(connections.single())
            else -> Selection.Popup(connections)
        }
    }

    fun resolveSelectionByConnectionIds(
        connections: List<ProjectState.ConnectionInfo>,
        connectionIds: Set<String>,
    ): Selection {
        val candidates = connections.filter { it.connectionId in connectionIds }
        return resolveSelection(candidates)
    }

    fun showConnectionPopup(
        project: Project,
        dataContext: DataContext,
        connections: List<ProjectState.ConnectionInfo>,
        onSelected: (ProjectState.ConnectionInfo) -> Unit,
    ) {
        val list = createConnectionList(connections)
        val rootPanel = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.empty(8, 12)
            add(list, BorderLayout.CENTER)
        }
        val popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(rootPanel, list)
            .setTitle(DebugToolsBundle.message("connection.action.popup.title"))
            .setRequestFocus(true)
            .setCancelOnClickOutside(true)
            .setCancelOnOtherWindowOpen(true)
            .createPopup()
        list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.button != MouseEvent.BUTTON1 || e.clickCount != 1) {
                    return
                }
                val index = list.locationToIndex(e.point)
                val bounds = if (index >= 0) list.getCellBounds(index, index) else null
                if (bounds?.contains(e.point) == true) {
                    list.selectedIndex = index
                    list.selectedValue?.let { info ->
                        popup.cancel()
                        onSelected(info)
                    }
                }
            }
        })
        popup.showInBestPositionFor(dataContext)
    }

    fun titleText(info: ProjectState.ConnectionInfo): String = shortTitle(info)

    fun tooltipText(info: ProjectState.ConnectionInfo): String = info.applicationName

    fun sourceText(info: ProjectState.ConnectionInfo): String {
        return DebugToolsBundle.message(
            if (info.source == ProjectState.ConnectionSource.LOCAL) {
                "toolwindow.connection.source.local"
            } else {
                "toolwindow.connection.source.remote"
            }
        )
    }

    private fun shortTitle(info: ProjectState.ConnectionInfo): String {
        val shortApplicationName = AttachServerPanel.processShortName(info.applicationName)
            .ifBlank { info.applicationName }
        val remark = info.remark?.takeIf { it.isNotBlank() }
        return if (remark == null) shortApplicationName else "$remark ($shortApplicationName)"
    }

    /**
     * 多应用时使用轻量列表弹窗，短名称展示给用户，完整应用名放到 tooltip。
     */
    private fun createConnectionList(connections: List<ProjectState.ConnectionInfo>): JBList<ProjectState.ConnectionInfo> {
        val model = DefaultListModel<ProjectState.ConnectionInfo>().apply {
            connections.forEach(::addElement)
        }
        return HoverAwareConnectionList(model).apply {
            selectionMode = ListSelectionModel.SINGLE_SELECTION
            selectedIndex = 0
            visibleRowCount = connections.size.coerceAtMost(8)
            fixedCellHeight = JBUI.scale(40)
            preferredSize = Dimension(JBUI.scale(430), fixedCellHeight * visibleRowCount)
            cellRenderer = object : javax.swing.ListCellRenderer<ProjectState.ConnectionInfo> {
                override fun getListCellRendererComponent(
                    list: JList<out ProjectState.ConnectionInfo>,
                    value: ProjectState.ConnectionInfo?,
                    index: Int,
                    isSelected: Boolean,
                    cellHasFocus: Boolean,
                ): Component {
                    val active = (list as? HoverAwareConnectionList)?.isActiveIndex(index, isSelected) ?: isSelected
                    return createConnectionListCell(value, active)
                }
            }
            ToolTipManager.sharedInstance().registerComponent(this)
        }
    }

    /**
     * 记录鼠标悬停行，让自定义 renderer 能像菜单一样跟随鼠标高亮。
     */
    private class HoverAwareConnectionList(
        model: DefaultListModel<ProjectState.ConnectionInfo>,
    ) : JBList<ProjectState.ConnectionInfo>(model) {
        private var hoverIndex: Int = -1

        init {
            addMouseMotionListener(object : MouseMotionAdapter() {
                override fun mouseMoved(e: MouseEvent) {
                    val index = locationToIndex(e.point)
                    val bounds = if (index >= 0) getCellBounds(index, index) else null
                    val newHoverIndex = if (bounds?.contains(e.point) == true) index else -1
                    if (newHoverIndex != hoverIndex) {
                        hoverIndex = newHoverIndex
                        repaint()
                    }
                }
            })
            addMouseListener(object : MouseAdapter() {
                override fun mouseExited(e: MouseEvent) {
                    if (hoverIndex != -1) {
                        hoverIndex = -1
                        repaint()
                    }
                }
            })
        }

        override fun getToolTipText(event: MouseEvent): String? {
            val index = locationToIndex(event.point)
            if (index < 0) return null
            val bounds = getCellBounds(index, index) ?: return null
            if (!bounds.contains(event.point)) return null
            return tooltipText(model.getElementAt(index))
        }

        fun isActiveIndex(index: Int, isSelected: Boolean): Boolean {
            return if (hoverIndex >= 0) {
                index == hoverIndex
            } else {
                isSelected
            }
        }
    }

    private fun createConnectionListCell(
        info: ProjectState.ConnectionInfo?,
        isSelected: Boolean,
    ): JComponent {
        val title = JLabel(info?.let(::titleText).orEmpty()).apply {
            font = font.deriveFont(Font.PLAIN)
        }
        val source = JLabel(info?.let(::sourceText).orEmpty()).apply {
            border = JBUI.Borders.empty(1, 8)
            isOpaque = true
            background = JBColor(0xEEF1F5, 0x3A3D42)
            foreground = JBColor(0x4D515A, 0xC9CDD4)
            font = font.deriveFont(Font.PLAIN, 11f)
        }
        return JPanel(GridBagLayout()).apply {
            isOpaque = true
            background = if (isSelected) {
                JBColor(0xD7E3FB, 0x2F4A72)
            } else {
                JBColor.PanelBackground
            }
            border = JBUI.Borders.empty(5, 10)
            toolTipText = info?.let(::tooltipText)
            add(title, GridBagConstraints().apply {
                gridx = 0
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                anchor = GridBagConstraints.WEST
                insets = Insets(0, 0, 0, JBUI.scale(12))
            })
            add(source, GridBagConstraints().apply {
                gridx = 1
                weightx = 0.0
                anchor = GridBagConstraints.EAST
            })
        }
    }

    sealed interface Selection {
        data object None : Selection
        data class Direct(val info: ProjectState.ConnectionInfo) : Selection
        data class Popup(val connections: List<ProjectState.ConnectionInfo>) : Selection
    }
}
