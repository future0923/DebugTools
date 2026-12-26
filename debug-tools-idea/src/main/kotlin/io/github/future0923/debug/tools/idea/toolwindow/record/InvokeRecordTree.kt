package io.github.future0923.debug.tools.idea.toolwindow.record

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.Project
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.treeStructure.SimpleTree
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.model.InvokeRecordDTO
import io.github.future0923.debug.tools.idea.model.RunStatus
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JPopupMenu
import javax.swing.JTree
import javax.swing.plaf.basic.BasicTreeUI
import javax.swing.ToolTipManager
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

internal fun createRecordTreeRoot(records: List<InvokeRecordDTO>): InvokeRecordTreeNode {
    val root = InvokeRecordTreeNode(
        DebugToolsBundle.message("toolwindow.record.title"),
        InvokeRecordTreeNodeType.ROOT
    )
    records.groupBy { it.dateText }.forEach { (date, dateRecords) ->
        val dateNode = InvokeRecordTreeNode(date, InvokeRecordTreeNodeType.DATE)
        dateRecords.groupBy { it.applicationName }.forEach { (application, applicationRecords) ->
            val applicationNode = InvokeRecordTreeNode(
                InvokeRecordApplicationGroup(application, applicationRecords),
                InvokeRecordTreeNodeType.APPLICATION
            )
            applicationRecords.forEach {
                applicationNode.add(InvokeRecordTreeNode(it, InvokeRecordTreeNodeType.METHOD))
            }
            dateNode.add(applicationNode)
        }
        root.add(dateNode)
    }
    return root
}

internal fun createInvokeRecordTree(root: InvokeRecordTreeNode, componentName: String, project: Project): JTree {
    return InvokeRecordTree(root, ProjectState.getInstance(project)).apply {
        name = componentName
        isRootVisible = false
        showsRootHandles = true
        cellRenderer = InvokeRecordTreeCellRenderer()
        rowHeight = JBUI.scale(30)
        isOpaque = false
        border = JBUI.Borders.empty(4, 0, 4, 0)
        putClientProperty("JTree.lineStyle", "None")
        (ui as? BasicTreeUI)?.apply {
            leftChildIndent = JBUI.scale(8)
            rightChildIndent = JBUI.scale(8)
        }
        ToolTipManager.sharedInstance().registerComponent(this)
        // 默认展开让记录分组像 Gradle/Maven 工具窗口一样直接可扫读。
        expandPath(TreePath(root.path))
        expandVisibleRows()
        putClientProperty(INVOKE_RECORD_POPUP_MENU_PROPERTY, createInvokeRecordTreePopupMenu(this, project))
        addMouseListener(InvokeRecordTreeSelectionMouseListener(this))
    }
}

internal fun refreshInvokeRecordTreeBundle(tree: JTree, records: List<InvokeRecordDTO>, project: Project) {
    tree.model = DefaultTreeModel(createRecordTreeRoot(records))
    tree.expandVisibleRows()
    tree.putClientProperty(INVOKE_RECORD_POPUP_RECORD_PROPERTY, null)
    tree.putClientProperty(INVOKE_RECORD_POPUP_MENU_PROPERTY, createInvokeRecordTreePopupMenu(tree, project))
}

internal fun JTree.expandVisibleRows() {
    var row = 0
    while (row < rowCount) {
        expandRow(row)
        row++
    }
}

internal fun selectedRecord(tree: JTree): InvokeRecordDTO? {
    val popupRecord = tree.getClientProperty(INVOKE_RECORD_POPUP_RECORD_PROPERTY) as? InvokeRecordDTO
    if (popupRecord != null) {
        return popupRecord
    }
    val node = tree.selectionPath?.lastPathComponent as? InvokeRecordTreeNode ?: return null
    return node.userObject as? InvokeRecordDTO
}

internal fun selectedRecords(tree: JTree): List<InvokeRecordDTO> {
    val node = tree.selectionPath?.lastPathComponent as? InvokeRecordTreeNode ?: return emptyList()
    return node.records()
}

private fun createInvokeRecordTreePopupMenu(tree: JTree, project: Project): JPopupMenu {
    val actions = listOf(
        LocateInvokeRecordSourceAction(project, tree),
        RerunInvokeRecordAction(project, tree),
        FillInvokeRecordRequestAction(tree),
        ShowInvokeRecordResultAction(tree),
        DeleteInvokeRecordAction(project, tree),
    )
    val actionGroup = DefaultActionGroup().apply {
        actions.forEach(::add)
    }
    return ActionManager.getInstance()
        .createActionPopupMenu("DebugToolsInvokeRecordTreePopup", actionGroup)
        .component
        .apply {
            putClientProperty("debug-tools-invoke-record-popup-actions", actions)
            putClientProperty(
                INVOKE_RECORD_POPUP_ACTION_CLASSES_PROPERTY,
                listOf(
                    LocateInvokeRecordSourceAction::class.java.name,
                    RerunInvokeRecordAction::class.java.name,
                    FillInvokeRecordRequestAction::class.java.name,
                    ShowInvokeRecordResultAction::class.java.name,
                    DeleteInvokeRecordAction::class.java.name,
                )
            )
        }
}

private class InvokeRecordTreeSelectionMouseListener(
    private val tree: JTree,
) : MouseAdapter() {

    override fun mouseReleased(e: MouseEvent) {
        showPopup(e)
    }

    private fun showPopup(e: MouseEvent) {
        if (!e.isPopupTrigger && e.button != MouseEvent.BUTTON3) {
            return
        }
        e.consume()
        val row = tree.getClosestRowForLocation(e.x, e.y).takeIf { it >= 0 } ?: return
        val bounds = tree.getRowBounds(row)
        if (bounds == null || e.y < bounds.y || e.y > bounds.y + bounds.height) {
            return
        }
        val path = tree.getPathForRow(row) ?: return
        tree.selectionPath = path
        val node = path.lastPathComponent as? InvokeRecordTreeNode ?: return
        tree.putClientProperty(INVOKE_RECORD_POPUP_RECORD_PROPERTY, node.userObject as? InvokeRecordDTO)
        val popupMenu = tree.getClientProperty(INVOKE_RECORD_POPUP_MENU_PROPERTY) as? JPopupMenu ?: return
        if (tree.isShowing) {
            popupMenu.show(tree, e.x, e.y)
        }
    }
}

internal class InvokeRecordTreeNode(
    userObject: Any,
    val type: InvokeRecordTreeNodeType,
) : DefaultMutableTreeNode(userObject) {

    override fun toString(): String {
        return when (val value = userObject) {
            is InvokeRecordDTO -> value.methodDisplayName
            is InvokeRecordApplicationGroup -> value.applicationName
            else -> value.toString()
        }
    }
}

internal data class InvokeRecordApplicationGroup(
    val applicationName: String,
    val records: List<InvokeRecordDTO>,
)

private fun InvokeRecordTreeNode.records(): List<InvokeRecordDTO> {
    val record = userObject as? InvokeRecordDTO
    if (record != null) {
        return listOf(record)
    }
    val applicationGroup = userObject as? InvokeRecordApplicationGroup
    if (applicationGroup != null) {
        return applicationGroup.records
    }
    val records = mutableListOf<InvokeRecordDTO>()
    for (index in 0 until childCount) {
        val child = getChildAt(index) as? InvokeRecordTreeNode ?: continue
        records.addAll(child.records())
    }
    return records
}

internal enum class InvokeRecordTreeNodeType {
    ROOT,
    DATE,
    APPLICATION,
    METHOD,
}

private class InvokeRecordTreeCellRenderer : ColoredTreeCellRenderer() {

    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean
    ) {
        val node = value as? InvokeRecordTreeNode ?: return
        when (node.type) {
            InvokeRecordTreeNodeType.ROOT -> {
                icon = AllIcons.Nodes.Folder
                append(node.toString(), SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            }

            InvokeRecordTreeNodeType.DATE -> {
                icon = AllIcons.Nodes.Folder
                append(node.toString(), SimpleTextAttributes.REGULAR_ATTRIBUTES)
            }

            InvokeRecordTreeNodeType.APPLICATION -> {
                icon = AllIcons.Nodes.ModuleGroup
                append(node.toString(), SimpleTextAttributes.REGULAR_ATTRIBUTES)
            }

            InvokeRecordTreeNodeType.METHOD -> appendMethodNode(node.userObject as? InvokeRecordDTO)
        }
    }

    private fun appendMethodNode(record: InvokeRecordDTO?) {
        if (record == null) {
            return
        }
        icon = AllIcons.Nodes.Method
        append(record.methodDisplayName, SimpleTextAttributes.REGULAR_ATTRIBUTES)
        append("  ${record.statusDurationText}", statusAttributes(record))
        append("  ${record.timeOnlyText}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
    }

    private fun statusAttributes(record: InvokeRecordDTO): SimpleTextAttributes {
        val color = when (record.status) {
            RunStatus.SUCCESS -> JBColor(0x1A7F37, 0x6AAB73)
            RunStatus.FAILED -> JBColor(0xB42318, 0xF87171)
            else -> JBColor(0x8A5A00, 0xD19A00)
        }
        return SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, color)
    }
}

private class InvokeRecordTree(
    root: InvokeRecordTreeNode,
    private val projectState: ProjectState,
) : SimpleTree(DefaultTreeModel(root)) {

    override fun getToolTipText(event: MouseEvent?): String? {
        val path = event?.let { getPathForLocation(it.x, it.y) } ?: return null
        val node = path.lastPathComponent as? InvokeRecordTreeNode ?: return null
        return when (val value = node.userObject) {
            is InvokeRecordDTO -> value.methodSignature.ifBlank { null }
            is InvokeRecordApplicationGroup -> applicationGroupTooltipText(value)
            else -> null
        }
    }

    private fun applicationGroupTooltipText(group: InvokeRecordApplicationGroup): String? {
        val recordWithContext = group.records.firstOrNull { record ->
            projectState.getConnectionInfo(record.connectionId)?.pid?.let(projectState::getRunContext) != null
        }
        val record = recordWithContext ?: group.records.firstOrNull()
        return record?.applicationTooltipText(projectState) ?: group.applicationName.takeIf { it.isNotBlank() }?.let {
            applicationTooltipText(it, null)
        }
    }
}
