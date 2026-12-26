package io.github.future0923.debug.tools.idea.mcp.tools.inspectrunresult

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.idea.mcp.core.*

/** 对同一个缓存对象重新展示或展开，避免为查看字段再次执行业务方法。 */
internal object InspectRunResultTool : DebugToolsMcpToolDefinition {
    override val name = DebugToolsMcpConstants.INSPECT_RUN_RESULT_TOOL_NAME
    override val description = "Inspect an existing result by offsetPath. Use returned filedOffset values for child expansion; never invent offsets. Supports bounded child pages and JSON/DEBUG/TO_STRING views without re-invocation."
    override val required = setOf("offsetPath")
    override val properties = McpArguments.schema("""
        "offsetPath":{"type":"string"},
        "view":{"type":"string","enum":["DEBUG","JSON","TO_STRING","CHILDREN"],"default":"DEBUG"},
        "offset":{"type":"integer","minimum":0,"maximum":100000,"default":0},
        "limit":{"type":"integer","minimum":1,"maximum":200,"default":50},
        "maxDepth":{"type":"integer","minimum":1,"maximum":20,"default":5},
        "maxNodes":{"type":"integer","minimum":1,"maximum":2000,"default":1000}
    """)
    override fun execute(project: Project, args: McpArguments): Any {
        val path = args.text("offsetPath", true)!!
        val view = args.text("view") ?: "DEBUG"
        require(view in setOf("DEBUG", "JSON", "TO_STRING", "CHILDREN")) { "Invalid result view" }
        val offset = args.integer("offset", 0, 0, 100_000)
        val limit = args.integer("limit", 50, 1, 200)
        val depth = args.integer("maxDepth", 5, 1, 20)
        val nodes = args.integer("maxNodes", 1000, 1, 2000)
        val connection = args.connection(project)
        // 新 endpoint 在 agent 内部分页，避免大集合先完整序列化后再被插件截断。
        val response = AgentHttpClient.request(connection, "/result/inspect", mapOf("offsetPath" to path,
            "view" to view, "offset" to offset, "limit" to limit, "maxDepth" to depth, "maxNodes" to nodes))
        val result = AgentHttpClient.requireSuccess(response)
        return mapOf("connectionId" to connection.connectionId, "inspection" to result)
    }
}
