package io.github.future0923.debug.tools.idea.ui.tree.node

import com.intellij.ui.treeStructure.PatchedDefaultMutableTreeNode

/**
 * @author future0923
 */
abstract class TreeNode<T> : PatchedDefaultMutableTreeNode {

    constructor()

    constructor(userObject: Any?) : super(userObject)

    @Suppress("UNCHECKED_CAST")
    override fun getUserObject(): T? {
        return super.getUserObject() as T?
    }
}
