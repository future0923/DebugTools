package io.github.future0923.debug.tools.idea.mcp.tools.generatemethodargstemplate

import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils

/**
 * 负责解析 `generate_method_args_template` 的 MCP call arguments。
 */
internal object GenerateMethodArgsTemplateMcpArgumentReader {

    /**
     * 把 MCP 原始 arguments 解析成模板生成请求。
     */
    fun request(args: Array<Any?>?): GenerateMethodArgsTemplateMcpRequest {
        val arguments = DebugToolsJsonUtils.toBean(args?.firstOrNull().toString(), Map::class.java)
        return GenerateMethodArgsTemplateMcpRequest(
            className = arguments.requiredStringValue("className"),
            methodName = arguments.requiredStringValue("methodName"),
            parameterTypes = arguments.stringListValue("parameterTypes"),
            genParamType = arguments.stringValue("genParamType"),
        )
    }

    /**
     * 读取必填字符串参数。
     */
    private fun Map<*, *>.requiredStringValue(key: String): String {
        return stringValue(key)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required MCP argument: $key")
    }

    /**
     * 读取可选字符串参数。
     */
    private fun Map<*, *>.stringValue(key: String): String? {
        val value = this[key] ?: return null
        return value.toString().takeIf { it.isNotBlank() && it != "null" }
    }

    /**
     * 读取字符串列表参数。
     */
    private fun Map<*, *>.stringListValue(key: String): List<String> {
        val value = this[key] ?: return emptyList()
        return when (value) {
            is Iterable<*> -> value.mapNotNull { item -> item?.toString() }
            else -> emptyList()
        }
    }
}
