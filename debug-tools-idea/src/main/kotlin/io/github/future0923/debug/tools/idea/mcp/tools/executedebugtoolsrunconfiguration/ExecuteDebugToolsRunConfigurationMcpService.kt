package io.github.future0923.debug.tools.idea.mcp.tools.executedebugtoolsrunconfiguration

import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.runners.ProgramRunner
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.runner.HotswapDebugExecutor
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import io.github.future0923.debug.tools.idea.utils.DebugToolsExecutionCompat
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 通过 DebugTools Hotswap executor 触发 IDEA 运行配置启动。
 */
object ExecuteDebugToolsRunConfigurationMcpService {

    /**
     * 按配置名查找并发起 DebugTools Hotswap 启动。
     */
    fun execute(
        project: Project,
        request: ExecuteDebugToolsRunConfigurationMcpRequest,
    ): ExecuteDebugToolsRunConfigurationMcpResult {
        val settings = DebugToolsReadAction.compute {
            DebugToolsExecutionCompat.getAllRunConfigurationSettings(project)
        }
        val target = settings.firstOrNull { setting -> setting.name == request.configurationName }
            ?: return missingConfigurationResult(
                configurationName = request.configurationName,
                availableConfigurationNames = settings.map { it.name },
            )

        val executor = HotswapDebugExecutor.getRunExecutorInstance()
            ?: return executorUnavailableResult(request.configurationName)
        val runProfile = target.configuration as RunProfile
        val runner = ProgramRunner.getRunner(executor.id, runProfile)
            ?: return unsupportedRunnerResult(request.configurationName)

        runOnEdtAndWait {
            val environment = DebugToolsExecutionCompat.buildExecutionEnvironment(project, executor, runProfile)
            runner.execute(environment)
        }
        return successResult(
            configurationName = target.name,
            mainClassName = runConfigurationMainClassName(target.configuration),
            moduleName = runConfigurationModuleName(target.configuration),
        )
    }

    /**
     * 运行配置不存在时的结构化失败结果。
     */
    fun missingConfigurationResult(
        configurationName: String,
        availableConfigurationNames: List<String>,
    ): ExecuteDebugToolsRunConfigurationMcpResult {
        return ExecuteDebugToolsRunConfigurationMcpResult(
            success = false,
            configurationName = configurationName,
            executorId = HotswapDebugExecutor.EXECUTOR_ID,
            autoAttachEnabled = DebugToolsGlobalSettingState.getInstance().autoAttach,
            requiresManualAttach = false,
            nextAction = null,
            expectedMainClassName = null,
            expectedModuleName = null,
            message = "Run configuration not found: $configurationName",
            availableConfigurationNames = availableConfigurationNames,
        )
    }

    /**
     * 运行配置不支持 DebugTools Hotswap executor 时的结构化失败结果。
     */
    fun unsupportedRunnerResult(configurationName: String): ExecuteDebugToolsRunConfigurationMcpResult {
        return ExecuteDebugToolsRunConfigurationMcpResult(
            success = false,
            configurationName = configurationName,
            executorId = HotswapDebugExecutor.EXECUTOR_ID,
            autoAttachEnabled = DebugToolsGlobalSettingState.getInstance().autoAttach,
            requiresManualAttach = false,
            nextAction = null,
            expectedMainClassName = null,
            expectedModuleName = null,
            message = "Run configuration does not support DebugTools Hotswap executor: $configurationName",
            availableConfigurationNames = emptyList(),
        )
    }

    private fun executorUnavailableResult(configurationName: String): ExecuteDebugToolsRunConfigurationMcpResult {
        return ExecuteDebugToolsRunConfigurationMcpResult(
            success = false,
            configurationName = configurationName,
            executorId = HotswapDebugExecutor.EXECUTOR_ID,
            autoAttachEnabled = DebugToolsGlobalSettingState.getInstance().autoAttach,
            requiresManualAttach = false,
            nextAction = null,
            expectedMainClassName = null,
            expectedModuleName = null,
            message = "DebugTools Hotswap executor is not available in this IDE",
            availableConfigurationNames = emptyList(),
        )
    }

    /**
     * 启动请求已经交给 IDEA 执行系统时的结构化成功结果。
     */
    fun successResult(
        configurationName: String,
        mainClassName: String? = null,
        moduleName: String? = null,
    ): ExecuteDebugToolsRunConfigurationMcpResult {
        val autoAttachEnabled = DebugToolsGlobalSettingState.getInstance().autoAttach
        return ExecuteDebugToolsRunConfigurationMcpResult(
            success = true,
            configurationName = configurationName,
            executorId = HotswapDebugExecutor.EXECUTOR_ID,
            autoAttachEnabled = autoAttachEnabled,
            requiresManualAttach = !autoAttachEnabled,
            nextAction = if (autoAttachEnabled) "LIST_DEBUG_TOOLS_CONNECTIONS" else "LIST_ATTACHABLE_JVMS",
            expectedMainClassName = mainClassName,
            expectedModuleName = moduleName,
            message = "DebugTools run configuration start requested",
            availableConfigurationNames = emptyList(),
        )
    }

    private fun runOnEdtAndWait(action: () -> Unit) {
        val application = ApplicationManager.getApplication()
        if (application.isDispatchThread) {
            action()
            return
        }
        application.invokeAndWait { action() }
    }

    private fun runConfigurationMainClassName(configuration: RunProfile): String? {
        return invokeNoArg(configuration, "getMainClassName") as? String
    }

    private fun runConfigurationModuleName(configuration: RunProfile): String? {
        val configurationModule = invokeNoArg(configuration, "getConfigurationModule") ?: return null
        return invokeNoArg(configurationModule, "getModule")
            ?.let { module -> invokeNoArg(module, "getName") as? String }
    }

    private fun invokeNoArg(target: Any, methodName: String): Any? {
        return runCatching {
            val method = target.javaClass.methods.firstOrNull { method ->
                method.name == methodName && method.parameterCount == 0
            } ?: return null
            method.invoke(target)
        }.getOrNull()
    }
}
