package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations

import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.utils.DebugToolsExecutionCompat
import io.github.future0923.debug.tools.idea.utils.DebugToolsReadAction

/**
 * 查询当前项目的运行配置，供 MCP client 选择后用 DebugTools Hotswap 启动。
 */
object ListDebugToolsRunConfigurationsMcpService {

    /**
     * 读取当前项目 RunManager 中的全部运行配置，不按 Hotswap 支持情况过滤。
     */
    fun list(
        project: Project,
        request: ListDebugToolsRunConfigurationsMcpRequest = ListDebugToolsRunConfigurationsMcpRequest(),
    ): ListDebugToolsRunConfigurationsMcpResult {
        return DebugToolsReadAction.compute {
            fromSettings(DebugToolsExecutionCompat.getAllRunConfigurationSettings(project), request)
        }
    }

    /**
     * 将 IDEA 运行配置 settings 转换为稳定 MCP 返回结构。
     */
    fun fromSettings(
        settings: List<RunnerAndConfigurationSettings>,
        request: ListDebugToolsRunConfigurationsMcpRequest = ListDebugToolsRunConfigurationsMcpRequest(),
    ): ListDebugToolsRunConfigurationsMcpResult {
        return fromConfigurationInfos(
            configurations = settings.map { setting ->
                val configuration = setting.configuration
                DebugToolsRunConfigurationInfo(
                    name = setting.name,
                    typeName = runCatching { setting.type.configurationTypeDescription }.getOrNull()
                        ?: setting.type.displayName,
                    typeDisplayName = setting.type.displayName,
                    mainClassName = mainClassName(configuration),
                    moduleName = configurationModuleName(configuration),
                )
            },
            request = request,
        )
    }

    /**
     * 从已解析的配置摘要创建结果，便于测试不依赖复杂的 IDEA settings mock。
     */
    fun fromConfigurationInfos(
        configurations: List<DebugToolsRunConfigurationInfo>,
        request: ListDebugToolsRunConfigurationsMcpRequest = ListDebugToolsRunConfigurationsMcpRequest(),
    ): ListDebugToolsRunConfigurationsMcpResult {
        val filtered = configurations.filter { configuration ->
            matches(request.moduleName, configuration.moduleName) &&
                contains(request.mainClassNameContains, configuration.mainClassName) &&
                matches(request.typeDisplayName, configuration.typeDisplayName)
        }
        return ListDebugToolsRunConfigurationsMcpResult(filtered.size, filtered)
    }

    private fun matches(expected: String?, actual: String?): Boolean {
        return expected.isNullOrBlank() || expected == actual
    }

    private fun contains(needle: String?, haystack: String?): Boolean {
        return needle.isNullOrBlank() || haystack?.contains(needle) == true
    }

    private fun mainClassName(configuration: RunConfiguration): String? {
        return invokeNoArg(configuration, "getMainClassName") as? String
    }

    private fun configurationModuleName(configuration: RunConfiguration): String? {
        val configurationModule = invokeNoArg(configuration, "getConfigurationModule") ?: return null
        return (invokeNoArg(configurationModule, "getModule") as? Module)?.name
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
