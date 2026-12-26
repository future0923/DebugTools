package io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles

import com.intellij.openapi.application.ApplicationManager
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/**
 * `compile_and_reload_modified_files` 的 MCP Tool 动态代理处理器。
 */
internal class CompileAndReloadModifiedFilesMcpToolInvocationHandler(
    /**
     * MCP Server 插件 classloader，用于创建 result 和读取 call info。
     */
    private val classLoader: ClassLoader,

    /**
     * 当前工具的 descriptor，按当前 IDE 支持的新旧 MCP API 预先创建。
     */
    private val descriptor: Any,
) : InvocationHandler {

    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        return when (method.name) {
            "getDescriptor" -> descriptor
            "call" -> callTool(args)
            "toString" -> "DebugTools compile_and_reload_modified_files MCP tool"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
        }
    }

    /**
     * 在 IDEA 侧触发 Java Debugger HotSwap，并返回结构化请求结果。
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

        ApplicationManager.getApplication().executeOnPooledThread {
        runCatching {
            CompileAndReloadModifiedFilesMcpService.compileAndReload(
                project,
                CompileAndReloadModifiedFilesMcpArgumentReader.request(args),
            )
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
        }
        return COROUTINE_SUSPENDED
    }
}
