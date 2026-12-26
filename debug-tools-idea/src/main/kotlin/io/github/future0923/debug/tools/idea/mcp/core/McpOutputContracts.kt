package io.github.future0923.debug.tools.idea.mcp.core

/** 返回协议独立于新版 MCP descriptor；旧 IDE 仍输出 text JSON，不直接链接平台 schema API。 */
internal object McpOutputContracts {
    private fun obj(properties:Map<String,Any?>,required:List<String> = properties.keys.toList()):Map<String,Any?> =
        mapOf("type" to "object","properties" to properties,"required" to required)
    private val string=mapOf("type" to "string")
    private val boolean=mapOf("type" to "boolean")
    private val error=obj(mapOf("code" to string,"message" to string,"retryable" to boolean,"availableOptions" to mapOf("type" to "array")),listOf("code","message"))
    fun envelope(data:Map<String,Any?> = emptyMap()):Map<String,Any?> = mapOf("oneOf" to listOf(
        obj(mapOf("success" to mapOf("const" to true),"data" to data,"requestId" to string,"timestamp" to string),listOf("success","requestId","timestamp") + if(data.isEmpty()) emptyList() else listOf("data")),
        obj(mapOf("success" to mapOf("const" to false),"error" to error,"requestId" to string,"timestamp" to string))))
    fun forTool(name:String):Map<String,Any?> {
        val payload=when(name) {
            "execute_http_request" -> obj(mapOf("httpStatus" to mapOf("type" to "integer"),"truncated" to boolean,"receivedBytes" to mapOf("type" to "integer")))
            "build_controller_http_request" -> obj(mapOf("request" to mapOf("type" to "object"),"curl" to string,"executed" to mapOf("const" to false)))
            "execute_groovy_script","deploy_resources","deploy_class_files","compile_and_deploy_java" -> obj(mapOf("operationId" to string,"agentInstanceId" to string,"connectionId" to string,"operation" to mapOf("type" to "object")))
            "inspect_run_result" -> obj(mapOf("connectionId" to string,"inspection" to mapOf("type" to "object")))
            else -> emptyMap()
        }
        if(ExtendedMcpTools.definitions.any { it.name==name } || name in setOf("get_hotswap_operation","get_debug_tools_status","search_http_url","read_target_application_logs","get_last_sql_statements","list_method_around_scripts","get_method_around_script"))return envelope(payload)
        // 历史工具保留原返回形状和纯文本错误；不要虚构统一 data 包装。
        return mapOf("anyOf" to listOf(mapOf("type" to "object"),mapOf("type" to "string")),"description" to "Legacy tool-specific JSON object or MCP error text; use documented per-tool fields. No standardized envelope.")
    }
}
