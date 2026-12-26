package io.github.future0923.debug.tools.idea.action

/**
 * 将当前方法加入 Trace 监控。
 */
class AddTraceMethodAction : AbstractTraceMethodAction() {

    override fun isAddTraceMethod(): Boolean = true
}
