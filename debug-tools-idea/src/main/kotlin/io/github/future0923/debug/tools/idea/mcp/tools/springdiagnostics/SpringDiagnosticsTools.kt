package io.github.future0923.debug.tools.idea.mcp.tools.springdiagnostics

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** Spring 元数据与配置来源通过指定 loader/context 读取，不猜测多个应用上下文。 */
internal object InspectSpringBeansTool : DebugToolsMcpToolDefinition {
    override val name = "inspect_spring_beans"
    override val description = "List Spring contexts or inspect bean definitions and already-created singleton/proxy metadata. Never instantiates lazy beans or FactoryBeans. Multiple contexts require contextId returned by CONTEXTS."
    override val properties = McpArguments.schema(""""classLoaderIdentity":{"type":"string"},"action":{"type":"string","enum":["CONTEXTS","BEANS"],"default":"CONTEXTS"},"contextId":{"type":"string"},"nameContains":{"type":"string"},"offset":{"type":"integer","minimum":0,"maximum":100000},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50}""")
    override val required = setOf("classLoaderIdentity")
    override fun execute(project: Project, args: McpArguments): Any? {
        val action = args.text("action") ?: "CONTEXTS"
        require(action in setOf("CONTEXTS", "BEANS")) { "Invalid Spring action" }
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/spring/diagnostics", mapOf(
            "action" to action, "classLoaderIdentity" to args.text("classLoaderIdentity",true), "contextId" to args.text("contextId"),
            "nameContains" to args.text("nameContains"), "offset" to args.integer("offset",0,0,100000), "limit" to args.integer("limit",50,1,200))))
    }
}

internal object ExplainSpringConfigTool : DebugToolsMcpToolDefinition {
    override val name = "explain_spring_config"
    override val description = "Explain selected Spring property keys: resolved value and ordered PropertySource values, precedence and resolution errors. Requires explicit loader and context selection when ambiguous. Values are bounded to 4096 chars."
    override val properties = McpArguments.schema(""""classLoaderIdentity":{"type":"string"},"contextId":{"type":"string"},"keys":{"type":"array","minItems":1,"maxItems":100,"items":{"type":"string","maxLength":512}}""")
    override val required = setOf("classLoaderIdentity", "keys")
    override fun execute(project: Project, args: McpArguments): Any? {
        val keys = args.strings("keys",true)
        require(keys.all { it.length <= 512 }) { "Keys exceed 512 characters" }
        return AgentHttpClient.requireSuccess(AgentHttpClient.request(args.connection(project), "/spring/diagnostics", mapOf(
            "action" to "PROPERTY_SOURCES", "classLoaderIdentity" to args.text("classLoaderIdentity",true), "contextId" to args.text("contextId"), "keys" to keys)))
    }
}
