package io.github.future0923.debug.tools.idea.mcp.tools.listattachablejvms

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import io.github.future0923.debug.tools.idea.utils.DebugToolsAttachUtils
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/**
 * `list_attachable_jvms` 的 MCP Tool 动态代理处理器。
 *
 * 该工具复用现有 attach UI 的 JVM 枚举逻辑，返回当前 Project 下可附着的本地
 * Java 进程列表，不执行 attach，也不创建 DebugTools socket 连接。
 */
internal class ListAttachableJvmsToolInvocationHandler(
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
     *
     * `getDescriptor` 返回工具元数据，`call` 进入真实 JVM 列表查询。
     */
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        return when (method.name) {
            "getDescriptor" -> descriptor
            "call" -> callTool(args)
            "toString" -> "DebugTools list_attachable_jvms MCP tool"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
        }
    }

    /**
     * 执行可附着 JVM 列表查询。
     *
     * MCP Server 期望 suspend 方法通过 continuation 返回结果，所以即便查询逻辑是
     * 同步的，也统一 resume continuation 并返回 `COROUTINE_SUSPENDED`。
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
            DebugToolsAttachUtils.vmList(project)
        }.fold(
            onSuccess = { jvms ->
                continuation.resume(
                    DebugToolsMcpDescriptorFactory.createTextResult(
                        classLoader,
                        DebugToolsJsonUtils.toJsonStr(ListAttachableJvmsResult(jvms.size, jvms)),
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
