package io.github.future0923.debug.tools.idea.mcp.tools.attachlocaljvm

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/**
 * `attach_local_jvm` 的 MCP Tool 动态代理处理器。
 *
 * 该工具等价于 Attach 弹窗中选中 JVM 后双击或点击确定，只负责触发本地 attach。
 */
internal class AttachLocalMcpToolInvocationHandler(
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
            "toString" -> "DebugTools attach_local_jvm MCP tool"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
        }
    }

    /**
     * 执行本地 JVM attach。
     *
     * MCP Server 期望 suspend 方法通过 continuation 返回结果，所以这里统一
     * resume continuation 并返回 `COROUTINE_SUSPENDED`。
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
            AttachLocalMcpService.attach(project, AttachLocalMcpArgumentReader.request(args))
        }.fold(
            onSuccess = { result ->
                continuation.resume(
                    DebugToolsMcpDescriptorFactory.createTextResult(
                        classLoader,
                        DebugToolsJsonUtils.toJsonStr(result),
                        !result.success,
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
