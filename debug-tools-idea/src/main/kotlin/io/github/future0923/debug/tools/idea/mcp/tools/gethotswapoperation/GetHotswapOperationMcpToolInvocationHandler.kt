package io.github.future0923.debug.tools.idea.mcp.tools.gethotswapoperation

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.*
import io.github.future0923.debug.tools.idea.mcp.tools.compileandreloadmodifiedfiles.CompileAndReloadModifiedFilesMcpService
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

internal class GetHotswapOperationMcpToolInvocationHandler(private val classLoader: ClassLoader, private val descriptor: Any) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? = when (method.name) {
        "getDescriptor" -> descriptor; "call" -> callTool(args); "toString" -> "DebugTools get_hotswap_operation MCP tool"; "hashCode" -> System.identityHashCode(proxy); "equals" -> proxy === args?.firstOrNull(); else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
    }
    private fun callTool(args: Array<Any?>?): Any {
        val cont = DebugToolsMcpProjectResolver.continuation(args) ?: return DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"), true)
        val project = DebugToolsMcpProjectResolver.project(cont.context, classLoader, args)
        if (project == null || project.isDisposed) {
            cont.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "No active project found"), true))
            return COROUTINE_SUSPENDED
        }
        val raw = args?.firstOrNull()?.toString().orEmpty(); val map = if (raw.isBlank() || raw == "null") emptyMap<Any?, Any?>() else DebugToolsJsonUtils.toBean(raw, Map::class.java)
        val id = map["operationId"]?.toString().orEmpty(); val operation = CompileAndReloadModifiedFilesMcpService.getOperation(project, id)
        val result = operation?.let { DebugToolsMcpProtocol.success(it) } ?: DebugToolsMcpProtocol.error("HOTSWAP_OPERATION_NOT_FOUND", "HotSwap operation not found: $id", retryable = false)
        cont.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, result, operation == null)); return COROUTINE_SUSPENDED
    }
}
