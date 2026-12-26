package io.github.future0923.debug.tools.idea.mcp.tools.getspringconfig

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 精确查询当前运行时配置，保持 unresolved=null 与请求失败的区别。 */
internal object GetSpringConfigTool : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.GET_SPRING_CONFIG_TOOL_NAME
    override val description = "Read selected keys from the target Spring runtime Environment. Values include property source overrides; null means unresolved. Does not dump all configuration."
    override val required = setOf("keys")
    override val properties = McpArguments.schema(""""keys":{"type":"array","minItems":1,"maxItems":100,"items":{"type":"string"},"description":"Exact Spring property keys."}""")
    override fun execute(project: Project, args: McpArguments): Any? {
        val keys = args.strings("keys", true)
        val connection = args.connection(project)
        return mapOf("connectionId" to connection.connectionId, "source" to "SPRING_ENVIRONMENT",
            "values" to AgentHttpClient.requireSuccess(AgentHttpClient.request(connection, "/spring/config", keys)))
    }
}
