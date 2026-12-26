package io.github.future0923.debug.tools.idea.runner

import com.intellij.debugger.impl.GenericDebuggerRunner
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.ModuleRunProfile
import com.intellij.execution.configurations.RunConfigurationWithSuppressedDefaultDebugAction
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.configurations.RunnerSettings
import io.github.future0923.debug.tools.idea.patcher.DebugToolsJavaProgramPatcherContext

/**
 * 允许 DebugTools 热替换执行器使用 IDEA 默认调试运行器。
 */
class HotswapDebugRunner : GenericDebuggerRunner() {

    override fun canRun(executorId: String, profile: RunProfile): Boolean {
        return executorId == HotswapDebugExecutor.EXECUTOR_ID &&
                profile is ModuleRunProfile &&
                profile !is RunConfigurationWithSuppressedDefaultDebugAction
    }

    /**
     * Tomcat 等 PatchedRunnableState 会在 IDEA 内部把 executor 替换成默认 Debug，需保留真实 executor 供 agent 注入判断。
     */
    override fun patch(
        javaParameters: JavaParameters,
        settings: RunnerSettings?,
        runProfile: RunProfile,
        beforeExecution: Boolean,
    ) {
        DebugToolsJavaProgramPatcherContext.withExecutorId(HotswapDebugExecutor.EXECUTOR_ID) {
            super.patch(javaParameters, settings, runProfile, beforeExecution)
        }
    }

    override fun getRunnerId(): String = RUNNER_ID

    companion object {
        const val RUNNER_ID: String = "DEBUG_TOOLS_DEBUG_RUNNER"
    }
}
