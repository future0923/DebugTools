package io.github.future0923.debug.tools.idea.mcp.tools.listdebugtoolsrunconfigurations

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/**
 * `list_debug_tools_run_configurations` 的 MCP Tool 动态代理处理器。
 */
internal class ListDebugToolsRunConfigurationsMcpToolInvocationHandler(
    /**
     * MCP Server 插件 classloader，用于创建 result 和读取 call info。
     */
    private val classLoader: ClassLoader,

    /**
     * 当前工具的 descriptor，按当前 IDE 支持的新旧 MCP API 预先创建。
     */
    private val descriptor: Any,
) : InvocationHandler {

    /**
     * 响应单个 `McpTool` 的接口方法。
     */
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        return when (method.name) {
            "getDescriptor" -> descriptor
            "call" -> callTool(args)
            "toString" -> "DebugTools list_debug_tools_run_configurations MCP tool"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
        }
    }

    /**
     * 返回当前项目内所有 IDEA 运行配置。
     */
    private fun callTool(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args)
            ?: return DebugToolsMcpDescriptorFactory.createTextResult(
                classLoader,
                "Missing MCP continuation",
                true,
            )
        val project = DebugToolsMcpProjectResolver.project(continuation.context, classLoader, args)
        if (project == null || project.isDisposed) {
            continuation.resume(
                DebugToolsMcpDescriptorFactory.createTextResult(
                    classLoader,
                    "No active project found for MCP call",
                    true,
                )
            )
            return COROUTINE_SUSPENDED
        }

        runCatching {
            ListDebugToolsRunConfigurationsMcpService.list(
                project,
                ListDebugToolsRunConfigurationsMcpArgumentReader.request(args),
            )
        }.fold(
            onSuccess = { result ->
                continuation.resume(
                    DebugToolsMcpDescriptorFactory.createTextResult(
                        classLoader,
                        DebugToolsJsonUtils.toJsonStr(result),
                        false,
                    )
                )
            },
            onFailure = { throwable ->
                continuation.resume(
                    DebugToolsMcpDescriptorFactory.createTextResult(
                        classLoader,
                        throwable.message.orEmpty(),
                        true,
                    )
                )
            },
        )
        return COROUTINE_SUSPENDED
    }
}
