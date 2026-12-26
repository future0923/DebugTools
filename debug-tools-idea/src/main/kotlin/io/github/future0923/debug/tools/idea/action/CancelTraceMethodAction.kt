package io.github.future0923.debug.tools.idea.action

import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.common.protocal.packet.request.ChangeTraceMethodRequestPacket

/**
 * 将当前方法从 Trace 监控中移除。
 */
class CancelTraceMethodAction : AbstractTraceMethodAction() {

    override fun isAddTraceMethod(): Boolean = false

    companion object {

        /**
         * 从 gutter 图标触发取消 Trace，复用右键动作的连接选择和状态更新逻辑。
         */
        fun cancelTraceMethod(
            project: Project,
            qualifierMethod: String,
            packet: ChangeTraceMethodRequestPacket,
            dataContext: DataContext = SimpleDataContext.EMPTY_CONTEXT,
        ) {
            CancelTraceMethodAction().performTraceChange(project, dataContext, packet, qualifierMethod, false)
        }
    }
}
