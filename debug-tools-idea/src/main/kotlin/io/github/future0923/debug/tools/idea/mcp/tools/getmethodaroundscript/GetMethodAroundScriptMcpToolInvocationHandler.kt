package io.github.future0923.debug.tools.idea.mcp.tools.getmethodaroundscript

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpDescriptorFactory
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProjectResolver
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProtocol
import io.github.future0923.debug.tools.idea.mcp.core.DebugToolsMcpProxyDefaults
import io.github.future0923.debug.tools.idea.mcp.core.MethodAroundScriptService
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

internal class GetMethodAroundScriptMcpToolInvocationHandler(
    private val classLoader: ClassLoader,
    private val descriptor: Any,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? = when (method.name) {
        "getDescriptor" -> descriptor
        "call" -> callTool(args)
        "toString" -> "DebugTools get_method_around_script MCP tool"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
    }

    private fun callTool(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args)
            ?: return DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"), true)
        val project = DebugToolsMcpProjectResolver.project(continuation.context, classLoader, args)
        if (project == null || project.isDisposed) {
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "No active project found"), true))
            return COROUTINE_SUSPENDED
        }
        val raw = args?.firstOrNull()?.toString().orEmpty()
        val arguments = runCatching { DebugToolsJsonUtils.toBean(raw, Map::class.java) }.getOrElse {
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("INVALID_ARGUMENT", "Invalid JSON arguments: ${it.message}"), true))
            return COROUTINE_SUSPENDED
        }
        val name = arguments["name"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
        if (name == null) {
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("INVALID_ARGUMENT", "Missing required MCP argument: name"), true))
            return COROUTINE_SUSPENDED
        }
        val result = MethodAroundScriptService.read(project, name)
        val response = result.fold(
            onSuccess = { DebugToolsMcpProtocol.success(it) },
            onFailure = { throwable ->
                val code = if (throwable is java.io.FileNotFoundException) "SCRIPT_NOT_FOUND" else "INVALID_ARGUMENT"
                DebugToolsMcpProtocol.error(code, throwable.message.orEmpty(), retryable = false)
            },
        )
        continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, response, result.isFailure))
        return COROUTINE_SUSPENDED
    }
}
