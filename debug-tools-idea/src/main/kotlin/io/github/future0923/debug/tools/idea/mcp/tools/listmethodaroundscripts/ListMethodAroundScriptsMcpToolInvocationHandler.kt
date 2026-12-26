package io.github.future0923.debug.tools.idea.mcp.tools.listmethodaroundscripts

import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProtocol
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import io.github.future0923.debug.tools.idea.mcp.core.MethodAroundScriptService
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

internal class ListMethodAroundScriptsMcpToolInvocationHandler(
    private val classLoader: ClassLoader,
    private val descriptor: Any,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? = when (method.name) {
        "getDescriptor" -> descriptor
        "call" -> callTool(args)
        "toString" -> "DebugTools list_method_around_scripts MCP tool"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
    }

    private fun callTool(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args)
            ?: return DebugToolsMcpDescriptorFactory.createTextResult(
                classLoader,
                DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"),
                true,
            )
        val project = DebugToolsMcpProjectResolver.project(continuation.context, classLoader, args)
        if (project == null || project.isDisposed) {
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "No active project found"), true))
            return COROUTINE_SUSPENDED
        }
        val scripts = MethodAroundScriptService.list(project)
        val data = mapOf("count" to scripts.size, "scripts" to scripts)
        continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.success(data), false))
        return COROUTINE_SUSPENDED
    }
}
