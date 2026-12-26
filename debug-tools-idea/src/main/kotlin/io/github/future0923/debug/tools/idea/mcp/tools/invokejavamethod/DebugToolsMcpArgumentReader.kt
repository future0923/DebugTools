package io.github.future0923.debug.tools.idea.mcp.tools.invokejavamethod

import io.github.future0923.debug.tools.common.dto.TraceMethodDTO
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 负责把 MCP call 的 JSON arguments 转成 DebugTools 内部请求模型。
 *
 * MCP Server 传入的是普通 JSON object，经过公共 JSON 工具后得到 `Map<*, *>`。
 * 这个类集中处理类型收窄、默认值和必填校验，避免代理调用逻辑里混入大量
 * 字段读取细节。
 */
internal object DebugToolsMcpArgumentReader {

    /**
     * MCP 方法调用默认等待目标 JVM 响应的超时时间。
     */
    private const val DEFAULT_TIMEOUT_MILLIS = 30_000L

    /**
     * 把动态代理收到的 MCP 原始 arguments 解析成 `DebugToolsMcpInvokeRequest`。
     *
     * 第一个代理参数是 MCP JSON arguments。解析失败会抛出参数异常，由调用方
     * 转成 MCP error result 返回给 client。
     */
    fun invokeJavaMethodRequest(args: Array<Any?>?): DebugToolsMcpInvokeRequest {
        val arguments = DebugToolsJsonUtils.toBean(args?.firstOrNull().toString(), Map::class.java)
        return DebugToolsMcpInvokeRequest(
            connectionId = arguments.stringValue("connectionId"),
            agentInstanceId = arguments.stringValue("agentInstanceId"),
            className = arguments.requiredStringValue("className"),
            methodName = arguments.requiredStringValue("methodName"),
            parameterTypes = arguments.stringListValue("parameterTypes"),
            argsJson = arguments.stringValue("argsJson") ?: "{}",
            headers = arguments.stringMapValue("headers"),
            xxlJobParam = arguments.stringValue("xxlJobParam"),
            traceMethodDTO = arguments.traceMethodValue("traceMethodDTO"),
            methodAroundContent = arguments.stringValue("methodAroundContent"),
            methodAroundName = arguments.stringValue("methodAroundName"),
            methodAroundContentIdentity = arguments.stringValue("methodAroundContentIdentity"),
            classLoaderIdentity = arguments.stringValue("classLoaderIdentity"),
            timeoutMillis = arguments.longValue("timeoutMillis") ?: DEFAULT_TIMEOUT_MILLIS,
            resultView = arguments.stringValue("resultView")?.uppercase() ?: "TO_STRING",
        )
    }

    /**
     * 读取必填字符串参数。
     *
     * MCP client 可能传入缺失、空串或 JSON null，统一转成参数校验异常，
     * 由调用方捕获并返回 MCP error result。
     */
    private fun Map<*, *>.requiredStringValue(key: String): String {
        return stringValue(key)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required MCP argument: $key")
    }

    /**
     * 读取可选字符串参数。
     *
     * 空串和字符串形式的 `null` 都按未提供处理，方便 MCP client 省略可选字段。
     */
    private fun Map<*, *>.stringValue(key: String): String? {
        val value = this[key] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }

    /**
     * 读取字符串列表参数。
     *
     * 当前只接受 JSON array/Iterable 形式，缺失或类型不匹配时按空列表处理，
     * 对应无参方法或由后续目标方法匹配逻辑报错。
     */
    private fun Map<*, *>.stringListValue(key: String): List<String> {
        val value = this[key] ?: return emptyList()
        return when (value) {
            is Iterable<*> -> value.mapNotNull { item -> item?.toString() }
            else -> emptyList()
        }
    }

    /**
     * 读取字符串 map 参数。
     *
     * 用于 MCP headers 这类 `object additionalProperties string` 入参。非 map
     * 或 null 时按未提供处理；key/value 都转为字符串，避免 JSON 解析器返回的
     * 具体实现类型泄漏到调用链路里。
     */
    private fun Map<*, *>.stringMapValue(key: String): Map<String, String> {
        val value = this[key] ?: return emptyMap()
        if (value !is Map<*, *>) {
            return emptyMap()
        }
        return LinkedHashMap<String, String>(value.size).apply {
            value.forEach { (entryKey, entryValue) ->
                if (entryKey != null && entryValue != null) {
                    put(entryKey.toString(), entryValue.toString())
                }
            }
        }
    }

    /**
     * 读取 traceMethodDTO 参数。
     *
     * MCP client 传进来的是普通 JSON object，这里复用 DebugTools 公共 JSON 工具
     * 转成 `TraceMethodDTO`，避免手写字段映射后和 common 模块 DTO 演进脱节。
     */
    private fun Map<*, *>.traceMethodValue(key: String): TraceMethodDTO? {
        val value = this[key] ?: return null
        if (value.toString() == "null") {
            return null
        }
        return DebugToolsJsonUtils.toBean(DebugToolsJsonUtils.toJsonStr(value), TraceMethodDTO::class.java)
    }

    /**
     * 读取 Long 参数。
     *
     * 非数字内容返回 null，由调用方决定默认值；当前用于 `timeoutMillis`。
     */
    private fun Map<*, *>.longValue(key: String): Long? {
        return stringValue(key)?.toLongOrNull()
    }
}
