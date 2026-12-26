package io.github.future0923.debug.tools.idea.ui.tree.node

import io.github.future0923.debug.tools.base.hutool.core.collection.CollUtil
import io.github.future0923.debug.tools.base.trace.MethodTreeNode

/**
 * @author future0923
 */
class ResultTraceTreeNode(runResultDTO: MethodTreeNode) : TreeNode<MethodTreeNode>(runResultDTO) {

    init {
        if (CollUtil.isNotEmpty(runResultDTO.children)) {
            add(EmptyTreeNode())
        }
    }
}
