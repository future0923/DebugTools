package io.github.future0923.debug.tools.idea.ui.tree

import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleTextAttributes
import io.github.future0923.debug.tools.base.trace.MethodTraceType
import io.github.future0923.debug.tools.base.trace.MethodTreeNode
import io.github.future0923.debug.tools.idea.ui.tree.node.TreeNode
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons
import javax.swing.JTree

/**
 * Trace树节点渲染器
 *
 * @author future0923
 */
class ResultTraceCellRenderer : ColoredTreeCellRenderer() {

    @Suppress("UNCHECKED_CAST")
    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean
    ) {
        val runResultDTO = (value as? TreeNode<MethodTreeNode>)?.userObject ?: return
        when (runResultDTO.traceType) {
            MethodTraceType.SQL -> {
                icon = DebugToolsIcons.ToolWindow.Database
                appendDuration(runResultDTO.duration)
                append(runResultDTO.sql, SimpleTextAttributes.REGULAR_ATTRIBUTES)
            }

            MethodTraceType.MYBATIS -> {
                icon = DebugToolsIcons.Trace.MyBatis
                appendDuration(runResultDTO.duration)
                append(
                    "${runResultDTO.classSimpleName}#${runResultDTO.methodSignature}",
                    SimpleTextAttributes.REGULAR_ATTRIBUTES
                )
            }

            else -> {
                icon = DebugToolsIcons.Trace.Time
                appendDuration(runResultDTO.duration)
                append(
                    "${runResultDTO.classSimpleName}#${runResultDTO.methodSignature}",
                    SimpleTextAttributes.REGULAR_ATTRIBUTES
                )
            }
        }
    }

    private fun appendDuration(duration: Long?) {
        if (duration != null && duration > 100) {
            append("[$duration] ms ", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, JBColor.RED))
        } else {
            append("[$duration] ms ", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, JBColor.GREEN))
        }
    }
}
