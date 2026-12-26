package io.github.future0923.debug.tools.idea.ui.tree.node

import io.github.future0923.debug.tools.base.utils.DebugToolsStringUtils
import io.github.future0923.debug.tools.common.dto.RunResultDTO
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 将运行结果 JSON 转换为调试结果树节点。
 */
object ResultDebugTreeNodeFactory {

    fun createNode(body: String?): ResultDebugTreeNode? {
        if (DebugToolsStringUtils.isBlank(body)) {
            return null
        }
        return ResultDebugTreeNode(DebugToolsJsonUtils.toBean(body, RunResultDTO::class.java))
    }
}
