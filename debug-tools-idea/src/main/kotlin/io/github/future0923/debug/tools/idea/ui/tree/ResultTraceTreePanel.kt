package io.github.future0923.debug.tools.idea.ui.tree

import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiMethod
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.ui.border.CustomLineBorder
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.treeStructure.SimpleTree
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.ui.JBUI
import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.trace.MethodTraceType
import io.github.future0923.debug.tools.base.trace.MethodTreeNode
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.ui.dialog.SqlDialogWrapper
import io.github.future0923.debug.tools.idea.ui.tree.node.EmptyTreeNode
import io.github.future0923.debug.tools.idea.ui.tree.node.ResultTraceTreeNode
import io.github.future0923.debug.tools.idea.ui.tree.node.TreeNode
import io.github.future0923.debug.tools.idea.utils.DebugToolsIdeaClassUtil
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.ScrollPaneConstants
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeWillExpandListener
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

/**
 * trace树面板
 *
 * @author future0923
 */
class ResultTraceTreePanel(
    private val project: Project,
    root: ResultTraceTreeNode? = null
) : JBScrollPane() {

    private val tree: Tree = SimpleTree()

    init {
        horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
        border = CustomLineBorder(JBUI.insetsTop(1))
        tree.cellRenderer = ResultTraceCellRenderer()
        tree.addTreeWillExpandListener(object : TreeWillExpandListener {
            override fun treeWillExpand(event: TreeExpansionEvent) {
                val node = event.path.lastPathComponent as? TreeNode<*> ?: return
                if (node.childCount == 1 && node.firstChild is EmptyTreeNode) {
                    node.removeAllChildren()
                    val methodTree = node.userObject as? MethodTreeNode ?: return
                    val children = methodTree.children
                    if (CollUtil.isNotEmpty(children)) {
                        for (child in children) {
                            node.add(ResultTraceTreeNode(child))
                        }
                    }
                    (tree.model as DefaultTreeModel).reload(node)
                }
            }

            override fun treeWillCollapse(event: TreeExpansionEvent) {
            }
        })

        val gotoMethodSource = JMenuItem(DebugToolsBundle.message("goto.method.source"))
        val showSqlDetail = JMenuItem(DebugToolsBundle.message("show.sql.detail"))
        tree.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                handleMouseEvent(e)
            }

            override fun mouseReleased(e: MouseEvent) {
                handleMouseEvent(e)
            }

            private fun handleMouseEvent(e: MouseEvent) {
                if (e.isPopupTrigger) {
                    val row = tree.getClosestRowForLocation(e.x, e.y)
                    tree.setSelectionRow(row)
                    val path = tree.getPathForRow(row)
                    if (path != null) {
                        val selectedNode = path.lastPathComponent as? TreeNode<*> ?: return
                        val treeNode = selectedNode.userObject as? MethodTreeNode ?: return
                        val popupMenu = JPopupMenu()
                        if (MethodTraceType.SQL == treeNode.traceType) {
                            popupMenu.add(showSqlDetail)
                        } else {
                            popupMenu.add(gotoMethodSource)
                        }
                        popupMenu.show(tree, e.x, e.y)
                    }
                }
                if (e.clickCount == 2) {
                    showSqlDetail()
                }
            }
        })
        gotoMethodSource.addActionListener { gotoMethodSource() }
        showSqlDetail.addActionListener { showSqlDetail() }
        if (root != null) {
            setRoot(root)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun gotoMethodSource() {
        val selectedPath = tree.selectionPath ?: return
        val selectedNode = selectedPath.lastPathComponent as TreeNode<MethodTreeNode>
        val treeNode = selectedNode.userObject ?: return
        if (MethodTraceType.SQL == treeNode.traceType) {
            return
        }
        ReadAction.nonBlocking<PsiMethod?> {
            val facade = JavaPsiFacade.getInstance(project)
            val scope = GlobalSearchScope.allScope(project)
            val psiClass = facade.findClass(treeNode.className, scope)
            psiClass?.let {
                DebugToolsIdeaClassUtil.findMethod(
                    it,
                    treeNode.methodName,
                    treeNode.methodSignature
                )
            }
        }
            .withDocumentsCommitted(project)
            .finishOnUiThread(ModalityState.any()) { psiMethod ->
                psiMethod?.takeIf { it.canNavigate() }?.navigate(true)
            }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    @Suppress("UNCHECKED_CAST")
    fun showSqlDetail() {
        val selectedPath = tree.selectionPath ?: return
        val selectedNode = selectedPath.lastPathComponent as TreeNode<MethodTreeNode>
        val treeNode = selectedNode.userObject ?: return
        if (MethodTraceType.SQL != treeNode.traceType) {
            return
        }
        SqlDialogWrapper(project, treeNode.sql).show()
    }

    fun setRoot(root: ResultTraceTreeNode) {
        val model = tree.model as DefaultTreeModel
        tree.isRootVisible = true
        tree.showsRootHandles = true
        model.setRoot(root)
        val treePath = TreePath(tree.model.root)
        tree.collapsePath(treePath)
        setViewportView(tree)
    }
}
