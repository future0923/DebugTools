package io.github.future0923.debug.tools.idea.mcp.tools.searchhttpurl

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.mcp.core.*
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

internal class SearchHttpUrlMcpToolInvocationHandler(private val classLoader: ClassLoader, private val descriptor: Any) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? = when (method.name) {
        "getDescriptor" -> descriptor
        "call" -> callTool(args)
        "toString" -> "DebugTools search_http_url MCP tool"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        else -> DebugToolsMcpProxyDefaults.defaultValue(method.returnType)
    }

    private fun callTool(args: Array<Any?>?): Any {
        val continuation = DebugToolsMcpProjectResolver.continuation(args) ?: return DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "Missing MCP continuation"), true)
        val project = DebugToolsMcpProjectResolver.project(continuation.context, classLoader, args)
        if (project == null || project.isDisposed) {
            continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("NO_PROJECT", "No active project found for MCP call"), true))
            return COROUTINE_SUSPENDED
        }
        val raw = args?.firstOrNull()?.toString().orEmpty()
        val map = if (raw.isBlank() || raw == "null") emptyMap<Any?, Any?>() else DebugToolsJsonUtils.toBean(raw, Map::class.java)
        val request = SearchHttpUrlMcpRequest(map.value("path"), map.value("method"), map.value("moduleName"), map.value("limit")?.toIntOrNull() ?: 50)
        runCatching { SearchHttpUrlMcpService.search(project, request) }.fold(
            { continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.success(it), false)) },
            { continuation.resume(DebugToolsMcpDescriptorFactory.createTextResult(classLoader, DebugToolsMcpProtocol.error("INTERNAL_ERROR", it.message.orEmpty()), true)) },
        )
        return COROUTINE_SUSPENDED
    }

    private fun Map<*, *>.value(key: String): String? = this[key]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
}
