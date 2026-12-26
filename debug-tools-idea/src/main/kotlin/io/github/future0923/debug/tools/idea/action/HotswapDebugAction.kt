package io.github.future0923.debug.tools.idea.action

import com.intellij.execution.Executor
import com.intellij.execution.dashboard.actions.ExecutorAction
import com.intellij.openapi.actionSystem.AnActionEvent
import io.github.future0923.debug.tools.idea.bundle.DebugToolsBundle
import io.github.future0923.debug.tools.idea.runner.HotswapDebugExecutor
import io.github.future0923.debug.tools.idea.utils.DebugToolsIcons

/**
 * 将运行配置以 DebugTools 热替换执行器启动。
 */
class HotswapDebugAction : ExecutorAction() {

    override fun getExecutor(): Executor = HotswapDebugExecutor.getRunExecutorInstance()!!

    override fun update(e: AnActionEvent, running: Boolean) {
        val presentation = e.presentation
        if (running) {
            presentation.text = DebugToolsBundle.message("action.hotswap.debug.rerun.text")
            presentation.description = DebugToolsBundle.message("action.hotswap.debug.rerun.description")
            presentation.icon = DebugToolsIcons.Hotswap.Off
        } else {
            presentation.text = DebugToolsBundle.message("action.hotswap.debug.text")
            presentation.description = DebugToolsBundle.message("action.hotswap.debug.description")
            presentation.icon = DebugToolsIcons.Hotswap.Off
        }
    }
}
