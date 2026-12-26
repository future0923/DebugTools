package io.github.future0923.debug.tools.idea.ui.tree

import com.intellij.icons.AllIcons
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleTextAttributes
import io.github.future0923.debug.tools.base.utils.DebugToolsClassUtils
import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import io.github.future0923.debug.tools.common.dto.RunResultDTO
import io.github.future0923.debug.tools.idea.ui.tree.node.TreeNode
import java.awt.Color
import javax.swing.JTree

/**
 * @author future0923
 */
class ResultDebugCellRenderer : ColoredTreeCellRenderer() {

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
        val runResultDTO = (value as? TreeNode<RunResultDTO>)?.userObject ?: return
        when (runResultDTO.type) {
            RunResultDTO.Type.ROOT -> {
                icon = AllIcons.Debugger.Value
                append("result", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, ORANGE))
                append(" = ")
            }

            RunResultDTO.Type.MAP -> {
                icon = AllIcons.Debugger.Value
                appendClassInfo(
                    runResultDTO.nameClassName,
                    runResultDTO.nameIdentity,
                    runResultDTO.name,
                    runResultDTO.nameArray
                )
                append(" ")
                appendValueInfo(
                    runResultDTO.nameClassName,
                    runResultDTO.name,
                    runResultDTO.nameChildSize,
                    runResultDTO.nameArray
                )
                append(" -> ")
            }

            RunResultDTO.Type.MAP_ENTRY -> {
                icon = AllIcons.Debugger.Value
                append(runResultDTO.name, SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, ORANGE))
                append(" = ")
            }

            else -> {
                icon = AllIcons.Nodes.Field
                append(runResultDTO.name, SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, ORANGE))
                append(" = ")
            }
        }
        appendClassInfo(
            runResultDTO.valueClassName,
            runResultDTO.valueIdentity,
            runResultDTO.value,
            runResultDTO.valueArray
        )
        append(" ")
        appendValueInfo(
            runResultDTO.valueClassName,
            runResultDTO.value,
            runResultDTO.valueChildSize,
            runResultDTO.valueArray
        )
    }

    private fun appendValueInfo(className: String?, value: String?, childSize: Int?, array: Boolean) {
        if (childSize != null && !array) {
            append(value ?: "null")
            return
        }
        if (value == null) {
            append("null")
            return
        }
        val aClass = getClass(className)
        if (DebugToolsClassUtils.isBasicType(aClass)) {
            append(value)
        } else if ("java.lang.String" == className) {
            append("\"$value\"", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, GREEN))
        } else {
            append("\"$value\"")
        }
    }

    private fun appendClassInfo(className: String?, identity: String?, value: String?, array: Boolean) {
        if (value == null) {
            return
        }
        if (!array) {
            val aClass = getClass(className)
            if (aClass != null && aClass.isPrimitive) {
                return
            }
        }
        if ("java.lang.String" == className) {
            return
        }
        var simpleName = DebugToolsClassUtils.getSimpleName(className)
        if (simpleName == null) {
            simpleName = "Null"
        }
        append("{$simpleName@$identity}", SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, GRAY))
    }

    private fun getClass(className: String?): Class<*>? {
        if (DebugToolsStringUtils.isBlank(className)) {
            return null
        }
        return try {
            Class.forName(className)
        } catch (e: ClassNotFoundException) {
            null
        }
    }

    companion object {
        private val ORANGE: Color = JBColor(Color(0x753F3E), Color(0xE6AE87))
        private val GREEN: Color = JBColor(Color(0x377A2A), Color(0x79A878))
        private val GRAY: Color = JBColor(Color(0x818593), Color(0x707379))
    }
}
