package io.github.future0923.debug.tools.idea.ui.tree

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.ui.border.CustomLineBorder
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.treeStructure.SimpleTree
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.common.dto.RunResultDTO
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.client.http.HttpClientUtils
import io.github.future0923.debug.tools.idea.ui.tree.node.EmptyTreeNode
import io.github.future0923.debug.tools.idea.ui.tree.node.ResultDebugTreeNode
import io.github.future0923.debug.tools.idea.ui.tree.node.TreeNode
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.AbstractAction
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.KeyStroke
import javax.swing.ScrollPaneConstants
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeWillExpandListener
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

/**
 * @author future0923
 */
class ResultDebugTreePanel constructor(
    private val project: Project,
    private val connectionId: String? = null,
    root: ResultDebugTreeNode? = null
) : JBScrollPane() {

    private val tree: Tree = SimpleTree()
    private val loadingNodes = mutableSetOf<TreeNode<*>>()

    init {
        horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
        border = CustomLineBorder(JBUI.insetsTop(1))
        tree.cellRenderer = ResultDebugCellRenderer()
        tree.addTreeWillExpandListener(object : TreeWillExpandListener {
            override fun treeWillExpand(event: TreeExpansionEvent) {
                val node = event.path.lastPathComponent as? TreeNode<*> ?: return
                if (node.childCount == 1 && node.firstChild is EmptyTreeNode) {
                    val runResultDTO = node.userObject as? RunResultDTO ?: return
                    if (!loadingNodes.add(node)) {
                        return
                    }
                    val treePath = event.path
                    ApplicationManager.getApplication().executeOnPooledThread {
                        val children = runCatching<List<RunResultDTO>> {
                            val currentConnectionId = connectionId
                                ?: error(DebugToolsBundle.message("dialog.error.connection.id.required"))
                            HttpClientUtils.resultDetail(project, currentConnectionId, runResultDTO.filedOffset)
                        }
                        ApplicationManager.getApplication().invokeLater({
                            loadingNodes.remove(node)
                            if (project.isDisposed) {
                                return@invokeLater
                            }
                            node.removeAllChildren()
                            val loadedChildren = children.getOrNull()
                            if (loadedChildren == null) {
                                node.add(EmptyTreeNode())
                            } else {
                                loadedChildren.forEach { item ->
                                    node.add(ResultDebugTreeNode(item, item.leaf))
                                }
                            }
                            (tree.model as DefaultTreeModel).reload(node)
                            if (loadedChildren != null) {
                                tree.expandPath(treePath)
                            }
                        }, ModalityState.any())
                    }
                }
            }

            override fun treeWillCollapse(event: TreeExpansionEvent) {
            }
        })

        val popupMenu = JPopupMenu()
        val copyName = JMenuItem(DebugToolsBundle.message("action.copy.name"))
        val copyValue = JMenuItem(DebugToolsBundle.message("action.copy.value"))
        popupMenu.add(copyName)
        popupMenu.add(copyValue)
        tree.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                showPopupMenu(e)
            }

            override fun mouseReleased(e: MouseEvent) {
                showPopupMenu(e)
            }

            private fun showPopupMenu(e: MouseEvent) {
                if (!e.isPopupTrigger) {
                    return
                }
                val row = tree.getClosestRowForLocation(e.x, e.y)
                tree.setSelectionRow(row)
                val path = tree.getPathForRow(row)
                if (path != null) {
                    popupMenu.show(tree, e.x, e.y)
                }
            }
        })
        copyName.addActionListener { copy(false) }
        copyValue.addActionListener { copy(true) }
        val isMac = System.getProperty("os.name").lowercase().contains("mac")
        val modifierKey = if (isMac) KeyEvent.META_DOWN_MASK else KeyEvent.CTRL_DOWN_MASK
        copyValue.accelerator = KeyStroke.getKeyStroke(KeyEvent.VK_C, modifierKey)
        val copyValueAction: Action = object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent) {
                copy(true)
            }
        }
        tree.getInputMap(JComponent.WHEN_FOCUSED)
            .put(KeyStroke.getKeyStroke(KeyEvent.VK_C, modifierKey), "copyValue")
        tree.actionMap.put("copyValue", copyValueAction)
        if (root != null) {
            setRoot(root)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun copy(value: Boolean) {
        val selectedPath = tree.selectionPath ?: return
        val selectedNode = selectedPath.lastPathComponent as TreeNode<RunResultDTO>
        val runResultDTO = selectedNode.userObject ?: return
        val text = if (value) {
            runResultDTO.value ?: "null"
        } else {
            runResultDTO.name ?: "null"
        }
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }

    fun setRoot(root: ResultDebugTreeNode) {
        val model = tree.model as DefaultTreeModel
        tree.isRootVisible = true
        tree.showsRootHandles = true
        model.setRoot(root)
        val treePath = TreePath(tree.model.root)
        tree.collapsePath(treePath)
        setViewportView(tree)
    }
}
