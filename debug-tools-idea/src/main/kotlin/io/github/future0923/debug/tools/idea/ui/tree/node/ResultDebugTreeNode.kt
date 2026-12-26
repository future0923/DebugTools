package io.github.future0923.debug.tools.idea.ui.tree.node

import io.github.future0923.debug.tools.common.dto.RunResultDTO

/**
 * @author future0923
 */
class ResultDebugTreeNode constructor(
    runResultDTO: RunResultDTO,
    leaf: Boolean = runResultDTO.leaf
) : TreeNode<RunResultDTO>(runResultDTO) {

    init {
        if (!leaf) {
            add(EmptyTreeNode())
        }
    }
}
