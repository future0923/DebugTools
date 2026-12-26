package io.github.future0923.debug.tools.idea.mcp.tools.findclassloaders

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 返回实际 loader 候选，不根据名字静默更改连接默认 loader。 */
internal object FindClassLoadersTool : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.FIND_CLASS_LOADERS_TOOL_NAME
    override val description = "List target ClassLoaders, optionally checking which can load className. Use for class/bean/version mismatch recovery. Multiple matches require explicit user selection; this tool never changes the default loader."
    override val properties = McpArguments.schema(""""className":{"type":"string"},"limit":{"type":"integer","minimum":1,"maximum":200,"default":50},"offset":{"type":"integer","minimum":0,"maximum":100000,"default":0}""")
    override fun execute(project: Project, args: McpArguments): Any {
        val name = args.text("className")
        val limit = args.integer("limit", 50, 1, 200)
        val offset = args.integer("offset", 0, 0, 100_000)
        val connection = args.connection(project)
        val response = AgentHttpClient.request(connection, "/allClassLoader")
        AgentHttpClient.requireSuccess(response)
        val body = response.objectBody()
        val loaders = (body["itemList"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.sortedBy { it["identity"].toString() }.orEmpty()
        val page = loaders.drop(offset).take(limit).map { loader ->
            val identity = loader["identity"]?.toString() ?: error("Agent returned loader without identity")
            val matches = name?.let {
                val check = AgentHttpClient.request(connection, "/classLoader/hasClass", mapOf("className" to name, "classLoaderIdentity" to identity))
                AgentHttpClient.requireSuccess(check)
                check.objectBody()["exists"] == true
            }
            mapOf("identity" to identity, "name" to loader["name"], "canLoadClass" to matches)
        }
        return mapOf("connectionId" to connection.connectionId, "defaultIdentity" to body["defaultIdentity"],
            "items" to page, "total" to loaders.size, "nextOffset" to (offset + page.size).takeIf { it < loaders.size })
    }
}
