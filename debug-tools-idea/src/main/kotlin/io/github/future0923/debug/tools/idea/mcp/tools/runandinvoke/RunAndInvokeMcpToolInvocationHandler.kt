package io.github.future0923.debug.tools.idea.mcp.tools.runandinvoke

import io.github.future0923.debug.tools.idea.mcp.core.*
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

internal class RunAndInvokeMcpToolInvocationHandler(private val classLoader: ClassLoader, private val descriptor: Any) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? = when (method.name) { "getDescriptor" -> descriptor; "call" -> callTool(args); "toString" -> "DebugTools run_and_invoke MCP tool"; "hashCode" -> System.identityHashCode(proxy); "equals" -> proxy === args?.firstOrNull(); else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType) }
    private fun callTool(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args) ?: return DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"), true)
        val project = DebugToolsMcpProjectResolver.project(continuation.context, classLoader, args)
        if (project == null || project.isDisposed) { continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "No active project found"), true)); return COROUTINE_SUSPENDED }
        val raw = args?.firstOrNull()?.toString().orEmpty()
        RunAndInvokeMcpService.run(project, raw).whenComplete { result, error ->
            val cause = (error as? java.util.concurrent.CompletionException)?.cause ?: error
            val code = if (cause is IllegalArgumentException) "INVALID_ARGUMENT" else "INTERNAL_ERROR"
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, if (cause != null) DebugToolsMcpProtocol.error(code, cause.message.orEmpty()) else DebugToolsMcpProtocol.success(result), error != null || result?.success != true))
        }
        return COROUTINE_SUSPENDED
    }
}
